import { useEffect, useState } from 'react'
import type { Change, Design, FinalResult, Grade, Reason, Review, Rules } from '../api.ts'
import { Board } from '../board/Board.tsx'
import { Character } from '../board/characters.tsx'
import { componentName, holdsTasks, inSentence, list, nodeName, one, whole } from '../names.ts'
import { ExplainMore } from './ExplainMore.tsx'

const GRADES: Record<Grade, string> = { GREAT: 'Great', GOOD: 'Good', MISTAKE: 'Mistake', BLUNDER: 'Blunder' }

/** What to add, in words that fit. There can only be one of some, and others cannot be counted. */
function adding(type: string): string {
  if (['sharding', 'backoff', 'jitter-backoff', 'second-storage'].includes(type)) return `Add ${componentName(type)}`
  if (['global-router', 'second-region', 'cold-region', 'load-shedder', 'settings-copy'].includes(type)) return `Add ${one(inSentence(type))}`
  return `Add one ${inSentence(type)}`
}

/** What to do, and which connections that means. Names come from the board that has the component on it. */
function describe(change: Change, before: Design): { action: string; how: string } {
  const board = change.kind === 'ADD' ? change.design : before
  const name = (id: string) => nodeName(board, id)
  const links = (some: Change['connected']) => some.map((link) => `${name(link.from)} → ${name(link.to)}`).join(', ')
  const connect = change.connected.length ? `Connect ${links(change.connected)}.` : ''
  const remove = change.disconnected.length ? `Remove the connection ${links(change.disconnected)}.` : ''
  if (change.kind === 'ADD') {
    const type = change.design.nodes.find((node) => node.id === change.node)!.type
    return { action: adding(type), how: `${connect} ${remove}`.trim() }
  }
  if (change.kind === 'SWAP') {
    const type = inSentence(change.design.nodes.find((node) => node.id === change.node)!.type)
    return { action: `Swap ${name(change.replaced!)} for ${one(type)}`, how: 'It takes over the same connections.' }
  }
  if (change.kind === 'REMOVE') return { action: `Remove ${name(change.node!)}`, how: connect }
  const action = { CONNECT: 'Add one connection', DISCONNECT: 'Remove one connection', MOVE: 'Move one connection' }[change.kind]
  return { action, how: `${connect} ${remove}`.trim() }
}

/** What to blame when it is no component. */
const NOBODY: Partial<Record<Reason, string>> = { FAR: 'Distance to the users.', TWICE: 'Lost answers.', OUTAGE: 'The first region' }

function Bottleneck({ review, design }: { review: Review; design: Design }) {
  const found = review.bottleneck
  if (!found) return <p><strong>None.</strong> Requests were answered well from start to end.</p>
  const queue = design.nodes.some((node) => node.id === found.components[0] && holdsTasks(node.type))
  const names = list(found.components.map((id) => nodeName(design, id)))
  const [caused, all] = [whole(found.requests), whole(found.allRequests)]
  const share = caused === all ? `all ${all}` : `${caused} of the ${all}`
  const what = {
    DOWN: 'went down.',
    OVERLOADED: 'got more work than there was room for.',
    SLOW: 'took too long to answer.',
    BEHIND: 'fell behind copying writes, so answers were out of date.',
    FAR: 'Files that were not on a CDN had to travel far.',
    WAITED: queue ? 'kept tasks waiting too long. Only workers empty it.' : 'kept people waiting too long. Some gave up or never got in.',
    UNFAIR: 'let people in before others who came earlier.',
    MISSING: 'took over before all of the records were copied. What was left behind is gone.',
    ASTRAY: 'were asked for records that another database has. Nothing here knows which one has what.',
    TWICE: names ? 'forgot what was done already, so writes were done a second time.' : 'Answers got lost, and the apps sent their writes again. Nothing remembers what was done already.',
    SPLIT: 'took writes that the other database never saw, while the two could not reach each other. Now neither has everything.',
    OUTAGE: 'went dark, with everything in it.',
    TAKEN: 'hand out the same numbers, because each counts for itself. The second record with a number is refused.',
  }[found.reason]
  return (
    <>
      <p>
        <strong>{names || NOBODY[found.reason]}</strong> {what}
        {found.startedBy && ` It started when ${nodeName(design, found.startedBy)} went down.`}
      </p>
      <p className="how">
        Caused {share} requests that {found.reason === 'TWICE' ? 'were done twice, failed or came late' : found.reason === 'UNFAIR' || found.reason === 'WAITED' ? 'went wrong' : 'failed, came late or were out of date'}. Worst at second {found.worstSecond + 1}.
      </p>
    </>
  )
}

