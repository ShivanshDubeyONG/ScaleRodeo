import { type ReactNode, useEffect, useState } from 'react'
import { getAccount, type MatchResult, type Played } from '../api.ts'
import { BADGES, whole } from '../names.ts'
import { percent } from './Results.tsx'

export function headlineOf({ outcome }: MatchResult, name: string): string {
  return { WIN: 'You won', LOSS: `${name} won`, DRAW: 'Draw' }[outcome]
}

/** What decided it, in one or two sentences. */
function why({ outcome, reason, you, opponent }: MatchResult, name: string): string {
  if (!you) return `The time was up before you submitted, so ${name} wins.`
  const gap = Math.abs(you.score.total - opponent.score.total)
  const close = gap === 0 ? 'The scores are the same' : `The scores are only ${gap} ${gap === 1 ? 'point' : 'points'} apart`
  if (reason === 'EVEN') return `${close}, and both designs cost $${you.overall.cost}.`
  const [winner, loser] = outcome === 'WIN' ? [you, opponent] : [opponent, you]
  if (reason === 'COST') return `${close}, so the cheaper design wins: $${winner.overall.cost} against $${loser.overall.cost}.`
  const { name: part, most, points } = PARTS.reduce((best, each) =>
    each.points(winner) - each.points(loser) > best.points(winner) - best.points(loser) ? each : best)
  return `What made the difference was ${reasonFor(part)}: ${Math.round(points(winner))} against ${Math.round(points(loser))} of ${most} points.`
}

const reasonFor = (part: string) => (part === 'Goal' ? 'meeting the goal' : part.toLowerCase())

const PARTS = [
  { name: 'Goal', most: 60, points: (side: Played) => side.score.goalPoints },
  { name: 'Low cost', most: 20, points: (side: Played) => side.score.costPoints },
  { name: 'Surviving failures', most: 20, points: (side: Played) => side.score.failurePoints },
]

interface Line {
  name: string
  value: (side: Played) => string
  /** Higher is better. */
  rank: (side: Played) => number
}

const LINES: Line[] = [
  ...PARTS.map(({ name, points }) => ({
    name,
    value: (side: Played) => String(Math.round(points(side))),
    rank: (side: Played) => Math.round(points(side)),
  })),
  { name: 'Good answers', value: (side) => percent(side.overall.goodShare), rank: (side) => Math.floor(side.overall.goodShare * 1000) },
  {
    name: 'p99 delay',
    value: ({ overall }) => (overall.p99DelayMs === null ? 'None' : `${whole(overall.p99DelayMs)} ms`),
    rank: ({ overall }) => -(overall.p99DelayMs === null ? Infinity : Math.round(overall.p99DelayMs)),
  },
  { name: 'Cost', value: (side) => `$${side.overall.cost}`, rank: (side) => -side.overall.cost },
]

interface Props {
  result: MatchResult
  name: string
  error: string
  /** The Supply Crate, if this match earned one. */
  crate: ReactNode
  /** The button to look at the other design. */
  other: ReactNode
}

/** Who won, why, and both designs next to each other. */
export function Versus({ result, name, error, crate, other }: Props) {
  const { you, opponent, badge, rating } = result
  return (
    <div className="versus">
      <h2>{headlineOf(result, name)}</h2>
      {error && <p className="bad" role="alert">{error}</p>}
      <p>{why(result, name)}</p>
      {rating && <RatingChange {...rating} />}
      {badge && <Earned badge={badge} />}
      {crate}
      <table>
        <thead>
          <tr><td /><th scope="col">You</th><th scope="col">{name}</th></tr>
          <tr className="total"><th scope="row">Score</th><td>{you ? you.score.total : 'None'}</td><td>{opponent.score.total}</td></tr>
        </thead>
        <tbody>
          {LINES.map((line) => (
            <tr key={line.name}>
              <th scope="row">{line.name}</th>
              <td className={you && line.rank(you) > line.rank(opponent) ? 'better' : ''}>{you ? line.value(you) : ''}</td>
              <td className={you && line.rank(opponent) > line.rank(you) ? 'better' : ''}>{line.value(opponent)}</td>
            </tr>
          ))}
        </tbody>
      </table>
      {other}
    </div>
  )
}

function RatingChange({ before, after, arenaBefore, arenaAfter }: NonNullable<MatchResult['rating']>) {
  const change = after - before
  return (
    <>
      <p className="rating">
        Rating <strong>{before} → {after}</strong>
        <b className={change < 0 ? 'bad' : change > 0 ? 'ok' : ''}>{change < 0 ? `−${-change}` : `+${change}`}</b>
      </p>
      {arenaAfter > arenaBefore && <p className="earned"><span className="tag">Arena {arenaAfter} is open</span> Your next match is there.</p>}
      {arenaAfter < arenaBefore && <p>You drop to <strong>Arena {arenaAfter}</strong>. Your next match is there.</p>}
    </>
  )
}

function Earned({ badge }: { badge: string }) {
  const [guest, setGuest] = useState(false)
  useEffect(() => {
    getAccount().then((account) => setGuest(!account.name), () => undefined)
  }, [])
  return (
    <p className="earned">
      <span className="tag">Badge earned</span> <strong>{BADGES[badge]?.name ?? badge}</strong>{' '}
      {guest && <a href="#/sign-up">Sign up to see it in your profile</a>}
    </p>
  )
}
