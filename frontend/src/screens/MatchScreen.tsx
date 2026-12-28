import { type ReactNode, useCallback, useEffect, useRef, useState } from 'react'
import { addressOf, type Design, getMatch, type Match, type MatchResult, type Mode, pickInMatch, SignInNeeded, startMatch, submitInMatch, testInMatch, type TestResult } from '../api.ts'
import { Board } from '../board/Board.tsx'
import { Character, familyOf } from '../board/characters.tsx'
import { cost } from '../board/edit.ts'
import { Editor, Parts } from '../board/Editor.tsx'
import { componentName, inPlainNames, MODES, whole } from '../names.ts'
import { Replay } from '../replay/Replay.tsx'
import { ChallengeFriend } from './ChallengeScreen.tsx'
import { Hud, Side } from './Frame.tsx'
import { Brief, goal, Waiting } from './LevelScreen.tsx'
import { Locked } from './Locked.tsx'
import { percent, Results } from './Results.tsx'
import { SupplyCrate } from './SupplyCrate.tsx'
import { headlineOf, Versus } from './Versus.tsx'

/** How often to ask what the opponent is doing. It also puts the clock right. */
const ASK_EVERY_MS = 5000

const DOING = { READING: 'reading', PICKING: 'picking', BUILDING: 'building', TESTING: 'testing', DONE: 'done' }

/** The board of each match survives closing the tab, because the clock does not wait for anyone to build it again. */
const draftOf = (id: string) => `casual-draft-${id}`
const saveDraft = (id: string, design: Design) => localStorage.setItem(draftOf(id), JSON.stringify(design))
const savedDraft = (id: string): Design | undefined => JSON.parse(localStorage.getItem(draftOf(id)) ?? 'null') ?? undefined

/** One match, from reading the case to who won. The server decides which phase it is in and what is left. */
export function MatchScreen({ mode, id }: { mode: Mode; id: string }) {
  const [match, setMatch] = useState<Match>()
  const [endsAt, setEndsAt] = useState(0)
  const [now, setNow] = useState(Date.now())
  const [error, setError] = useState('')
  const [locked, setLocked] = useState(false)

  const update = useCallback((latest: Match) => {
    // Over is over: an answer that was still on its way must not bring the board back.
    setMatch((shown) => (shown?.result ? shown : latest))
    setEndsAt(Date.now() + latest.msLeft)
    setNow(Date.now())
  }, [])
  const refresh = useCallback(() => getMatch(mode, id).then(update), [mode, id, update])

  useEffect(() => {
    refresh().catch((e: Error) => (e instanceof SignInNeeded ? setLocked(true) : setError(e.message)))
  }, [refresh])

  const over = match?.phase === 'OVER'
  useEffect(() => {
    if (over) localStorage.removeItem(draftOf(id))
  }, [over, id])
  const timeIsUp = !!match && !over && now >= endsAt
  useEffect(() => {
    if (!match || over) return
    // A failed refresh is tried again soon, and the clock runs on meanwhile.
    const again = () => { refresh().catch(() => undefined) }
    const clock = setInterval(() => setNow(Date.now()), 250)
    const ask = setInterval(again, timeIsUp ? 1000 : ASK_EVERY_MS)
    if (timeIsUp) again()
    document.addEventListener('visibilitychange', again)
    return () => {
      clearInterval(clock)
      clearInterval(ask)
      document.removeEventListener('visibilitychange', again)
    }
  }, [!match, over, timeIsUp, refresh])

  if (locked) return <Locked to={mode} />
  if (!match) return <Waiting error={error} />
  if (match.result) return <Over mode={mode} match={match} result={match.result} />
  const left = Math.max(0, Math.ceil((endsAt - now) / 1000))
  const clock = `${Math.floor(left / 60)}:${String(left % 60).padStart(2, '0')}`
  if (match.phase === 'READ') return <Reading match={match} clock={clock} />
  return match.phase === 'PICK' && match.picking
    ? <Picking mode={mode} match={match} picking={match.picking} clock={clock} refresh={refresh} />
    : <Building mode={mode} match={match} clock={clock} onMatch={update} refresh={refresh} />
}

interface TopProps {
  match: Match
  title: ReactNode
  label: string
  design: Design
  open: boolean
  onToggle: () => void
}

function Top({ match, title, label, design, open, onToggle }: TopProps) {
  const { problem, opponent } = match
  const spent = cost(problem, design)
  return (
    <Hud
      place="Home"
      title={title}
      label={label}
      right={<><b>{opponent.name}:</b> {DOING[opponent.status]}</>}
      goal={goal(problem)}
      detail={<span className={spent > problem.budget ? 'bad' : ''}>${spent} / ${problem.budget}</span>}
      open={open}
      onToggle={onToggle}
    />
  )
}

