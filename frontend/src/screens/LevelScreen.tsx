import { type ReactNode, useEffect, useState } from 'react'
import { type Design, getLevel, type Level, reviewAttempt, SignInNeeded, submitDesign, type Submitted, testDesign, type TestResult } from '../api.ts'
import { cost } from '../board/edit.ts'
import { Editor } from '../board/Editor.tsx'
import { inPlainNames, whole } from '../names.ts'
import { Replay } from '../replay/Replay.tsx'
import { Hud } from './Frame.tsx'
import { Locked } from './Locked.tsx'
import { Host, Place } from './Place.tsx'
import { percent, Results } from './Results.tsx'
import { useReview } from './Review.tsx'
import { Stars } from './Stars.tsx'
import { workload } from './workload.ts'

/** A result, kept together with the exact board it belongs to. */
type Run = { number: number; design: Design; result: TestResult | Submitted }

export function LevelScreen({ id }: { id: string }) {
  const [level, setLevel] = useState<Level>()
  const [design, setDesign] = useState<Design>()
  const [run, setRun] = useState<Run>()
  const [watching, setWatching] = useState(false)
  /** On a phone, whether the side covers the board. */
  const [open, setOpen] = useState(false)
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState('')
  const [locked, setLocked] = useState(false)
  const final = run && 'score' in run.result ? run.result : undefined
  const reviewing = useReview(final ? () => reviewAttempt(id, final.attempt) : null, `${id} ${final?.attempt}`)

  useEffect(() => {
    getLevel(id).then(
      (loaded) => {
        setLevel(loaded)
        setDesign(loaded.startingDesign)
        setOpen(loaded.bestScore === null) // the story comes first
      },
      (e: Error) => (e instanceof SignInNeeded ? setLocked(true) : setError(e.message)),
    )
  }, [id])

  if (locked) return <Locked to={id} />
  if (!level || !design) return <Waiting error={error} />

  async function start(send: typeof testDesign | typeof submitDesign) {
    const sent = design!
    setBusy(true)
    setError('')
    try {
      const result = await send(id, sent)
      setRun((before) => ({ number: (before?.number ?? 0) + 1, design: sent, result }))
      show(true)
      if ('score' in result) setLevel(await getLevel(id))
    } catch (e) {
      if (e instanceof SignInNeeded) return setLocked(true) // signed out in the meantime
      show(false)
      setError(inPlainNames(sent, (e as Error).message))
    } finally {
      setBusy(false)
    }
  }

  function show(replay: boolean) {
    setWatching(replay)
    setOpen(false)
  }

  const edited = run && run.design !== design
  const hud = (board: Design, right: ReactNode) => (title: ReactNode, label?: string) => {
    const spent = cost(level, board)
    return (
      <Hud
        place="Levels"
        to="#/solo"
        title={title}
        label={label}
        right={right}
        goal={goal(level)}
        detail={<span className={spent > level.budget ? 'bad' : ''}>${spent} / ${level.budget}</span>}
        open={open}
        onToggle={() => setOpen(!open)}
      />
    )
  }

  if (watching && run) {
    const title = `${edited ? 'Earlier ' : ''}${final ? 'final test' : 'test run'}`
    const name = title[0].toUpperCase() + title.slice(1)
    const fix = <button type="button" className={final || edited ? 'main-wide' : ''} onClick={() => show(false)}>Fix design</button>
    const submit = !final && !edited && (
      <button type="button" className="main" disabled={busy} onClick={() => start(submitDesign)}>Submit</button>
    )
    return (
      <main className={open ? 'frame open' : 'frame'}>
        <Replay
          key={run.number}
          design={run.design}
          rules={level}
          result={run.result}
          hud={hud(run.design, name)}
          results={(component) => <Results title={name} rules={level} design={run.design} result={run.result} reviewing={reviewing}>{component}</Results>}
          sideButtons={<><button type="button" onClick={() => setOpen(false)}>Watch</button>{fix}{submit}</>}
          buttons={() => (
            <>
              {fix}
              <button type="button" className={final ? 'main phone-only' : 'phone-only'} onClick={() => setOpen(true)}>
                {final ? <>Score {final.score.total} <Stars count={final.score.stars} size={18} /></> : 'Results'}
              </button>
              {submit}
            </>
          )}
        />
      </main>
    )
  }

  return (
    <main className={open ? 'frame open' : 'frame'}>
      {hud(design, level.bestScore !== null && <span className="best"><Stars count={level.bestStars} size={16} /> {level.bestScore}</span>)(`Level ${level.number}`)}
      <Editor
        rules={level}
        design={design}
        start={level.startingDesign}
        busy={busy}
        problem={error}
        onChange={setDesign}
        onTouch={() => setError('')}
        onBuild={() => setOpen(false)}
        brief={
          <>
            {run && (
              <button type="button" className="last" onClick={() => show(true)}>
                {final ? `Final score ${final.score.total}` : `Last test: ${percent(run.result.overall.goodShare)} good`}
                {edited ? ', before your changes' : ''}. Watch again
              </button>
            )}
            <Brief level={level} />
          </>
        }
      >
        <button type="button" disabled={busy} onClick={() => start(testDesign)}>Test</button>
        <button type="button" className="main" disabled={busy} onClick={() => start(submitDesign)}>Submit</button>
      </Editor>
    </main>
  )
}

/** The whole problem, as far as a player may know it. */
export function Brief({ level }: { level: Level }) {
  return (
    <section className="card brief">
      <h2>{level.title}</h2>
      <p>{level.story}</p>
      <p><strong>{level.goal}</strong></p>
      <p>{traffic(level)} Budget: ${level.budget}. The final test adds things nobody warned you about.</p>
    </section>
  )
}

export function Waiting({ error }: { error: string }) {
  return (
    <Place title={error ? 'Oh no' : 'Loading'} layout="alone">
      <Host type="app-server" state={error ? 'DOWN' : 'BUSY'} />
      {error && <p className="card error" role="alert">{error}</p>}
    </Place>
  )
}

/** What counts as good, short enough to stay on screen while building. */
export function goal(level: Level): ReactNode {
  const answers = `${Math.round(level.target * 100)}% good in ${level.delayLimitMs} ms`
  if (!level.maxWaitSeconds) return answers
  const who = level.flows.some((flow) => flow.kind === 'TASK') ? 'Tasks' : 'Orders'
  return <>{answers}<small>{who} within {level.maxWaitSeconds} s{level.fairWithinSeconds > 0 && ', in turn'}</small></>
}

function traffic(level: Level): string {
  const perSecond = Array.from({ length: level.seconds }, (_, second) =>
    level.flows.reduce((sum, flow) => (second >= flow.from && second < flow.to ? sum + flow.perSecond : sum), 0),
  )
  const low = whole(Math.min(...perSecond))
  const high = whole(Math.max(...perSecond))
  const amount = low === high ? `Expect about ${low} requests a second.` : `Expect ${low} to ${high} requests a second.`
  return `${amount} ${workload(level)}`.trim()
}
