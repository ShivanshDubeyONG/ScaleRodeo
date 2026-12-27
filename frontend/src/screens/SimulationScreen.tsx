import { type ReactNode, useEffect, useState } from 'react'
import { type Design, type GameEvent, getSandbox, type Kind, type Sandbox, SignInNeeded, simulate, type TestResult, type Traffic } from '../api.ts'
import { Editor } from '../board/Editor.tsx'
import { inPlainNames, KINDS, nodeName, whole } from '../names.ts'
import { Replay } from '../replay/Replay.tsx'
import { Hud } from './Frame.tsx'
import { Waiting } from './LevelScreen.tsx'
import { Locked } from './Locked.tsx'
import { percent, Results } from './Results.tsx'
import { workload } from './workload.ts'

const EMPTY: Design = { nodes: [], links: [] }
const KIND_ORDER = Object.keys(KINDS) as Kind[]

/** A result, kept together with exactly what was run. */
interface Run {
  number: number
  design: Design
  traffic: Traffic
  events: GameEvent[]
  /** The second to show first, after the player did something there. */
  from?: number
  note: string
  result: TestResult
}

function describe(event: GameEvent, design: Design, rules: Sandbox): string {
  const what = {
    KILL: `${nodeName(design, event.node!)} killed`,
    SLOW: `${nodeName(design, event.node!)} ${rules.slowBy} times slower for ${rules.lastsSeconds} seconds`,
    SPIKE: `${rules.spikeTimes} times the traffic for ${rules.lastsSeconds} seconds`,
  }[event.action]
  return `Second ${event.second + 1}: ${what}.`
}

