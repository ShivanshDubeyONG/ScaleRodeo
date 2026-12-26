import { useEffect, useState } from 'react'
import { type FinalResult, getLevel, type Level, submitDesign, testDesign, type TestResult } from '../api.ts'
import { Board } from '../board/Board.tsx'
import { Replay } from '../replay/Replay.tsx'
import { Results } from './Results.tsx'
import { Stars } from './Stars.tsx'

type Run = { number: number; result: TestResult | FinalResult }

export function LevelScreen({ id }: { id: string }) {
  const [level, setLevel] = useState<Level>()
  const [run, setRun] = useState<Run>()
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState('')

  useEffect(() => {
    getLevel(id).then(setLevel, (e: Error) => setError(e.message))
  }, [id])

  if (!level) return <main>{error ? <p className="error" role="alert">{error}</p> : <p>Loading</p>}</main>

  const design = level.startingDesign

  async function start(send: typeof testDesign | typeof submitDesign) {
    setBusy(true)
    setError('')
    try {
      const result = await send(id, design)
      setRun((before) => ({ number: (before?.number ?? 0) + 1, result }))
      if ('score' in result) setLevel(await getLevel(id))
    } catch (e) {
      setError((e as Error).message)
    } finally {
      setBusy(false)
    }
  }

  return (
    <main>
      <h1>{level.number}. {level.title}</h1>
      {level.bestScore !== null && <p className="best"><Stars count={level.bestStars} /> Your best: {level.bestScore}</p>}
      <p className="goal">{level.goal}</p>
      <details open={!run}>
        <summary>The story</summary>
        <p>{level.story}</p>
        <p>{traffic(level)} Budget: ${level.budget}. The final test adds things nobody warned you about.</p>
      </details>

      {run ? (
        <>
          <Replay key={run.number} design={design} offered={level.offered} timeline={run.result.timeline} />
          <Results level={level} result={run.result} />
        </>
      ) : (
        <Board design={design} offered={level.offered} />
      )}
      <p>You cannot change the design yet. That is the next thing being built.</p>
      {error && <p className="error" role="alert">{error}</p>}

      <div className="actions">
        <button type="button" disabled={busy} onClick={() => start(testDesign)}>Test</button>
        <button type="button" className="main" disabled={busy} onClick={() => start(submitDesign)}>Submit</button>
      </div>
    </main>
  )
}

function traffic(level: Level): string {
  const perSecond = Array.from({ length: level.seconds }, (_, second) =>
    level.flows.reduce((sum, flow) => (second >= flow.from && second < flow.to ? sum + flow.perSecond : sum), 0),
  )
  const low = Math.min(...perSecond).toLocaleString('en')
  const high = Math.max(...perSecond).toLocaleString('en')
  return low === high ? `Expect about ${low} requests a second.` : `Expect ${low} to ${high} requests a second.`
}
