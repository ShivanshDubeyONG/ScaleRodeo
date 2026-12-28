import type { ComponentSecond, Design, Rules, Second } from '../api.ts'
import { answers } from '../board/PartCard.tsx'
import { copied, lastId, holdsPeople, holdsTasks, isCache, nodeName, recordsOf, STATES, unitOf, whole } from '../names.ts'

const unit = (c: ComponentSecond) => unitOf(c.type)
const total = (some: ComponentSecond[], what: (c: ComponentSecond) => number) => some.reduce((sum, c) => sum + what(c), 0)
const percent = (share: number) => `${Math.round(share * 100)}%`
const list = (names: string[]) => (names.length < 2 ? names.join('') : `${names.slice(0, -1).join(', ')} and ${names.at(-1)}`)
const seconds = (n: number) => `${n} ${n === 1 ? 'second' : 'seconds'}`

/** The component to look at: the one that loses the most, or else the fullest. */
export function worstOf(moment: Second): ComponentSecond {
  // A long line or a busy worker is doing its job, so they only come up when something is lost.
  const quiet = (c: ComponentSecond) => c.type === 'worker' || holdsTasks(c.type) || holdsPeople(c.type)
  return [...moment.components]
    .filter((c) => c.errors > 0 || !quiet(c))
    .sort((a, b) => b.errors - a.errors || b.load - a.load)[0] ?? moment.components[0]
}

/** One component's second in words. */
export function describe(design: Design, c: ComponentSecond, rules: Rules): string {
  const start = `${nodeName(design, c.id)}, ${STATES[c.state].toLowerCase()}. ${whole(c.received)} ${unit(c)} arrive`
  if (c.limited !== null) return `${start}. ${whole(c.limited)} of them are turned away, because one caller sent more than its share.`
  const { line, shard } = c
  return [
    line ? `${start}, ${whole(line.letIn)} ${holdsPeople(c.type) ? 'get in' : 'are started'}.` : `${start}, it can handle ${whole(c.capacity)}.`,
    shard && !rules.move && !rules.busiest && !rules.uniqueIds && `It has records ${recordsOf(shard)} and so on.`,
    shard && rules.busiest && shard.busiest >= 1 && `${whole(shard.busiest)} of them are for the busiest one.`,
    shard && rules.move && (shard.inUse ? shard.copied < 1 && `It has only ${copied(shard)} of its records.` : `It has ${copied(shard)} of its records and is still copying.`),
    c.ids && `The last number it gave is ${lastId(c.ids)}.`,
    c.ids && c.ids.taken >= 1 && `${whole(c.ids.taken)} were already taken.`,
    rules.busiest?.leavesEvery && c.hitShare !== null && `It had ${percent(c.hitShare)} of the answers.`,
    answers(c) && `Its delay is ${whole(c.delayMs)} ms.`,
    c.waiting >= 1 && (line && line.longestSeconds >= 1 ? `${whole(c.waiting)} wait, the first for ${seconds(line.longestSeconds)}.` : `${whole(c.waiting)} wait.`),
    line && line.outOfTurn >= 1 && `${whole(line.outOfTurn)} got in out of turn.`,
    c.errors >= 1 && `${whole(c.errors)} ${line ? 'were lost' : 'failed'}.`,
  ].filter(Boolean).join(' ')
}

/** What was lost in lines, if more was lost there than anywhere else. */
function lost(design: Design, moment: Second, rules: Rules, worst: ComponentSecond): string | undefined {
  if (!worst.line || worst.line.gaveUp < 1 || worst.line.gaveUp < worst.errors / 2) return undefined
  const lines = moment.components.filter((c) => c.type === worst.type)
  const amount = whole(total(lines, (c) => c.line?.gaveUp ?? 0))
  const where = lines.length > 1 ? 'outside' : `in ${nodeName(design, worst.id)}`
  if (moment.second === rules.seconds - 1) return `Time is up. ${amount} ${holdsPeople(worst.type) ? 'people' : 'tasks'} were still waiting ${where}, so they are lost.`
  if (holdsPeople(worst.type)) return `${amount} people gave up after ${seconds(rules.maxWaitSeconds)} ${where}. Their orders are lost.`
  return `${amount} tasks waited longer than ${seconds(rules.maxWaitSeconds)} ${where} and are lost. The workers cannot keep up.`
}

