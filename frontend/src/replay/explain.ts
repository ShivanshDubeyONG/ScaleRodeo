import type { ComponentSecond, Design, Rules, Second } from '../api.ts'
import { nodeName, STATES, unitOf, whole } from '../names.ts'

const unit = (c: ComponentSecond) => unitOf(c.type)

/** The component to look at: the one that loses the most, or else the fullest. */
export function worstOf(moment: Second): ComponentSecond {
  // A full queue or a busy worker is doing its job, so they only come up when something is lost.
  return [...moment.components]
    .filter((c) => c.errors > 0 || (c.type !== 'queue' && c.type !== 'worker'))
    .sort((a, b) => b.errors - a.errors || b.load - a.load)[0] ?? moment.components[0]
}

/** One component's second in words. */
export function describe(design: Design, c: ComponentSecond): string {
  const line = `${nodeName(design, c.id)}, ${STATES[c.state].toLowerCase()}. ${whole(c.received)} ${unit(c)} arrive, it can handle ${whole(c.capacity)}.`
  return [line, c.waiting >= 1 && `${whole(c.waiting)} wait.`, c.errors >= 1 && `${whole(c.errors)} failed.`].filter(Boolean).join(' ')
}

/** Puts one second of the server's timeline into words. */
export function explain(design: Design, moment: Second, rules: Rules): string {
  const worst = worstOf(moment)
  const name = nodeName(design, worst.id)
  const down = moment.components.find((c) => c.state === 'DOWN')
  const without = down ? `${nodeName(design, down.id)} is down. ` : ''
  if (worst.state === 'DOWN') return `${name} is down. ${whole(worst.errors)} ${unit(worst)} failed.`
  if (worst.type === 'queue') return `${name} is full. ${whole(worst.errors)} tasks were dropped.`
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
  const queue = moment.components.find((c) => c.type === 'queue' && c.waiting >= 1)
  if (queue) {
    const pace = moment.components.reduce((sum, c) => sum + (c.type === 'worker' ? c.capacity : 0), 0)
    const growing = queue.received > pace
    return `${without}${whole(queue.received)} tasks arrive and the workers can take ${whole(pace)}. ${whole(queue.waiting)} wait in ${nodeName(design, queue.id)}${growing ? ', and it keeps filling up' : ', and it is emptying'}.`
  }
  if (down) return `${without}The rest are covering for it.`
  const cache = moment.components.find((c) => c.type === 'cache' && c.hitShare !== null)
  if (cache && cache.hitShare! < 0.5) return `${nodeName(design, cache.id)} had ${Math.round(cache.hitShare! * 100)}% of what it was asked for. The rest goes to the ${design.nodes.some((n) => n.type === 'read-replica') ? 'replicas' : 'database'}.`
  return 'Everything is keeping up.'
}
