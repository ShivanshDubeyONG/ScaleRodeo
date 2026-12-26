import { useEffect, useState } from 'react'
import { type Design, type FinalResult, getLevel, type Level, submitDesign, testDesign, type TestResult } from '../api.ts'
import { Editor } from '../board/Editor.tsx'
import { inPlainNames } from '../names.ts'
import { Replay } from '../replay/Replay.tsx'
import { percent, Results } from './Results.tsx'
import { Stars } from './Stars.tsx'

/** A result, kept together with the exact board it belongs to. */
type Run = { number: number; design: Design; result: TestResult | FinalResult }

export function LevelScreen({ id }: { id: string }) {
  const [level, setLevel] = useState<Level>()
  const [design, setDesign] = useState<Design>()
  const [run, setRun] = useState<Run>()
  const [watching, setWatching] = useState(false)
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState('')

  useEffect(() => {
    getLevel(id).then(
      (loaded) => {
        setLevel(loaded)
        setDesign(loaded.startingDesign)
      },
      (e: Error) => setError(e.message),
    )
  }, [id])

  if (!level || !design) return <main>{error ? <p className="error" role="alert">{error}</p> : <p>Loading</p>}</main>

  async function start(send: typeof testDesign | typeof submitDesign) {
    const sent = design!
    setBusy(true)
    setError('')
    try {
      const result = await send(id, sent)
      setRun((before) => ({ number: (before?.number ?? 0) + 1, design: sent, result }))
      setWatching(true)
      if ('score' in result) setLevel(await getLevel(id))
    } catch (e) {
      setWatching(false)
      setError(inPlainNames(sent, (e as Error).message))
    } finally {
      setBusy(false)
    }
  }

  const final = run && 'score' in run.result
  const edited = run && run.design !== design
  return (
    <main className={watching ? '' : 'building'}>
      <h1>{level.number}. {level.title}</h1>
      {level.bestScore !== null && <p className="best"><Stars count={level.bestStars} /> Your best: {level.bestScore}</p>}
      <p className="goal">{level.goal}</p>
      <details open={!run && design === level.startingDesign}>
        <summary>The story</summary>
        <p>{level.story}</p>
        <p>{traffic(level)} Budget: ${level.budget}. The final test adds things nobody warned you about.</p>
      </details>

      {watching && run ? (
        <>
          <Replay
            key={run.number}
            title={`${final ? 'Final test' : 'Test run'}${edited ? ', before your latest changes' : ''}`}
            design={run.design}
            level={level}
            timeline={run.result.timeline}
          />
          <Results level={level} design={run.design} result={run.result} />
          <div className="panel buttons">
            <button type="button" className={final || edited ? 'main' : ''} onClick={() => setWatching(false)}>Fix design</button>
            {!final && !edited && (
              <button type="button" className="main" disabled={busy} onClick={() => start(submitDesign)}>Submit</button>
            )}
          </div>
        </>
      ) : (
        <>
          {run && (
            <button type="button" className="last" onClick={() => setWatching(true)}>
              {'score' in run.result ? `Final score ${run.result.score.total}` : `Last test: ${percent(run.result.overall.goodShare)} good`}
              {edited ? ', before your changes' : ''}. Watch again
            </button>
          )}
          <Editor
            level={level}
            design={design}
            busy={busy}
            problem={error}
            onChange={setDesign}
            onTouch={() => setError('')}
            onTest={() => start(testDesign)}
            onSubmit={() => start(submitDesign)}
          />
        </>
      )}
    </main>
  )
}

function traffic(level: Level): string {
  const perSecond = Array.from({ length: level.seconds }, (_, second) =>
    level.flows.reduce((sum, flow) => (second >= flow.from && second < flow.to ? sum + flow.perSecond : sum), 0),
  )
  const low = Math.min(...perSecond).toLocaleString('en')
  const high = Math.max(...perSecond).toLocaleString('en')
  const amount = low === high ? `Expect about ${low} requests a second.` : `Expect ${low} to ${high} requests a second.`
  const queries = level.queriesPerRead > 1 ? ` Every read takes ${level.queriesPerRead} database queries.` : ''
  const distance = level.distanceMs > 0 ? ` Files from your servers take ${level.distanceMs} ms longer to arrive than files from a CDN.` : ''
  return amount + queries + distance
}