function Reading({ match, clock }: { match: Match; clock: string }) {
  const [open, setOpen] = useState(true)
  const { problem, rating, opponent, picking } = match
  const next = `${picking ? 'Picking' : 'Building'} starts in ${clock}`
  return (
    <main className={open ? 'frame open' : 'frame'}>
      <Top match={match} title={clock} label={`${clock} left to read`} design={problem.startingDesign} open={open} onToggle={() => setOpen(!open)} />
      <div className="stage"><Board design={problem.startingDesign} offered={problem.offered} /></div>
      <Side buttons={<button type="button" className="main" disabled>{next}</button>}>
        <Brief level={problem} />
        <Parts rules={problem} title={picking ? 'Parts to pick from' : undefined} />
      </Side>
      <div className="panel"><p className="note">{rating !== null && `You (${rating}) against ${opponent.name} (${opponent.rating}). `}Read the case first. {picking ? 'You both start with an empty board.' : 'This is the board you both start with.'} {next}.</p></div>
    </main>
  )
}

interface PickingProps {
  mode: Mode
  match: Match
  picking: NonNullable<Match['picking']>
  clock: string
  refresh: () => Promise<void>
}

/** Every tap is saved at once, so there is nothing to confirm and nothing to lose. */
function Picking({ mode, match, picking, clock, refresh }: PickingProps) {
  const { id, problem } = match
  const { most, from, variant } = picking
  const [picks, setPicks] = useState(picking.picks)
  const [open, setOpen] = useState(false)
  const [error, setError] = useState('')
  /** One after the other, so an older choice cannot arrive last. */
  const saving = useRef<Promise<unknown>>(Promise.resolve())
  const free = problem.offered.filter((part) => !from.includes(part.type))

  /** What is picked for this tile: the part on it, or this player's variant of it. */
  const chosen = (type: string) => picks.find((each) => each === type || (type === variant?.insteadOf && each === variant.part.type))
  const partOf = (type: string) => (type === variant?.part.type ? variant.part : problem.offered.find((part) => part.type === type)!)
  const choice = variant && chosen(variant.insteadOf)

  function toggle(type: string) {
    const picked = chosen(type)
    save(picked ? picks.filter((each) => each !== picked) : [...picks, type])
  }

  function save(next: string[]) {
    setPicks(next)
    setError('')
    saving.current = saving.current.then(() => pickInMatch(mode, id, next)).catch((e: Error) => {
      setError(`${e.message} Tap a part to save your picks again.`)
      return refresh().catch(() => undefined) // picking may be over
    })
  }

  return (
    <main className={open ? 'frame picking open' : 'frame picking'}>
      <Top match={match} title={clock} label={`${clock} left to pick`} design={problem.startingDesign} open={open} onToggle={() => setOpen(!open)} />
      <div className="stage pool">
        <ul>
          {from.map((type) => {
            const picked = !!chosen(type)
            const shown = partOf(chosen(type) ?? type)
            return (
              <li key={type}>
                <button type="button" className={familyOf(type)} aria-pressed={picked} disabled={!picked && picks.length === most} onClick={() => toggle(type)}>
                  <i className="art"><Character type={shown.type} size={52} /></i>
                  <span>{componentName(shown.type)}</span>
                  <small>${shown.cost}</small>
                </button>
              </li>
            )
          })}
        </ul>
      </div>
      <Side buttons={<button type="button" className="main" onClick={() => setOpen(false)}>Pick parts</button>}>
        <Brief level={problem} />
        <Parts rules={problem} title="Parts to pick from" />
      </Side>
      <div className="panel">
        <p className="count" role="status"><strong>{picks.length} of {most} picked.</strong> {picks.length < most ? 'The rest is drawn for you.' : 'Tap one to take it back.'}</p>
        {variant && choice && (
          <div className="variants" role="group" aria-label={`Which ${componentName(variant.insteadOf).toLowerCase()}`}>
            {[variant.insteadOf, variant.part.type].map(partOf).map((part) => (
              <button key={part.type} type="button" aria-pressed={choice === part.type} onClick={() => save(picks.map((each) => (each === choice ? part.type : each)))}>
                <span>{componentName(part.type)}, ${part.cost}</span>
                <small>Room for {whole(part.holds)} items</small>
              </button>
            ))}
          </div>
        )}
        <p className={error ? 'note failed' : 'note'}>{error || `You also have ${free.map((part) => `the ${componentName(part.type).toLowerCase()}`).join(' and ')}. ${match.opponent.name} cannot see your picks. Building starts in ${clock}.`}</p>
      </div>
    </main>
  )
}

interface BuildingProps {
  mode: Mode
  match: Match
  clock: string
  onMatch: (match: Match) => void
  refresh: () => Promise<void>
}

