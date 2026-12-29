import { type ReactNode, useEffect, useState } from 'react'
import { getAccount, type MatchResult, type Played } from '../api.ts'
import { BADGES, whole } from '../names.ts'
import { percent } from './Results.tsx'

export function headlineOf({ outcome, reason }: MatchResult, name: string): string {
  if (reason === 'BOTH_TIME' || reason === 'BOTH_LEFT') return 'Nobody won'
  return { WIN: 'You won', LOSS: `${name} won`, DRAW: 'Draw' }[outcome]
}

/** What decided it, in one or two sentences. */
function why({ outcome, reason, you, opponent }: MatchResult, name: string): string {
  switch (reason) {
    case 'TIME': return `The time was up before you submitted, so ${name} wins.`
    case 'THEIR_TIME': return `${name} did not submit in time, so you win.`
    case 'BOTH_TIME': return 'Neither of you submitted in time, so it is a loss for both.'
    case 'LEFT': return `You were away for too long, so ${name} wins.`
    case 'THEY_LEFT': return `${name} left the match and did not come back in time, so you win.`
    case 'BOTH_LEFT': return 'You were both away for too long, so it is a loss for both.'
  }
  if (!you || !opponent) return ''
  const gap = Math.abs(you.total - opponent.total)
  const close = gap === 0 ? 'The scores are the same' : `The scores are only ${gap} ${gap === 1 ? 'point' : 'points'} apart`
  if (reason === 'EVEN') return `${close}, and both designs cost $${you.overall.cost}.`
  const [winner, loser] = outcome === 'WIN' ? [you, opponent] : [opponent, you]
  if (reason === 'QUICK') return `${close}, so quick-fire decided.`
  if (reason === 'QUICK_EVEN') return `${close}, and quick-fire was level too.`
  if (reason === 'COST') return `${close}, so the cheaper design wins: $${winner.overall.cost} against $${loser.overall.cost}.`
  const theirs = pointsOf(loser)
  const lead = pointsOf(winner).map((part, i) => ({ ...part, behind: theirs[i].points }))
  const { name: part, most, points, behind } = lead.reduce((best, each) => (each.points - each.behind > best.points - best.behind ? each : best))
  return `What made the difference was ${reasonFor(part)}: ${Math.round(points)} against ${Math.round(behind)} of ${most} points.`
}

const reasonFor = (part: string) => (part === 'Goal' ? 'meeting the goal' : part.toLowerCase())

/** What the score is made of. Attacks take their points from the design's. */
export function pointsOf({ score, attacked }: Pick<Played, 'score' | 'attacked'>): { name: string; most: number; points: number }[] {
  const share = 1 - (attacked?.most ?? 0) / 100
  return [
    { name: 'Goal', most: 60 * share, points: score.goalPoints * share },
    { name: 'Low cost', most: 20 * share, points: score.costPoints * share },
    { name: 'Surviving failures', most: 20 * share, points: score.failurePoints * share },
    ...(attacked ? [{ name: 'Surviving attacks', most: attacked.most, points: attacked.points }] : []),
  ]
}

interface Line {
  name: string
  value: (side: Played) => string
  /** Higher is better. */
  rank: (side: Played) => number
}

const partLines = (side: Played): Line[] => pointsOf(side).map(({ name }, i) => {
  const points = (each: Played) => Math.round(pointsOf(each)[i].points)
  return { name, value: (each) => String(points(each)), rank: points }
})

const LINES: Line[] = [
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
  /** How the attacks and quick-fire went, if there were any. */
  quick: ReactNode
  /** The Supply Crate, if this match earned one. */
  crate: ReactNode
  /** The button to look at the other design. */
  other: ReactNode
}

/** Who won, why, and both designs next to each other. */
export function Versus({ result, name, error, quick, crate, other }: Props) {
  const { you, opponent, badge, rating } = result
  return (
    <div className="versus">
      <h2>{headlineOf(result, name)}</h2>
      {error && <p className="bad" role="alert">{error}</p>}
      <p>{why(result, name)}</p>
      {quick}
      {rating && <RatingChange {...rating} />}
      {badge && <Earned badge={badge} />}
      {crate}
      {(you || opponent) && <table>
        <thead>
          <tr><td /><th scope="col">You</th><th scope="col">{name}</th></tr>
          <tr className="total"><th scope="row">Score</th><td>{you ? you.total : 'None'}</td><td>{opponent ? opponent.total : 'None'}</td></tr>
        </thead>
        <tbody>
          {[...partLines((you ?? opponent)!), ...LINES].map((line) => (
            <tr key={line.name}>
              <th scope="row">{line.name}</th>
              <td className={you && opponent && line.rank(you) > line.rank(opponent) ? 'better' : ''}>{you ? line.value(you) : ''}</td>
              <td className={you && opponent && line.rank(opponent) > line.rank(you) ? 'better' : ''}>{opponent ? line.value(opponent) : ''}</td>
            </tr>
          ))}
        </tbody>
      </table>}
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
