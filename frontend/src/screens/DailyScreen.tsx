import { type ReactNode, useEffect, useState } from 'react'
import { answerDaily, type Daily, type DailyOutcome, getDaily, SignInNeeded } from '../api.ts'
import { APP_NAME } from '../names.ts'
import { Replay } from '../replay/Replay.tsx'
import { Hud } from './Frame.tsx'
import { goal, Waiting } from './LevelScreen.tsx'
import { Locked } from './Locked.tsx'

const days = (count: number) => `${count} ${count === 1 ? 'day' : 'days'}`
const inWords = (day: string) => new Date(day).toLocaleDateString('en', { day: 'numeric', month: 'long', timeZone: 'UTC' })

/** One broken board a day. The player watches it break, picks a fix and has one try. */
export function DailyScreen() {
  const [daily, setDaily] = useState<Daily>()
  const [picked, setPicked] = useState<number>()
  /** On a phone the story or the result covers the board first. */
  const [open, setOpen] = useState(true)
  /** The replay starts again when the board is uncovered for the first time. */
  const [watched, setWatched] = useState(false)
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState('')
  const [locked, setLocked] = useState(false)

  function failed(e: Error) {
    if (e instanceof SignInNeeded) setLocked(true)
    else setError(e.message)
  }
  function show(next: Daily) {
    setDaily(next)
    setPicked(undefined)
    setOpen(true)
    setWatched(false)
  }

  useEffect(() => {
    getDaily().then(setDaily, failed)
  }, [])

  if (locked) return <Locked to="daily" />
  if (!daily) return <Waiting error={error} />
  const { day, problem, options, broken, streak, outcome } = daily

  async function send() {
    setBusy(true)
    setError('')
    try {
      show(await answerDaily(day, problem.id, picked!))
    } catch (e) {
      failed(e as Error)
      // Another tab may have answered, a new day has begun, or this is not the puzzle of the day. If none of these, the pick stays.
      const now = await getDaily().catch(() => undefined)
      if (now && (now.outcome || now.day !== day || now.problem.id !== problem.id)) show(now)
    } finally {
      setBusy(false)
    }
  }

  const problems = error && <p className="card error" role="alert">{error}</p>
  const played = outcome ? outcome.fixed : { design: problem.startingDesign, ...broken }
  const hud = (title: ReactNode, label: string) => (
    <Hud
      title={title}
      label={label}
      right={<b>{outcome ? 'Best fix' : 'Broken'}</b>}
      goal={goal(problem)}
      detail={`$${played.overall.cost}`}
      open={open}
      onToggle={() => setOpen(!open)}
    />
  )
  const watch = <button type="button" onClick={() => { setWatched(true); setOpen(false) }}>{outcome ? 'Watch the fix' : 'Watch it break'}</button>
  const done = <button type="button" className="main" onClick={() => { location.hash = '#/' }}>Done</button>
  const submit = <button type="button" className="main" disabled={busy || picked === undefined} onClick={send}>Submit fix</button>

  return (
    <main className={open ? 'frame open' : 'frame'}>
      <Replay
        key={`${day} ${problem.id} ${!!outcome} ${watched}`}
        design={played.design}
        rules={problem}
        result={played}
        hud={hud}
        results={(component) => (
          <>
            {problems}
            {outcome
              ? <Solution daily={daily} outcome={outcome} />
              : (
                <>
                  <section className="card brief">
                    <p><span className="tag">Daily Bug, {inWords(day)}</span></p>
                    <h2>{problem.title}</h2>
                    <p>{problem.story}</p>
                    <p><strong>{problem.goal}</strong></p>
                  </section>
                  <section className="card fixes" role="radiogroup" aria-labelledby="fixes">
                    <h2 id="fixes">Pick the best fix</h2>
                    {options.map((text, option) => (
                      <label key={text}>
                        <input type="radio" name="fix" checked={picked === option} onChange={() => setPicked(option)} />
                        {text}
                      </label>
                    ))}
                    <p>You have one try. {streak > 0 && `Your streak is ${days(streak)}.`}</p>
                  </section>
                </>
              )}
            {component}
          </>
        )}
        sideButtons={<>{watch}{outcome ? done : submit}</>}
        buttons={() => (
          <>
            <button type="button" className="phone-only" onClick={() => setOpen(true)}>{outcome ? 'Result' : picked === undefined ? 'Pick a fix' : 'Change fix'}</button>
            {outcome ? done : submit}
          </>
        )}
      />
    </main>
  )
}

function Solution({ daily: { day, options, streak }, outcome }: { daily: Daily; outcome: DailyOutcome }) {
  const { choice, best, solved, scores, lesson, source } = outcome
  const midnight = new Date(day)
  midnight.setUTCDate(midnight.getUTCDate() + 1)
  const next = midnight.toLocaleTimeString([], { hour: '2-digit', minute: '2-digit' })
  return (
    <section className="card solution">
      <p><span className="tag">Daily Bug, {inWords(day)}</span></p>
      <h2 className={solved ? 'ok' : 'bad'}>{solved ? 'Fixed' : 'Still broken'}</h2>
      <p><strong>Streak: {days(streak)}</strong></p>
      <CopyResult day={day} solved={solved} streak={streak} />
      <ul>
        {options.map((text, option) => (
          <li key={text} className={option === best ? 'best' : ''}>
            <span>
              {text}
              {(option === best || option === choice) && (
                <small>{option !== best ? 'Your pick' : option === choice ? 'Best fix, and your pick' : 'Best fix'}</small>
              )}
            </span>
            <b aria-label={`Score ${scores[option]}`}>{scores[option]}</b>
          </li>
        ))}
      </ul>
      <p>{lesson}</p>
      <p><a className="source" href={source.url} target="_blank" rel="noreferrer">Read the real story</a></p>
      <p>The next one comes at {next} your time.</p>
    </section>
  )
}

/** Says how it went and nothing about the puzzle, so a friend can still solve it. */
function CopyResult({ day, solved, streak }: { day: string; solved: boolean; streak: number }) {
  const [state, setState] = useState<'ready' | 'copied' | 'by hand'>('ready')
  const text = [
    `${APP_NAME} Daily Bug, ${inWords(day)}`,
    solved ? `✅ Fixed. Streak: ${days(streak)}` : '❌ Not this time',
    location.origin,
  ].join('\n')

  function copy() {
    // Browsers only allow this on https and on this computer itself.
    if (!navigator.clipboard) return setState('by hand')
    navigator.clipboard.writeText(text).then(() => setState('copied'), () => setState('by hand'))
  }

  return (
    <>
      <button type="button" className="main" aria-live="polite" onClick={copy}>{state === 'copied' ? 'Copied' : 'Copy result'}</button>
      {state === 'by hand' && (
        <label className="by-hand">
          Your browser did not allow it. Copy it from here:
          <textarea readOnly rows={4} value={text} autoFocus onFocus={(event) => event.target.select()} />
        </label>
      )}
    </>
  )
}
