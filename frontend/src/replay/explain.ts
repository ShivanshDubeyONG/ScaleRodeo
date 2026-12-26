import type { Design, Second } from '../api.ts'
import { nodeName } from '../names.ts'

const whole = (n: number) => Math.round(n).toLocaleString('en')

/** Puts one second of the server's timeline into words. */
export function explain(design: Design, moment: Second): string {
  const worst = [...moment.components].sort((a, b) => b.errors - a.errors || b.load - a.load)[0]
  const name = nodeName(design, worst.id)
  if (worst.state === 'DOWN') return `${name} is down. ${whole(worst.errors)} requests failed.`
  const down = moment.components.find((c) => c.state === 'DOWN')
  if (worst.load > 1) {
    const line = `${name} is overloaded. ${whole(worst.received)} requests arrive, it can handle ${whole(worst.capacity)}.`
    if (worst.errors >= 1) return `${line} ${whole(worst.waiting)} wait in line and ${whole(worst.errors)} gave up.`
    return `${line} ${whole(worst.waiting)} wait in line, so answers are late.`
  }
  if (moment.late > 0) return `${name} is almost full, so answers are late.`
  if (down) return `${nodeName(design, down.id)} is down, and the rest are covering for it.`
  return 'Everything is keeping up.'
}
