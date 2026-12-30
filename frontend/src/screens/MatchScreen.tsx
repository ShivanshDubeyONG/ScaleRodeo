import { type ReactNode, useCallback, useEffect, useRef, useState } from 'react'
import { connect, type Design, getMatch, type Match, type MatchResult, type Mode, type Played, pickInMatch, reviewMatch, SignInNeeded, submitInMatch, testInMatch, type TestResult } from '../api.ts'
import { Board } from '../board/Board.tsx'
import { Character, familyOf } from '../board/characters.tsx'
import { cost } from '../board/edit.ts'
import { Editor, Parts } from '../board/Editor.tsx'
import { componentName, inPlainNames, MODES, whole } from '../names.ts'
import { Replay } from '../replay/Replay.tsx'
import { AttackReport, Attacks } from './Attacks.tsx'
import { Backdrop } from './ArenaScene.tsx'
import { ChallengeFriend } from './ChallengeScreen.tsx'
import { Hud, Side } from './Frame.tsx'
import { Brief, goal, Waiting } from './LevelScreen.tsx'
import { Locked } from './Locked.tsx'
import { QuickFire, QuickScore } from './QuickFire.tsx'
import { percent, Results } from './Results.tsx'
import { useReview } from './Review.tsx'
import { Searching } from './Searching.tsx'
import { SupplyCrate } from './SupplyCrate.tsx'
import { headlineOf, Versus } from './Versus.tsx'

/** How often to ask how the match is going, in case a signal got lost. It also puts the clock right. */
const ASK_EVERY_MS = 5000

/** Between two tries to connect again. */
const CONNECT_EVERY_MS = 1000

const DOING = { READING: 'reading', PICKING: 'picking', BUILDING: 'building', TESTING: 'testing', DONE: 'done', ATTACKING: 'choosing', ANSWERING: 'answering', AWAY: 'away' }

const clockOf = (ms: number) => {
  const left = Math.max(0, Math.ceil(ms / 1000))
  return `${Math.floor(left / 60)}:${String(left % 60).padStart(2, '0')}`
}

/** The board of each match survives closing the tab, because the clock does not wait for anyone to build it again. */
const draftOf = (id: string) => `casual-draft-${id}`
const saveDraft = (id: string, design: Design) => localStorage.setItem(draftOf(id), JSON.stringify(design))
const savedDraft = (id: string): Design | undefined => JSON.parse(localStorage.getItem(draftOf(id)) ?? 'null') ?? undefined

/** One match, from reading the case to who won. The server decides which phase it is in and what is left. */
export function MatchScreen({ mode, id }: { mode: Mode; id: string }) {
  const [match, setMatch] = useState<Match>()
  const [endsAt, setEndsAt] = useState(0)
  /** When an opponent who is away loses. */
  const [backBy, setBackBy] = useState(0)
  const [now, setNow] = useState(Date.now())
  const [error, setError] = useState('')
  const [locked, setLocked] = useState(false)

  const update = useCallback((latest: Match) => {
    // Over is over: an answer that was still on its way must not bring the board back.
    setMatch((shown) => (shown?.result ? shown : latest))
    setEndsAt(Date.now() + latest.msLeft)
    setBackBy(Date.now() + (latest.opponent.msToReturn ?? 0))
    setNow(Date.now())
  }, [])
  const refresh = useCallback(() => getMatch(mode, id).then(update), [mode, id, update])
  const over = match?.phase === 'OVER'
  const online = useConnection(`${mode}/${id}`, !!match && !over, match, refresh)

  useEffect(() => {
    refresh().catch((e: Error) => (e instanceof SignInNeeded ? setLocked(true) : setError(e.message)))
  }, [refresh])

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
  const clock = clockOf(endsAt - now)
  const { name, status } = match.opponent
  const news = online
    ? <><b>{name}:</b> {DOING[status]}{status === 'AWAY' && ` ${clockOf(backBy - now)}`}</>
    : <b className="lost" role="alert">Reconnecting</b>
  if (match.phase === 'READ') return <Reading match={match} clock={clock} news={news} />
  if (match.phase === 'QUICK' && match.quick) return <QuickFire mode={mode} match={match} quick={match.quick} clock={clock} news={news} onMatch={update} />
  if (match.phase === 'ATTACK') return <Attacks mode={mode} match={match} clock={clock} news={news} onMatch={update} refresh={refresh} />
  if (match.phase === 'WAIT' && match.design) return <Submitted match={match} design={match.design} clock={clock} news={news} />
  return match.phase === 'PICK' && match.picking
    ? <Picking mode={mode} match={match} picking={match.picking} clock={clock} news={news} refresh={refresh} />
    : <Building mode={mode} match={match} clock={clock} news={news} onMatch={update} refresh={refresh} />
}

