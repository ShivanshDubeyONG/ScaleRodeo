import { useEffect, useState } from 'react'
import { type Design, type GameEvent, getSandbox, type Kind, type Sandbox, simulate, type TestResult, type Traffic } from '../api.ts'
import { Editor } from '../board/Editor.tsx'
import { inPlainNames, KINDS, nodeName } from '../names.ts'
import { Replay } from '../replay/Replay.tsx'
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
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState('')

  useEffect(() => {
    getSandbox().then(
      (loaded) => {
        setRules(loaded)
        setTyped(Object.fromEntries(KIND_ORDER.map((kind) => [kind, String(loaded.traffic[kind].start)])) as Record<Kind, string>)
      },
      (e: Error) => setError(e.message),
    )
  }, [])

  if (!rules || !typed) return <main>{error ? <p className="error" role="alert">{error}</p> : <p>Loading</p>}</main>

  async function start(sent: Pick<Run, 'design' | 'traffic' | 'events' | 'from' | 'note'>) {
    setBusy(true)
    setError('')
    try {
      const result = await simulate(sent.design, sent.traffic, sent.events)
      setRun((before) => ({ ...sent, number: (before?.number ?? 0) + 1, result }))
      setWatching(true)
    } catch (e) {
      setError(inPlainNames(sent.design, (e as Error).message))
    } finally {
      setBusy(false)
    }
  }

  /** Runs the same thing again with one more event. Whatever was done later has not happened yet, so it goes. */
  function hit(before: Run, action: GameEvent['action'], second: number, node?: string) {
    const event = { action, second, node }
    const kept = before.events.filter((e) => e.second <= second)
    const dropped = kept.length < before.events.length ? ' Later events are gone.' : ''
    void start({ ...before, events: [...kept, event], from: second, note: `${describe(event, before.design, rules!)}${dropped} Press Play to go on.` })
  }

  if (watching && run) {
    return (
      <main className="breaking">
        <h1>Simulation</h1>
        <Replay
          key={run.number}
          title={run.events.length ? `Run with ${run.events.length} ${run.events.length === 1 ? 'event' : 'events'}` : 'Run'}
          design={run.design}
          rules={rules}
          timeline={run.result.timeline}
          from={run.from}
          act={{
            onPick: () => setError(''),
            controls: (second, picked) => (
              <div className="panel">
                <div className="panel-top">
                  <p className={error ? 'note failed' : 'note'} role="status">
                    {error || (picked ? `${nodeName(run.design, picked)} picked, at second ${second + 1}.` : run.note)}
                  </p>
                  <button type="button" onClick={() => { setError(''); setWatching(false) }}>Edit</button>
                </div>
                <div className="buttons">
                  <button type="button" disabled={busy || !picked} onClick={() => hit(run, 'KILL', second, picked)}>Kill</button>
                  <button
                    type="button"
                    disabled={busy || run.design.nodes.find((n) => n.id === picked)?.type !== 'database'}
                    onClick={() => hit(run, 'SLOW', second, picked)}
                  >
                    Slow
                  </button>
                  <button type="button" disabled={busy} onClick={() => hit(run, 'SPIKE', second)}>Spike</button>
                </div>
              </div>
            ),
          }}
        />
        {run.events.length > 0 && (
          <section className="card">
            <h2>What you did</h2>
            <ul className="events">
              {run.events.map((event) => <li key={`${event.second} ${event.action} ${event.node}`}>{describe(event, run.design, rules)}</li>)}
            </ul>
          </section>
        )}
        <Results rules={rules} design={run.design} result={run.result} />
      </main>
    )
  }

  const popular = rules.popular.READ
  return (
    <main className="building sandbox">
      <h1>Simulation</h1>
      <p>Build anything, run it, then break it. Nothing is saved.</p>
      <details className="card loads">
        <summary>Traffic: {KIND_ORDER.filter((kind) => Number(typed[kind])).map((kind) => `${typed[kind]} ${KINDS[kind].toLowerCase()}`).join(', ') || 'none'} a second</summary>
        <div>
          {KIND_ORDER.map((kind) => (
            <label key={kind}>
              {KINDS[kind]} <small>up to {rules.traffic[kind].most.toLocaleString('en')}</small>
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
      </details>
      {run && (
        <button type="button" className="last" onClick={() => { setError(''); setWatching(true) }}>
          Last run: {percent(run.result.overall.goodShare)} good. Watch again
        </button>
      )}
      <Editor
        rules={rules}
        design={design}
        start={EMPTY}
        busy={busy}
        problem={error}
        onChange={setDesign}
        onTouch={() => setError('')}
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
            note: 'Tap a part to kill it, or the database to slow it down. Spike any time.',
          })}
        >
          Run
        </button>
      </Editor>
    </main>
  )
}