export interface Reviewing {
  /** Missing while it is on its way, and if it never came. */
  review?: Review
  failed: boolean
  again: () => void
}

/**
 * Asks for the review of a result that is already on the screen.
 *
 * @param load null while there is nothing to review
 * @param of changes with what is reviewed
 */
export function useReview(load: (() => Promise<Review>) | null, of: string): Reviewing {
  const [answer, setAnswer] = useState<{ of: string; review?: Review }>()
  const [tries, setTries] = useState(0)

  useEffect(() => {
    if (!load) return
    let wanted = true
    load().then((review) => wanted && setAnswer({ of, review }), () => wanted && setAnswer({ of }))
    return () => { wanted = false }
  }, [of, tries]) // the function is a new one each time

  const here = answer?.of === of ? answer : undefined
  return {
    review: here?.review,
    failed: !!here && !here.review,
    again: () => {
      setAnswer(undefined)
      setTries(tries + 1)
    },
  }
}

interface SummaryProps {
  reviewing: Reviewing
  design: Design
  result: FinalResult
  rules: Rules
  /** Whether the score on the screen counts attacks too. */
  attacked: boolean
}

/** The two things to learn first. */
export function ReviewSummary({ reviewing: { review, failed, again }, design, result, rules, attacked }: SummaryProps) {
  if (failed) {
    return (
      <div className="review">
        <h3>Biggest bottleneck</h3>
        <p>The review did not load.</p>
        <div className="buttons"><button type="button" onClick={again}>Try again</button></div>
      </div>
    )
  }
  if (!review) {
    return (
      <div className="review" aria-busy="true">
        <h3>Biggest bottleneck</h3>
        <p className="how">Looking for it…</p>
        <h3>Best single change</h3>
        <p className="how">Testing every change you could have made…</p>
      </div>
    )
  }
  const best = review.best && describe(review.best.change, design)
  return (
    <div className="review">
      <h3>Biggest bottleneck</h3>
      <Bottleneck review={review} design={design} />
      <h3>Best single change</h3>
      {best ? (
        <>
          <p><strong>{best.action}: {review.best!.before} → {review.best!.after}</strong></p>
          <p className="how">{best.how}</p>
        </>
      ) : (
        <p>No single change that is allowed here gives a higher score.</p>
      )}
      <ExplainMore review={review} design={design} result={result} rules={rules} attacked={attacked} />
    </div>
  )
}

export function ReviewDetails({ review, design, offered }: { review: Review; design: Design; offered: Rules['offered'] }) {
  const { marks, stronger } = review
  return (
    <>
      <details>
        <summary>Marks for each component</summary>
        <ul className="marks">
          {marks.map((mark) => (
            <li key={mark.component}>
              <Character type={design.nodes.find((n) => n.id === mark.component)!.type} size={44} />
              <strong>{nodeName(design, mark.component)}</strong>
              <span className={`grade ${mark.grade?.toLowerCase() ?? ''}`}>
                {mark.grade ? GRADES[mark.grade] : 'Not graded'}
              </span>
              <small>{mark.grade ? `Score without it: ${mark.without}` : 'The design cannot run without it'}</small>
            </li>
          ))}
        </ul>
      </details>
      {stronger && (
        <details>
          <summary>A stronger design</summary>
          <p>Score {stronger.score} for ${stronger.cost}, made by repeating the best single change.</p>
          <ol>
            {stronger.steps.map((step, i) => {
              const { action, how } = describe(step.change, i ? stronger.steps[i - 1].change.design : design)
              return <li key={i}><strong>{action}: {step.before} → {step.after}</strong> <span className="how">{how}</span></li>
            })}
          </ol>
          <Board design={stronger.design} offered={offered} />
        </details>
      )}
    </>
  )
}