/**
 * Being there. The server counts a player as away without this connection, so it is opened again whenever it breaks.
 *
 * @param latest the last answer about the match. The server may have lost us without the browser noticing
 * @returns whether there is a connection, as far as either side knows
 */
function useConnection(path: string, wanted: boolean, latest: Match | undefined, refresh: () => Promise<void>): boolean {
  const [online, setOnline] = useState(true)
  const line = useRef<{ socket: WebSocket; openAt: number }>(undefined)

  useEffect(() => {
    if (!wanted) return
    let again: ReturnType<typeof setTimeout>
    let done = false
    const look = () => { refresh().catch(() => undefined) }
    function open() {
      clearTimeout(again)
      const mine = { socket: connect(path), openAt: Infinity }
      line.current = mine
      mine.socket.onopen = () => {
        mine.openAt = Date.now()
        setOnline(true)
      }
      mine.socket.onmessage = look
      mine.socket.onclose = () => {
        if (done || line.current !== mine) return
        setOnline(false)
        look() // it may have closed because the match is over
        again = setTimeout(open, CONNECT_EVERY_MS)
      }
    }
    /** The browser knows about its network before the connection notices. */
    const offline = () => {
      setOnline(false)
      line.current?.socket.close()
    }
    open()
    addEventListener('offline', offline)
    return () => {
      done = true
      clearTimeout(again)
      removeEventListener('offline', offline)
      line.current?.socket.close()
    }
  }, [path, wanted, refresh])

  useEffect(() => {
    const mine = line.current
    // Not at once, because the answer may be from just before we connected.
    if (latest && !latest.connected && mine && Date.now() - mine.openAt > 2 * CONNECT_EVERY_MS) mine.socket.close()
  }, [latest])

  return online
}

interface TopProps {
  match: Match
  /** What the opponent is doing. */
  news: ReactNode
  title: ReactNode
  label: string
  design: Design
  open: boolean
  onToggle: () => void
}

function Top({ match, news, title, label, design, open, onToggle }: TopProps) {
  const { problem } = match
  const spent = cost(problem, design)
  return (
    <Hud
      title={title}
      label={label}
      right={news}
      goal={goal(problem)}
      detail={<span className={spent > problem.budget ? 'bad' : ''}>${spent} / ${problem.budget}</span>}
      open={open}
      onToggle={onToggle}
    />
  )
}

