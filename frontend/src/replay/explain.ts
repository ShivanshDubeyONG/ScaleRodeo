import type { ComponentSecond, Design, Rules, Second } from '../api.ts'
import { answers } from '../board/PartCard.tsx'
import { holdsPeople, holdsTasks, nodeName, STATES, unitOf, whole } from '../names.ts'

const unit = (c: ComponentSecond) => unitOf(c.type)
const total = (some: ComponentSecond[], what: (c: ComponentSecond) => number) => some.reduce((sum, c) => sum + what(c), 0)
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
export function describe(design: Design, c: ComponentSecond): string {
  const start = `${nodeName(design, c.id)}, ${STATES[c.state].toLowerCase()}. ${whole(c.received)} ${unit(c)} arrive`
  if (c.limited !== null) return `${start}. ${whole(c.limited)} of them are turned away, because one caller sent more than its share.`
  const { line } = c
  return [
    line ? `${start}, ${whole(line.letIn)} ${holdsPeople(c.type) ? 'get in' : 'are started'}.` : `${start}, it can handle ${whole(c.capacity)}.`,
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

/** Puts one second of the server's timeline into words. */
export function explain(design: Design, moment: Second, rules: Rules): string {
  const worst = worstOf(moment)
  const name = nodeName(design, worst.id)
  const down = moment.components.find((c) => c.state === 'DOWN')
  const without = down ? `${nodeName(design, down.id)} is down. ` : ''
  if (worst.state === 'DOWN') return `${name} is down. ${whole(worst.errors)} ${unit(worst)} failed.`
  const lostInLine = lost(design, moment, rules, worst)
  if (lostInLine) return without + lostInLine
  if (holdsTasks(worst.type)) return `${name} is full. ${whole(worst.errors)} tasks were dropped.`
  if (worst.load > 1) {
    // A server waiting on something slow has room for less, so the slow one is the real problem.
    const normal = rules.offered.find((c) => c.type === worst.type)?.capacity ?? worst.capacity
    const slowest = moment.components
      .filter((c) => ['database', 'read-replica', 'cache', 'object-storage'].includes(c.type))
      .sort((a, b) => b.delayMs - a.delayMs)[0]
    const stuck = worst.type === 'app-server' && worst.capacity < normal * 0.9 && slowest?.delayMs > 100
    const arrive = `${whole(worst.received)} ${unit(worst)} arrive, it can handle ${whole(worst.capacity)}.`
    const line = without + (stuck
      ? `${name} is stuck waiting for ${nodeName(design, slowest.id)}. ${arrive}`
      : worst.received > worst.capacity ? `${name} is overloaded. ${arrive}` : `${name} is still catching up.`)
    if (worst.errors >= 1) return `${line} ${whole(worst.waiting)} wait in line and ${whole(worst.errors)} gave up.`
    return `${line} ${whole(worst.waiting)} wait in line, so answers are late.`
  }
  const behind = moment.components.reduce((most, c) => Math.max(most, c.behindSeconds ?? 0), 0)
  if (moment.old >= 1) return `Writes come faster than the replicas can copy. They are ${behind.toFixed(1)} seconds behind, so ${whole(moment.old)} answers were out of date.`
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
  if (moment.limited >= 1) return `${without}One caller sends far too much. The ${nodeName(design, moment.components.find((c) => c.limited)!.id)} turns away ${whole(moment.limited)} of its requests, and nobody else notices.`
  if (down) return `${without}The rest are covering for it.`
  const cache = moment.components.find((c) => c.type === 'cache' && c.hitShare !== null)
  if (cache && cache.hitShare! < 0.5) return `${nodeName(design, cache.id)} had ${Math.round(cache.hitShare! * 100)}% of what it was asked for. The rest goes to the ${design.nodes.some((n) => n.type === 'read-replica') ? 'replicas' : 'database'}.`
  return 'Everything is keeping up.'
}