function Building({ mode, match, clock, onMatch, refresh }: BuildingProps) {
  const { id, problem, testsLeft } = match
  const [design, setDesign] = useState<Design>(() => savedDraft(id) ?? problem.startingDesign)
  const [run, setRun] = useState<{ number: number; design: Design; result: TestResult }>()
  const [watching, setWatching] = useState(false)
  const [open, setOpen] = useState(false)
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState('')

  function change(next: Design) {
    setDesign(next)
    saveDraft(id, next)
  }

  async function send(what: () => Promise<void>) {
    setBusy(true)
    setError('')
    try {
      await what()
    } catch (e) {
      show(false)
      setError(inPlainNames(design, (e as Error).message))
      await refresh().catch(() => undefined) // another tab may have used the test, or ended the match
    } finally {
      setBusy(false)
    }
  }
  const test = () => send(async () => {
    const result = await testInMatch(mode, id, design)
    await refresh().catch(() => undefined) // for the number of tests left
    setRun({ number: (run?.number ?? 0) + 1, design, result })
    show(true)
  })
  const submit = () => send(async () => onMatch(await submitInMatch(mode, id, design)))

  function show(replay: boolean) {
    setWatching(replay)
    setOpen(false)
  }

  const top = (board: Design) => <Top match={match} title={clock} label={`${clock} left`} design={board} open={open} onToggle={() => setOpen(!open)} />
  const edited = run && run.design !== design
  const frame = open ? 'frame open' : 'frame'

  if (watching && run) {
    const name = edited ? 'Earlier test run' : 'Test run'
    const fix = <button type="button" onClick={() => show(false)}>Fix design</button>
    const done = !edited && <button type="button" className="main" disabled={busy} onClick={submit}>Submit</button>
    return (
      <main className={frame}>
        <Replay
          key={run.number}
          design={run.design}
          rules={problem}
          result={run.result}
          hud={() => top(run.design)}
          results={(component) => <Results title={name} rules={problem} design={run.design} result={run.result}>{component}</Results>}
          sideButtons={<><button type="button" onClick={() => setOpen(false)}>Watch</button>{fix}{done}</>}
          buttons={() => <>{fix}<button type="button" className="phone-only" onClick={() => setOpen(true)}>Results</button>{done}</>}
        />
      </main>
    )
  }

  return (
    <main className={frame}>
      {top(design)}
      <Editor
        rules={problem}
        design={design}
        start={problem.startingDesign}
        busy={busy}
        problem={error}
        onChange={change}
        onTouch={() => setError('')}
        onBuild={() => setOpen(false)}
        brief={
          <>
            {run && (
              <button type="button" className="last" onClick={() => show(true)}>
                Last test: {percent(run.result.overall.goodShare)} good{edited ? ', before your changes' : ''}. Watch again
              </button>
            )}
            <Brief level={problem} />
          </>
        }
      >
        <button type="button" disabled={busy || testsLeft === 0} onClick={test}>Test ({testsLeft} left)</button>
        <button type="button" className="main" disabled={busy} onClick={submit}>Submit</button>
      </Editor>
    </main>
  )
}

function Over({ mode, match, result }: { mode: Mode; match: Match; result: MatchResult }) {
  const { problem, opponent } = match
  const { you } = result
  const [theirs, setTheirs] = useState(!you)
  /** On a phone the result comes first. */
  const [open, setOpen] = useState(true)
  /** The replay starts again when the result uncovers it for the first time. */
  const [watched, setWatched] = useState(false)
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState('')
  const [crate, setCrate] = useState(result.crate)
  const played = theirs || !you ? result.opponent : you

  function again() {
    setBusy(true)
    startMatch(mode).then((next) => (location.hash = addressOf(next)), (e: Error) => {
      setError(e.message)
      setBusy(false)
    })
  }

  const headline = headlineOf(result, opponent.name)
  const next = <button type="button" className="main" disabled={busy} onClick={again}>Play again</button>
  const versus = (
    <Versus
      result={result}
      name={opponent.name}
      error={error}
      crate={crate && <SupplyCrate mode={mode} id={match.id} variant={crate.variant} onOpen={(variant) => setCrate({ variant })} />}
      other={you && (
        <>
          <button type="button" onClick={() => { setTheirs(!theirs); setOpen(false) }}>
            Watch {theirs ? 'your design' : `${opponent.name}'s design`}
          </button>
          {mode === 'casual' && <ChallengeFriend id={match.id} />}
        </>
      )}
    />
  )
  const top = (title: ReactNode, label?: string): ReactNode => (
    <Hud
      place={MODES[mode]}
      to={`#/${mode}`}
      title={title}
      label={label}
      right={<b>{theirs ? `${opponent.name}'s design` : 'Your design'}</b>}
      goal={goal(problem)}
      detail={`$${played.overall.cost} / $${problem.budget}`}
      open={open}
      onToggle={() => setOpen(!open)}
    />
  )
  return (
    <main className={open ? 'frame open' : 'frame'}>
      <Replay
        key={`${theirs} ${watched}`}
        design={played.design}
        rules={problem}
        result={played}
        hud={top}
        results={(component) => you && !theirs && result.review
          ? <Results title="Final test" rules={problem} design={you.design} headline={versus} result={{ ...you, review: result.review, lesson: result.lesson, source: result.source }}>{component}</Results>
          : <><section className="card results">{versus}</section>{component}</>}
        sideButtons={<><button type="button" onClick={() => { setWatched(true); setOpen(false) }}>Watch</button>{next}</>}
        buttons={() => <><button type="button" className="phone-only" onClick={() => setOpen(true)}>{headline}</button>{next}</>}
      />
    </main>
  )
}