function Reading({ match, clock, news }: { match: Match; clock: string; news: ReactNode }) {
  const [open, setOpen] = useState(true)
  const { problem, rating, opponent, picking } = match
  const next = `${picking ? 'Picking' : 'Building'} starts in ${clock}`
  return (
    <main className={open ? 'frame open' : 'frame'}>
      <Top match={match} news={news} title={clock} label={`${clock} left to read`} design={problem.startingDesign} open={open} onToggle={() => setOpen(!open)} />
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
  news: ReactNode
  refresh: () => Promise<void>
}

/** Every tap is saved at once, so there is nothing to confirm and nothing to lose. */
function Picking({ mode, match, picking, clock, news, refresh }: PickingProps) {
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
      <Backdrop />
      <Top match={match} news={news} title={clock} label={`${clock} left to pick`} design={problem.startingDesign} open={open} onToggle={() => setOpen(!open)} />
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
  news: ReactNode
  onMatch: (match: Match) => void
  refresh: () => Promise<void>
}

function Building({ mode, match, clock, news, onMatch, refresh }: BuildingProps) {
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

  const top = (board: Design) => <Top match={match} news={news} title={clock} label={`${clock} left`} design={board} open={open} onToggle={() => setOpen(!open)} />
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

/** The design is final, and the opponent is still at it. */
function Submitted({ match, design, clock, news }: { match: Match; design: Design; clock: string; news: ReactNode }) {
  const [open, setOpen] = useState(false)
  return (
    <main className={open ? 'frame open' : 'frame'}>
      <Top match={match} news={news} title={clock} label={`${clock} left for ${match.opponent.name}`} design={design} open={open} onToggle={() => setOpen(!open)} />
      <div className="stage"><Board design={design} offered={match.problem.offered} /></div>
      <Side buttons={<button type="button" className="main" onClick={() => setOpen(false)}>Your design</button>}>
        <Brief level={match.problem} />
      </Side>
      <div className="panel"><p className="note">Your design is in. The final test starts when {match.opponent.name} submits, or in {clock}. Stay here until then.</p></div>
    </main>
  )
}

function Over({ mode, match, result }: { mode: Mode; match: Match; result: MatchResult }) {
  const { problem, opponent } = match
  const { you } = result
  const [theirs, setTheirs] = useState(!you && !!result.opponent)
  /** On a phone the result comes first. */
  const [open, setOpen] = useState(true)
  /** The replay starts again when the result uncovers it for the first time. */
  const [watched, setWatched] = useState(false)
  /** The test with the attacks, instead of the final one. */
  const [attacks, setAttacks] = useState(false)
  const [searching, setSearching] = useState(false)
  const [error, setError] = useState('')
  const [crate, setCrate] = useState(result.crate)
  const played = theirs ? result.opponent : you
  const underAttack = attacks ? played?.attacked : null
  const reviewing = useReview(you ? () => reviewMatch(mode, match.id) : null, match.id)

  if (searching) return <Searching mode={mode} onStop={(problem) => { setError(problem); setSearching(false) }} />

  const headline = headlineOf(result, opponent.name)
  /** Shows one design in one of its tests. */
  function watch(other: boolean, attacked: boolean) {
    setTheirs(other)
    setAttacks(attacked)
    setWatched(true)
    setOpen(false)
  }
  const report = (side: Played | null, title: string, other: boolean) => side?.attacked && (
    <AttackReport side={side} title={title} watching={theirs === other && attacks} onWatch={() => watch(other, !(theirs === other && attacks))} />
  )
  const next = <button type="button" className="main" onClick={() => setSearching(true)}>Play again</button>
  const versus = (
    <Versus
      result={result}
      name={opponent.name}
      error={error}
      quick={<>
        {report(you, 'Attacks on your design', false)}
        {report(result.opponent, 'Your attacks', true)}
        {match.quick && <QuickScore quick={match.quick} name={opponent.name} />}
      </>}
      crate={crate && <SupplyCrate mode={mode} id={match.id} variant={crate.variant} onOpen={(variant) => setCrate({ variant })} />}
      other={you && (
        <>
          {result.opponent && (
            <button type="button" onClick={() => watch(!theirs, false)}>
              Watch {theirs ? 'your design' : `${opponent.name}'s design`}
            </button>
          )}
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
      right={played && <b>{underAttack ? 'Under attack: ' : ''}{theirs ? `${opponent.name}'s design` : underAttack ? 'your design' : 'Your design'}</b>}
      goal={goal(problem)}
      detail={played ? `$${played.overall.cost} / $${problem.budget}` : `$${problem.budget}`}
      open={open}
      onToggle={() => setOpen(!open)}
    />
  )
  if (!played) {
    return (
      <main className={open ? 'frame open' : 'frame'}>
        {top(headline)}
        <div className="stage"><Board design={problem.startingDesign} offered={problem.offered} /></div>
        <Side buttons={next}><section className="card results">{versus}</section></Side>
        <div className="panel"><div className="buttons">{next}</div></div>
      </main>
    )
  }
  return (
    <main className={open ? 'frame open' : 'frame'}>
      <Replay
        key={`${theirs} ${attacks} ${watched}`}
        design={played.design}
        rules={problem}
        result={underAttack ?? played}
        hud={top}
        results={(component) => you && !theirs
          ? <Results title="Final test" rules={problem} design={you.design} headline={versus} attacked={you.attacked} result={{ ...you, lesson: result.lesson, source: result.source }} reviewing={reviewing}>{component}</Results>
          : <><section className="card results">{versus}</section>{component}</>}
        sideButtons={<><button type="button" onClick={() => { setWatched(true); setOpen(false) }}>Watch</button>{next}</>}
        buttons={() => <><button type="button" className="phone-only" onClick={() => setOpen(true)}>{headline}</button>{next}</>}
      />
    </main>
  )
}
