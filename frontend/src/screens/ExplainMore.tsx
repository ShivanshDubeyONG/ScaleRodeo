import type { Change, Design, FinalResult, Reason, Review, Rules } from '../api.ts'
import { cost } from '../board/edit.ts'
import { componentName, nodeName, roleOf, whole } from '../names.ts'
import { describe, explain } from '../replay/explain.ts'
import { pointsOf } from './Versus.tsx'

interface Props {
  review: Review
  /** The board that was submitted, and its final test. */
  design: Design
  result: FinalResult
  rules: Rules
  /** Whether the score on the screen counts attacks too, which a review never does. */
  attacked: boolean
}

/** Why it goes wrong, whatever the board looks like. */
function why(reason: Reason, { delayLimitMs, distanceMs, maxWaitSeconds, fairWithinSeconds }: Rules): string {
  return {
    DOWN: 'Nothing that is down answers. Whatever needs it fails, unless something else can do its work.',
    OVERLOADED: 'Each component has room for only so much work in a second. The rest waits in line, comes late or fails.',
    SLOW: `Everything that asks a slow component has to wait for it, and after ${whole(delayLimitMs)} ms an answer counts as late.`,
    BEHIND: 'It is a copy, and new data gets there a moment later. Until then it answers with old data.',
    FAR: `Files that come the long way take ${whole(distanceMs)} ms longer, and after ${whole(delayLimitMs)} ms an answer counts as late.`,
    WAITED: `${maxWaitSeconds ? `After ${maxWaitSeconds} seconds in line it is too late, and whatever` : 'Whatever'} is still in line when the test ends is lost.`,
    UNFAIR: `It counts as out of turn when someone gets in who came more than ${fairWithinSeconds} seconds after someone who still waits.`,
    MISSING: 'A database can only find the records it has. The ones that were not copied in time are missing from then on.',
    ASTRAY: 'Each record is on one database only, and asking another one for it finds nothing.',
    TAKEN: 'Each one counts on its own, so they give out the same numbers, and a number can be used only once.',
    TWICE: 'An answer can get lost after the write is done. The app cannot tell, so it sends the write again.',
    SPLIT: 'Both kept taking writes while they could not reach each other, so each has some that the other misses.',
    OUTAGE: 'Everything in a region goes dark together. Only something in another region can still answer.',
  }[reason]
}

/** The worst second in the words of the replay, and what the bottleneck did in it, if those words are about something else. */
function worst({ components, worstSecond }: NonNullable<Review['bottleneck']>, design: Design, result: FinalResult, rules: Rules): string {
  const moment = result.timeline[worstSecond]
  const told = explain(design, moment, rules)
  const [blamed] = components.some((id) => told.includes(nodeName(design, id))) ? []
    : moment.components.filter((c) => components.includes(c.id)).sort((a, b) => b.errors - a.errors || b.load - a.load)
  return `Second ${worstSecond + 1} was the worst. ${told}${blamed ? ` ${describe(design, blamed, rules)}` : ''}`
}

/** "Read replica: a copy of the database, only for reading." */
const does = (type: string) => `${componentName(type)}: ${roleOf(type).replace(/^[A-Z](?=[a-z ])/, (first) => first.toLowerCase())}.`

/** What is different on the board, and what the component in it is for. */
function effect(change: Change, before: Design): string {
  const typeIn = (design: Design, id: string | null) => design.nodes.find((node) => node.id === id)?.type ?? ''
  if (change.kind === 'ADD') {
    const type = typeIn(change.design, change.node)
    const now = before.nodes.filter((node) => node.type === type).length
    return `${does(type)} You had ${now || 'none'}, and with this there ${now ? `are ${now + 1}` : 'is one'}.`
  }
  if (change.kind === 'SWAP') return `One takes the place of the other. ${does(typeIn(before, change.replaced))} ${does(typeIn(change.design, change.node))}`
  if (change.kind === 'REMOVE') return `${does(typeIn(before, change.node))} The test went better without this one.`
  const [on, off] = [change.connected[0], change.disconnected[0]]
  const name = (id: string) => nodeName(before, id)
  if (!on) return `No more traffic goes from ${name(off.from)} to ${name(off.to)}. The test went better without that connection.`
  const now = !off ? `can go from ${name(on.from)} to ${name(on.to)} too`
    : on.from === off.from ? `goes from ${name(on.from)} to ${name(on.to)} now, not to ${name(off.to)}`
      : `goes to ${name(on.to)} from ${name(on.from)} now, not from ${name(off.from)}`
  return `Traffic ${now}. ${does(typeIn(before, on.to))}`
}

/** The review in more words. Everything here comes from the review and the final test that are on the screen already. */
export function explanation({ review: { bottleneck, best }, design, result, rules, attacked }: Props): { title: string; text: string }[] {
  const perfect = result.score.total >= pointsOf({ score: result.score, attacked: null }).reduce((sum, { most }) => sum + most, 0)
  const observed = {
    title: 'What the test showed',
    text: bottleneck
      ? `${worst(bottleneck, design, result, rules)} ${why(bottleneck.reason, rules)}`
      : `Nothing failed, came late or got old data.${perfect ? '' : ` All that is left to gain is a lower cost. This design costs $${result.overall.cost}.`}`,
  }
  if (!best) {
    return [observed, {
      title: 'What a change would do',
      text: perfect ? 'Nothing. This is the highest score there is.' : `Every single change that is allowed here was tried in the same final test, and none scored more than ${result.score.total}. ${bottleneck ? 'So no single change is enough for what you see above. ' : ''}Only one change at a time was tried. A design that differs in more ways can still score higher.`,
    }]
  }
  const [before, after] = [cost(rules, design), cost(rules, best.change.design)]
  const gained = best.after - best.before
  return [observed, { title: 'What the change does', text: effect(best.change, design) }, {
    title: 'What it did to the score',
    text: `The same final test ran again with only this change. The score went from ${best.before} to ${best.after}, which is ${gained} ${gained === 1 ? 'point' : 'points'} more. The cost ${before === after ? `stays $${before}` : `goes from $${before} to $${after}`}.${attacked ? ' Both scores are for the design alone, without the attacks.' : ''}`,
  }]
}

export function ExplainMore(props: Props) {
  return (
    <details className="explain-more">
      <summary>Explain more</summary>
      {explanation(props).map(({ title, text }) => <div key={title}><h4>{title}</h4><p>{text}</p></div>)}
    </details>
  )
}
