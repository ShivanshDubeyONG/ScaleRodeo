import type { ReactNode } from 'react'
import type { Design, FinalResult, Overall, Rules, TestResult } from '../api.ts'
import { Row } from '../board/PartCard.tsx'
import { whole } from '../names.ts'
import { ReviewDetails, ReviewSummary } from './Review.tsx'
import { Stars } from './Stars.tsx'

export const percent = (share: number) => `${(Math.floor(share * 1000) / 10).toFixed(1)}%`

interface Stat {
  name: string
  value: string
  note?: string
  bad?: boolean
}

/** The numbers of a run, most important first. */
export function stats(rules: Rules, overall: Overall): Stat[] {
  return [
    { name: 'Good', value: percent(overall.goodShare), note: `goal ${percent(rules.target)}`, bad: !overall.goalMet },
    {
      name: 'p99 delay',
      value: overall.p99DelayMs === null ? 'None' : `${whole(overall.p99DelayMs)} ms`,
      note: `limit ${rules.delayLimitMs} ms`,
      bad: (overall.p99DelayMs ?? 0) > rules.delayLimitMs,
    },
    ...(overall.longestWaitSeconds === null ? [] : [{
      name: 'Longest wait',
      value: `${overall.longestWaitSeconds} s`,
      note: `limit ${rules.maxWaitSeconds} s`,
      bad: overall.longestWaitSeconds >= rules.maxWaitSeconds,
    }]),
    { name: 'Uptime', value: percent(overall.uptime) },
    ...(overall.failureGoodShare === null ? [] : [{ name: 'Good, during failures', value: percent(overall.failureGoodShare) }]),
    { name: 'Cost', value: `$${overall.cost}`, note: rules.budget ? `budget $${rules.budget}` : undefined },
  ]
}

interface Props {
  title: string
  rules: Rules
  /** The board this result belongs to. */
  design: Design
  result: TestResult | FinalResult
  /** Takes the place of the score, for a match. */
  headline?: ReactNode
  /** The component being looked at. */
  children: ReactNode
}

export function Results({ title, rules, design, result, headline, children }: Props) {
  const { overall } = result
  const final = 'score' in result ? result : undefined
  const numbers = (
    <dl>{stats(rules, overall).map((stat) => <Row key={stat.name} {...stat} />)}</dl>
  )
  if (!final) {
    return (
      <>
        <section className="card results">
          <h2>{title}</h2>
          {numbers}
          <p className="how">Not saved.</p>
        </section>
        {children}
      </>
    )
  }
  return (
    <>
      <section className="card results">
        {headline ?? (
          <div className="score">
            <h2>{title}</h2>
            <strong>{final.score.total}</strong>
            <div>
              <small>Score rating</small>
              <Stars count={final.score.stars} size={30} />
            </div>
          </div>
        )}
        <p>
          <strong className={overall.goalMet ? 'ok' : 'bad'}>{headline ? 'Goal' : 'Level objective'} {overall.goalMet ? 'met' : 'missed'}.</strong>{' '}
          {percent(overall.goodShare)} good in normal time, target {percent(rules.target)}.
        </p>
        <ReviewSummary review={final.review} design={design} />
      </section>
      {children}
      <section className="card more">
        <h2>The numbers</h2>
        <dl>
          <Row name="Goal" value={`${Math.round(final.score.goalPoints)} of 60`} />
          <Row name="Low cost" value={`${Math.round(final.score.costPoints)} of 20`} />
          <Row name="Surviving failures" value={`${Math.round(final.score.failurePoints)} of 20`} />
        </dl>
        {numbers}
      </section>
      <section className="card more">
        <ReviewDetails review={final.review} design={design} offered={rules.offered} />
        <details>
          <summary>What this {headline ? 'case' : 'level'} teaches</summary>
          <p>{final.lesson}</p>
        </details>
        <p><a className="source" href={final.source.url} target="_blank" rel="noreferrer">Read the real story</a></p>
      </section>
    </>
  )
}