/** What several databases have to do with it, if anything. */
function wrongPlace(design: Design, moment: Second, rules: Rules): string | undefined {
  if (moment.old < 1 || moment.components.some((c) => c.behindSeconds)) return undefined
  const databases = moment.components.filter((c) => c.type === 'database')
  const missing = databases.filter((c) => c.shard?.inUse && c.shard.copied < 1)
  if (missing.length) return `${list(missing.map((c) => nodeName(design, c.id)))} took over with only ${copied(missing[0].shard!)} of the records. ${whole(moment.old)} reads asked for one that was left behind.`
  if (databases.length < 2 || databases[0].shard) return undefined
  return `${whole(moment.old)} reads asked a database that does not have the record. ${rules.offered.some((c) => c.type === 'sharding') ? 'Nothing here knows which one does.' : 'They need sharding in front.'}`
}

/** Several databases that each count for themselves. */
function sameNumbers(design: Design, moment: Second): string | undefined {
  const refusing = moment.components.filter((c) => c.ids && c.ids.taken >= 1)
  if (!refusing.length) return undefined
  const who = refusing.length > 2 ? `${refusing.length} databases` : list(refusing.map((c) => nodeName(design, c.id)))
  return `${who} give out the same numbers. ${whole(total(refusing, (c) => c.ids!.taken))} writes are refused, because theirs is taken.`
}

/** How full these databases are together. */
function fullness(shards: ComponentSecond[]): string {
  const [low, high] = [Math.min, Math.max].map((pick) => percent(pick(...shards.map((c) => c.load))))
  return low === high ? low : `${low} to ${high}`
}

/** How full each database is, when it matters that they differ. */
function shardLoads(design: Design, shards: ComponentSecond[], rules: Rules): string {
  const busiest = rules.busiest && shards.find((c) => c.shard!.busiest > 0)
  if (!busiest) return `Every database is ${fullness(shards)} full.`
  return `${nodeName(design, busiest.id)} is ${percent(busiest.load)} full, the others ${fullness(shards.filter((c) => c !== busiest))}.`
}

/** Everyone asks at once, because the cache has just lost what they want. */
function stampede(design: Design, moment: Second, rules: Rules): string | undefined {
  const every = rules.busiest?.leavesEvery
  const caches = moment.components.filter((c) => c.hitShare !== null)
  if (!every || !caches.length || moment.second % every) return undefined
  const asking = whole(total(caches, (c) => c.received) * rules.busiest!.share)
  const queries = whole(total(moment.components, (c) => (c.type === 'database' || c.type === 'read-replica' ? c.received : 0)))
  const start = `What everyone wants is not in ${nodeName(design, caches[0].id)} now. ${asking} requests miss it`
  return caches[0].type === 'lease-cache'
    ? `${start}, one fetches it and the others wait. Only ${queries} queries this second.`
    : `${start} and all ask for it: ${queries} queries at once.`
}

