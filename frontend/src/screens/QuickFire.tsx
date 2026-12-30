import { type ReactNode, useState } from 'react'
import { answerInMatch, type Match, type Mode, type Quick, type QuickQuestion } from '../api.ts'
import { Stand } from './ArenaScene.tsx'
import { Place } from './Place.tsx'

interface Props {
  mode: Mode
  match: Match
  quick: Quick
  clock: string
  /** What the opponent is doing. */
  news: ReactNode
  onMatch: (match: Match) => void
}

/** A few questions after a close match, for both players at the same time. The server says when each one opens and closes. */
export function QuickFire({ mode, match, quick, clock, news, onMatch }: Props) {
  const { asked, open, questions, score, opponentScore } = quick
  const { name } = match.opponent
  const number = asked.length
  const now = asked.at(-1)
  return (
    <Place title={clock} label={now && !open ? undefined : `${clock} left`} corner={<strong className="chip">Quick-fire</strong>} right={<span className="chip"><span>{news}</span></span>} layout="quick">
      {now
        ? <Question key={number} mode={mode} id={match.id} number={number - 1} of={questions} asked={now} open={open} name={name} onMatch={onMatch} />
        : (
          <section className="card large ask">
            <h2>{score === opponentScore ? `Both designs scored ${score}` : `${score} against ${opponentScore}`}</h2>
            <p>That is too close to call. {questions} questions decide, and {name} gets the same ones at the same time.</p>
            <p>If only one of you is right, they get the point. If you both are, the faster one does.</p>
            <p><strong>The first question comes in {clock}.</strong></p>
          </section>
        )}
      <div className="points" role="status">
        <Rival type="load-balancer" name="You" points={won(quick, 'YOU')} />
        <Rival type="cache" name={name} points={won(quick, 'THEM')} />
      </div>
    </Place>
  )
}

interface QuestionProps {
  mode: Mode
  id: string
  /** Counted from 0. */
  number: number
  of: number
  asked: QuickQuestion
  open: boolean
  name: string
  onMatch: (match: Match) => void
}

function Question({ mode, id, number, of, asked, open, name, onMatch }: QuestionProps) {
  /** What was tapped, until the server has it. */
  const [tapped, setTapped] = useState<number>()
  const [error, setError] = useState('')
  const { question, options, right, theirs, why, point } = asked
  const yours = asked.yours ?? tapped

  function answer(choice: number) {
    setTapped(choice)
    setError('')
    answerInMatch(mode, id, number, choice).then(onMatch, (e: Error) => {
      setError(e.message)
      setTapped(undefined)
    })
  }

  return (
    <section className="card large ask">
      <p className="count">Question {number + 1} of {of}</p>
      <h2>{question}</h2>
      <ol>
        {options.map((option, i) => (
          <li key={option}>
            <button
              type="button"
              className={i === right ? 'right' : right !== null && i === yours ? 'wrong' : ''}
              aria-pressed={i === yours}
              disabled={!open || yours !== undefined}
              onClick={() => answer(i)}
            >
              <span>{option}</span>
              {right !== null && (i === yours || i === theirs) && <small>{[i === yours && 'You', i === theirs && name].filter(Boolean).join(', ')}</small>}
            </button>
          </li>
        ))}
      </ol>
      <p className={error ? 'bad' : ''} role="status">
        {error || (open
          ? yours === undefined ? 'Your first answer counts.' : `Your answer is in. ${name}'s is shown when the time is up.`
          : <><strong>{pointFor(point, name)}</strong> {why}</>)}
      </p>
    </section>
  )
}

function pointFor(point: QuickQuestion['point'], name: string) {
  return point === 'YOU' ? 'Your point.' : point === 'THEM' ? `${name}'s point.` : 'No point.'
}

const won = ({ asked }: Quick, who: 'YOU' | 'THEM') => asked.filter((each) => each.point === who).length

/** One of the two from the arena, with the points so far. */
function Rival({ type, name, points }: { type: string; name: string; points: number }) {
  return (
    <div>
      <Stand type={type} />
      <p className="navy plate-name"><span>{name}</span> <strong>{points}</strong></p>
    </div>
  )
}

const seconds = (ms: number) => `${(ms / 1000).toFixed(1)} s`

/** How it went, on the result of the match. */
export function QuickScore({ quick, name }: { quick: Quick; name: string }) {
  /** Right or wrong, and how fast. */
  const say = (asked: QuickQuestion, choice: number | null, ms: number | null) =>
    choice === null ? 'no answer' : choice === asked.right ? `right in ${seconds(ms ?? 0)}` : 'wrong'
  return (
    <details className="challenge">
      <summary>Quick-fire: {won(quick, 'YOU')} to {won(quick, 'THEM')}</summary>
      <ol className="answers">
        {quick.asked.map((asked) => (
          <li key={asked.question}>
            <strong>{asked.question}</strong> {asked.options[asked.right ?? 0]}. {asked.why}
            <small>You: {say(asked, asked.yours, asked.yourMs)}. {name}: {say(asked, asked.theirs, asked.theirMs)}. {pointFor(asked.point, name)}</small>
          </li>
        ))}
      </ol>
    </details>
  )
}
