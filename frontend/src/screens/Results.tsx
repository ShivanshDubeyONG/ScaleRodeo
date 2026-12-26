import type { FinalResult, Level, TestResult } from '../api.ts'
import { Stars } from './Stars.tsx'

export const percent = (share: number) => `${(Math.floor(share * 1000) / 10).toFixed(1)}%`

export function Results({ level, result }: { level: Level; result: TestResult | FinalResult }) {
  const { overall } = result
  const final = 'score' in result ? result : undefined
  return (
    <section className="card results">
      {final ? (
        <>
          <h2>Final score {final.score.total} <Stars count={final.score.stars} /></h2>
          <p className={overall.goalMet ? '' : 'bad'}>
            <strong>{overall.goalMet ? 'Goal met' : 'Goal missed'}</strong>: {percent(overall.goodShare)} good in normal
            time, needs {percent(level.target)}
          </p>
          <p>
            Goal {Math.round(final.score.goalPoints)} of 60, cost {Math.round(final.score.costPoints)} of 20, surviving
            failures {Math.round(final.score.failurePoints)} of 20
          </p>
        </>
      ) : (
        <h2>Test run, not saved</h2>
      )}
      <dl>
        <div>
          <dt>{final ? 'Good, normal time' : 'Good requests'}</dt>
          <dd className={overall.goalMet ? '' : 'bad'}>{percent(overall.goodShare)}</dd>
          <dd className="note">goal {percent(level.target)}</dd>
        </div>
        {overall.failureGoodShare !== null && (
          <div>
            <dt>Good, during failures</dt>
            <dd>{percent(overall.failureGoodShare)}</dd>
          </div>
        )}
        <div>
          <dt>p99 delay</dt>
          <dd className={(overall.p99DelayMs ?? 0) > level.delayLimitMs ? 'bad' : ''}>
            {overall.p99DelayMs === null ? 'None' : `${Math.round(overall.p99DelayMs).toLocaleString('en')} ms`}
          </dd>
          <dd className="note">limit {level.delayLimitMs} ms</dd>
        </div>
        <div>
          <dt>Uptime</dt>
          <dd>{percent(overall.uptime)}</dd>
        </div>
        <div>
          <dt>Cost</dt>
          <dd>${overall.cost}</dd>
          <dd className="note">budget ${level.budget}</dd>
        </div>
      </dl>
      {final && (
        <details>
          <summary>What this level teaches</summary>
          <p>{final.lesson}</p>
          <p><a href={final.source.url} target="_blank" rel="noreferrer">Read the real story</a></p>
        </details>
      )}
    </section>
  )
}