export function SimulationScreen() {
  const [rules, setRules] = useState<Sandbox>()
  const [design, setDesign] = useState(EMPTY)
  /** As typed, so a field can be empty for a moment. */
  const [typed, setTyped] = useState<Record<Kind, string>>()
  const [run, setRun] = useState<Run>()
  const [watching, setWatching] = useState(false)
  /** On a phone, whether the side covers the board. */
  const [open, setOpen] = useState(false)
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState('')
  const [locked, setLocked] = useState(false)

  useEffect(() => {
    getSandbox().then(
      (loaded) => {
        setRules(loaded)
        setTyped(Object.fromEntries(KIND_ORDER.map((kind) => [kind, String(loaded.traffic[kind].start)])) as Record<Kind, string>)
      },
      (e: Error) => (e instanceof SignInNeeded ? setLocked(true) : setError(e.message)),
    )
  }, [])

  if (locked) return <Locked to="simulate" />
  if (!rules || !typed) return <Waiting error={error} />

  async function start(sent: Pick<Run, 'design' | 'traffic' | 'events' | 'from' | 'note'>) {
    setBusy(true)
    setError('')
    try {
      const result = await simulate(sent.design, sent.traffic, sent.events)
      setRun((before) => ({ ...sent, number: (before?.number ?? 0) + 1, result }))
      show(true)
    } catch (e) {
      if (e instanceof SignInNeeded) return setLocked(true) // signed out in the meantime
      setError(inPlainNames(sent.design, (e as Error).message))
    } finally {
      setBusy(false)
    }
  }

  function show(replay: boolean) {
    setWatching(replay)
    setOpen(false)
    setError('')
  }

  /** Runs the same thing again with one more event. Whatever was done later has not happened yet, so it goes. */
  function hit(before: Run, action: GameEvent['action'], second: number, node?: string) {
    const event = { action, second, node }
    const kept = before.events.filter((e) => e.second <= second)
    const dropped = kept.length < before.events.length ? ' Later events are gone.' : ''
    void start({ ...before, events: [...kept, event], from: second, note: `${describe(event, before.design, rules!)}${dropped} Press Play to go on.` })
  }

  const words = KIND_ORDER.filter((kind) => Number(typed[kind])).map((kind) => `${whole(Number(typed[kind]))} ${KINDS[kind].toLowerCase()}`).join(', ')
  const hud = (right: string, detail: string) => (title: ReactNode, label?: string) => (
    <Hud title={title} label={label} right={right} goal={words ? `${words}/s` : 'No traffic'} detail={detail} open={open} onToggle={() => setOpen(!open)} />
  )

  if (watching && run) {
    const title = run.events.length ? `Run, ${run.events.length} ${run.events.length === 1 ? 'event' : 'events'}` : 'Run'
    const edit = <button type="button" className="main" onClick={() => show(false)}>Edit</button>
    return (
      <main className={open ? 'frame open' : 'frame'}>
        <Replay
          key={run.number}
          design={run.design}
          rules={rules}
          result={run.result}
          from={run.from}
          news={error ? { text: error, failed: true } : run.from === undefined ? undefined : { text: run.note, failed: false }}
          onPick={() => setError('')}
          hud={hud(title, `${percent(run.result.overall.goodShare)} good`)}
          results={(component) => (
            <Results title={title} rules={rules} design={run.design} result={run.result}>
              {component}
              {run.events.length > 0 && (
                <section className="card">
                  <h2>What you did</h2>
                  <ul className="events">
                    {run.events.map((event, i) => <li key={i}>{describe(event, run.design, rules)}</li>)}
                  </ul>
                </section>
              )}
            </Results>
          )}
          sideButtons={<><button type="button" onClick={() => setOpen(false)}>Watch</button>{edit}</>}
          buttons={(second, picked) => (
            <>
              <button type="button" disabled={busy || !picked} onClick={() => hit(run, 'KILL', second, picked)}>Kill</button>
              <button
                type="button"
                disabled={busy || run.design.nodes.find((n) => n.id === picked)?.type !== 'database'}
                onClick={() => hit(run, 'SLOW', second, picked)}
              >
                Slow
              </button>
              <button type="button" disabled={busy} onClick={() => hit(run, 'SPIKE', second)}>Spike</button>
              <button type="button" className="phone-only" onClick={() => setOpen(true)}>Results</button>
              {edit}
            </>
          )}
        />
      </main>
    )
  }

  const popular = rules.popular.READ
  return (
    <main className={open ? 'frame open' : 'frame'}>
      {hud('No budget', 'Change')(<span className="long">Simulation</span>)}
      <Editor
        rules={rules}
        design={design}
        start={EMPTY}
        busy={busy}
        problem={error}
        onChange={setDesign}
        onTouch={() => setError('')}
        onBuild={() => setOpen(false)}
        brief={
          <>
            {run && (
              <button type="button" className="last" onClick={() => show(true)}>
                Last run: {percent(run.result.overall.goodShare)} good. Watch again
              </button>
            )}
            <section className="card loads">
              <h2>Traffic each second</h2>
              <div>
                {KIND_ORDER.map((kind) => (
                  <label key={kind}>
                    {KINDS[kind]} <small>up to {whole(rules.traffic[kind].most)}</small>
                    <input
                      type="number"
                      inputMode="numeric"
                      min={0}
                      max={rules.traffic[kind].most}
                      value={typed[kind]}
                      onChange={(e) => { setTyped({ ...typed, [kind]: e.target.value }); setError('') }}
                    />
                  </label>
                ))}
              </div>
              <p>{workload(rules)} {popular && `${Math.round(popular.share * 100)}% of reads ask for something popular, which a cache can keep.`} A run lasts {rules.seconds} seconds.</p>
              <p>Run it, then tap a part to kill it, or the database to slow it down. Nothing is saved.</p>
            </section>
          </>
        }
      >
        <button
          type="button"
          className="main"
          disabled={busy}
          onClick={() => start({
            design,
            traffic: Object.fromEntries(KIND_ORDER.map((kind) => [kind, Number(typed[kind])])) as Traffic,
            events: [],
            from: undefined,
            note: '',
          })}
        >
          Run
        </button>
      </Editor>
    </main>
  )
}
