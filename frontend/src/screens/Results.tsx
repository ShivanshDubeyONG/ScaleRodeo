import type { Design, FinalResult, Rules, TestResult } from '../api.ts'
import { ReviewDetails, ReviewSummary } from './Review.tsx'
import { Stars } from './Stars.tsx'

export const percent = (share: number) => `${(Math.floor(share * 1000) / 10).toFixed(1)}%`

interface Props {
  rules: Rules
  /** The board this result belongs to. */
  design: Design
  result: TestResult | FinalResult
}

export function Results({ rules, design, result }: Props) {
  const { overall } = result
  const final = 'score' in result ? result : undefined
  return (
    <section className="card results">
      {final ? (
        <>
          <h2>Final score {final.score.total} <Stars count={final.score.stars} /></h2>
          <p className={overall.goalMet ? '' : 'bad'}>
            <strong>{overall.goalMet ? 'Goal met' : 'Goal missed'}</strong>: {percent(overall.goodShare)} good in normal
            time, needs {percent(rules.target)}
          </p>
          <p>
            Goal {Math.round(final.score.goalPoints)} of 60, cost {Math.round(final.score.costPoints)} of 20, surviving
            failures {Math.round(final.score.failurePoints)} of 20
          </p>
          <ReviewSummary review={final.review} design={design} />
        </>
      ) : (
        <h2>{rules.budget ? 'Test run, not saved' : 'This run, not saved'}</h2>
      )}
      <dl>
        <div>
          <dt>{overall.failureGoodShare === null && !final ? 'Good requests' : 'Good, normal time'}</dt>
          <dd className={overall.goalMet ? '' : 'bad'}>{percent(overall.goodShare)}</dd>
          <dd className="note">goal {percent(rules.target)}</dd>
        </div>
        {overall.failureGoodShare !== null && (
          <div>
            <dt>Good, during failures</dt>
            <dd>{percent(overall.failureGoodShare)}</dd>
          </div>
        )}
        <div>
          <dt>p99 delay</dt>
          <dd className={(overall.p99DelayMs ?? 0) > rules.delayLimitMs ? 'bad' : ''}>
            {overall.p99DelayMs === null ? 'None' : `${Math.round(overall.p99DelayMs).toLocaleString('en')} ms`}
          </dd>
          <dd className="note">limit {rules.delayLimitMs} ms</dd>
        </div>
        <div>
          <dt>Uptime</dt>
          <dd>{percent(overall.uptime)}</dd>
        </div>
        <div>
          <dt>Cost</dt>
          <dd>${overall.cost}</dd>
          {rules.budget && <dd className="note">budget ${rules.budget}</dd>}
        </div>
      </dl>
      {final && (
        <>
          <ReviewDetails review={final.review} design={design} offered={rules.offered} />
          <details>
            <summary>What this level teaches</summary>
            <p>{final.lesson}</p>
          </details>
          <p><a href={final.source.url} target="_blank" rel="noreferrer">Read the real story</a></p>
        </>
      )}
    </section>
  )
}