/** Puts one second of the server's timeline into words. */
export function explain(design: Design, moment: Second, rules: Rules): string {
  const worst = worstOf(moment)
  const name = nodeName(design, worst.id)
  const down = moment.components.find((c) => c.state === 'DOWN')
  const without = down ? `${nodeName(design, down.id)} is down. ` : ''
  if (worst.state === 'DOWN') return `${name} is down. ${whole(worst.errors)} ${unit(worst)} failed.`
  const lostInLine = lost(design, moment, rules, worst)
  if (lostInLine) return without + lostInLine
  const stampeding = stampede(design, moment, rules)
  if (stampeding) return without + stampeding
  const same = sameNumbers(design, moment)
  if (same) return without + same
  const astray = wrongPlace(design, moment, rules)
  if (astray && worst.load <= 1) return without + astray
  if (holdsTasks(worst.type)) return `${name} is full. ${whole(worst.errors)} tasks were dropped.`
  if (worst.load > 1) {
    // A server waiting on something slow has room for less, so the slow one is the real problem.
    const normal = rules.offered.find((c) => c.type === worst.type)?.capacity ?? worst.capacity
    const slowest = moment.components
      .filter((c) => isCache(c.type) || ['database', 'nosql-database', 'read-replica', 'object-storage'].includes(c.type))
      .sort((a, b) => b.delayMs - a.delayMs)[0]
    const stuck = worst.type === 'app-server' && worst.capacity < normal * 0.9 && slowest?.delayMs > 100
    const arrive = `${whole(worst.received)} ${unit(worst)} arrive, it can handle ${whole(worst.capacity)}.`
    const line = without + (stuck
      ? `${name} is stuck waiting for ${nodeName(design, slowest.id)}. ${arrive}`
      : worst.received > worst.capacity ? `${name} is overloaded. ${arrive}` : `${name} is still catching up.`)
    const hot = stuck ? slowest : worst
    if (rules.busiest && hot.shard && hot.shard.busiest >= 1) {
      const others = moment.components.filter((c) => c.shard?.inUse && c.type === 'database' && c.id !== hot.id)
      return `${line} ${hot === worst ? 'It' : nodeName(design, hot.id)} has what everyone wants.${others.length ? ` The others are ${fullness(others)} full.` : ''}`
    }
    if (worst.errors >= 1) return `${line} ${whole(worst.waiting)} wait in line and ${whole(worst.errors)} gave up.`
    return `${line} ${whole(worst.waiting)} wait in line, so answers are late.`
  }
  const behind = moment.components.reduce((most, c) => Math.max(most, c.behindSeconds ?? 0), 0)
  if (moment.old >= 1) return `Writes come faster than the replicas can copy. They are ${behind.toFixed(1)} seconds behind, so ${whole(moment.old)} answers were out of date.`
  const shards = moment.components.filter((c) => c.shard && c.type === 'database')
  if (moment.late >= 1 && rules.move && shards.every((c) => c.shard!.inUse && c.shard!.copied === 1) && worst.delayMs <= rules.delayLimitMs) return `${without}Every record is copied. ${whole(moment.late)} requests for the ones that moved were held for a second, and now go to their new database.`
  // Nobody waits for a worker, so it is never why an answer is late.
  const slow = moment.components.find((c) => c.type !== 'worker' && c.delayMs > rules.delayLimitMs)
  if (moment.late >= 1 && slow) return `${without}${nodeName(design, slow.id)} takes ${whole(slow.delayMs)} ms to answer, so answers are late.`
  if (moment.late >= 1 && rules.distanceMs > 0) {
    const cdn = moment.components.find((c) => c.type === 'cdn')
    if (!cdn) return `Files travel a long way to reach viewers, so ${whole(moment.late)} of them are late.`
    return `The CDN had ${Math.round((cdn.hitShare ?? 0) * 100)}% of the files. The other ${whole(moment.late)} came the long way, so they are late.`
  }
  if (moment.late >= 1) return `${without}${name} is almost full, so answers are late.`
  const rooms = moment.components.filter((c) => holdsPeople(c.type) && c.waiting >= 1)
  if (rooms.length) {
    const longest = Math.max(...rooms.map((c) => c.line?.longestSeconds ?? 0))
    const letIn = total(rooms, (c) => c.line?.letIn ?? 0)
    const jumped = total(rooms, (c) => c.line?.outOfTurn ?? 0)
    const crowd = `${whole(total(rooms, (c) => c.waiting))} people wait outside`
    if (jumped >= 1) return `${without}${whole(letIn)} people get in, but ${whole(jumped)} of them came well after others who still wait. The first has been there for ${seconds(longest)}.`
    return `${without}${crowd} and ${whole(letIn)} get in each second. The first has waited ${seconds(longest)}. Nobody is lost.`
  }
  const queue = moment.components.find((c) => holdsTasks(c.type) && c.waiting >= 1)
  if (queue) {
    const pace = total(moment.components, (c) => (c.type === 'worker' ? c.capacity : 0))
    const growing = queue.received > pace
    return `${without}${whole(queue.received)} tasks arrive and the workers can take ${whole(pace)}. ${whole(queue.waiting)} wait in ${nodeName(design, queue.id)}${growing ? ', and it keeps filling up' : ', and it is emptying'}.`
  }
  const copying = shards.filter((c) => !c.shard!.inUse)
  if (copying.length) return `${without}${list(copying.map((c) => nodeName(design, c.id)))} ${copying.length > 1 ? 'have' : 'has'} ${copied(copying[0].shard!)} of the records. Until the switch, the old databases answer everything and make the copies as well.`
  if (moment.limited >= 1) return `${without}One caller sends far too much. The ${nodeName(design, moment.components.find((c) => c.limited)!.id)} turns away ${whole(moment.limited)} of its requests, and nobody else notices.`
  if (down) {
    const alone = !moment.components.some((c) => c.type === down.type && c.state !== 'DOWN')
    return without + (alone && moment.failed >= 1 ? `Nothing else can do its work, so ${whole(moment.failed)} requests fail.` : 'The rest are covering for it.')
  }
  const cache = moment.components.find((c) => isCache(c.type) && c.hitShare !== null)
  if (cache && cache.hitShare! < 0.5) return `${nodeName(design, cache.id)} had ${Math.round(cache.hitShare! * 100)}% of what it was asked for. The rest goes to the ${design.nodes.some((n) => n.type === 'read-replica') ? 'replicas' : 'database'}.`
  if (rules.uniqueIds && shards.length > 1) return 'Everything is keeping up. Every record has a number of its own.'
  if (shards.length > 1) return `Everything is keeping up. ${shardLoads(design, shards, rules)}`
  return 'Everything is keeping up.'
}
