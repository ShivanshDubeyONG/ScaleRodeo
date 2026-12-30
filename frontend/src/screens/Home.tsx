import { useEffect, useState, type PointerEvent } from 'react'
import { getAccount, getFriends, getLevels, getLobby, signOut, type Account, type LevelSummary, type Lobby, type State } from '../api.ts'
import { Character } from '../board/characters.tsx'
import { APP_NAME, MODES } from '../names.ts'
import { ArenaScene, Backdrop } from './ArenaScene.tsx'
import { Book, Door, Flag, Horseshoe, Lock, Padlock, Person, Shield, Star } from './icons.tsx'

/** Tells each layer of the picture where the mouse is, from -1 to 1 each way. What is near then shifts more than what is far.
    A few steps are enough, because the styles glide from one to the next. */
function look({ currentTarget, pointerType, clientX, clientY }: PointerEvent<HTMLElement>) {
  if (pointerType !== 'mouse') return
  const step = (at: number, size: number) => String(Math.round((at / size) * 8 - 4) / 4)
  const x = step(clientX, innerWidth)
  const y = step(clientY, innerHeight)
  for (const { style } of currentTarget.querySelectorAll<HTMLElement>('.far, .middle, .near, .arena-scene')) {
    if (style.getPropertyValue('--look-x') !== x) style.setProperty('--look-x', x)
    if (style.getPropertyValue('--look-y') !== y) style.setProperty('--look-y', y)
  }
}

export function Home() {
  const [levels, setLevels] = useState<LevelSummary[]>()
  const [account, setAccount] = useState<Account>()
  const [standing, setStanding] = useState<Lobby['standing']>()
  /** Requests and challenges from friends that wait for an answer. */
  const [waiting, setWaiting] = useState(0)
  const [error, setError] = useState('')
  const failed = (e: Error) => setError(e.message)

  useEffect(() => {
    getAccount().then((found) => {
      setAccount(found)
      if (!found.name) return
      getLobby('ranked').then((lobby) => setStanding(lobby.standing), failed)
      getFriends().then(({ players, challenges }) => setWaiting(players.filter((each) => each.relation === 'RECEIVED').length + challenges.length), () => undefined)
    }, failed)
    getLevels().then(setLevels, failed)
  }, [])

  /** The levels are asked for again, so nothing of this account stays on the screen. */
  function leave() {
    setError('')
    signOut().then((guest) => {
      setAccount(guest)
      setStanding(undefined)
      setWaiting(0)
      setLevels(undefined)
      return getLevels().then(setLevels)
    }).catch(failed)
  }

  const guest = !!account && !account.name
  /** Up here where there is room, and below the other buttons on a phone. */
  const stories = <a className="slab navy small" href="#/stories"><Book /><span>Stories</span></a>
  return (
    <main className="lodge" onPointerMove={look}>
      <Backdrop />
      <h1 className="unseen">{APP_NAME}</h1>
      <header className="navy trim top-bar">
        {account && (account.name ? (
          <>
            <div className="navy trim bar-part">
              <span className="medal"><Character type="load-balancer" size={34} lit /></span>
              <strong className="player-name">{account.name}</strong>
              {standing && (
                <>
                  <span className="chip"><Shield /><span><small>Rating</small> {standing.rating}</span></span>
                  <span className="chip arena"><Flag /><span><small>Arena</small> {standing.arena}</span></span>
                </>
              )}
            </div>
            <div className="navy trim bar-part">
              {stories}
              <a className="slab enamel small" href="#/profile" aria-label="Profile"><Person /><span>Profile</span></a>
              <button type="button" className="slab navy small" aria-label="Sign out" onClick={leave}><Door /><span>Sign out</span></button>
            </div>
          </>
        ) : (
          <>
            <div className="navy trim bar-part"><strong className="player-name">Guest</strong></div>
            <div className="navy trim bar-part">{stories}<a className="slab enamel small" href="#/sign-in"><Person /><span>Sign in</span></a></div>
          </>
        ))}
      </header>
      <div className="play-menu">
        <ArenaScene />
        <Solo levels={levels} error={error} />
        <a className="slab wood trim play-button" href="#/casual">
          <span className="medal"><Horseshoe /></span>
          <span className="words"><strong className="raised">{MODES.casual}</strong><small>Play 1v1</small></span>
        </a>
        <Ranked levels={levels} guest={guest} standing={standing} />
        <nav className="extras" aria-label="More to play">
          <Extra to="daily" name="Daily Bug" type="app-server" state="DOWN" locked={guest} />
          <Extra to="simulate" name="Simulation" type="database" locked={guest} />
          <Extra to="friends" name="Friends" type="read-replica" locked={guest} waiting={waiting} />
          <Extra to="leaderboard" name="Leaderboard" type="object-storage" locked={guest} />
          <Extra to="stories" name="Stories" type="event-stream" locked={false} />
        </nav>
      </div>
    </main>
  )
}

/** The Solo level to play now. With every level cleared, that is the one with the fewest stars. */
function Solo({ levels, error }: { levels?: LevelSummary[]; error: string }) {
  const open = levels?.find((level) => level.bestStars === 0)
  const level = open ?? levels?.reduce((least, each) => (each.bestStars < least.bestStars ? each : least))
  const fresh = levels?.every((each) => each.bestScore === null)
  const action = !open ? 'Replay level' : open.locked ? 'Sign in' : fresh ? `Start Level ${open.number}` : 'Continue'
  return (
    <section className="slab lake trim play-button solo-card" aria-label="Solo">
      {level && <b className="medal raised">{level.number}</b>}
      <div className="words">
        <h2 className="raised">Solo</h2>
        {level && <p><small>{!open ? 'Every level cleared' : open.locked ? 'Sign in for the next level' : 'Next level'}</small> {level.title}</p>}
        {error && <p role="alert" className="bad">{error}</p>}
      </div>
      {level && <a className="go" href={`#/${level.id}`} aria-label={`${action}. Level ${level.number}, ${level.title}`}>{action}</a>}
      <a className="all-levels" href="#/solo"><b>All levels</b>{levels && <span><Star />{levels.reduce((sum, each) => sum + each.bestStars, 0)}/{levels.length * 3}</span>}</a>
    </section>
  )
}

/** The server opens Ranked with a star at one Solo level and says which. For a guest that is the last one they can play. */
function Ranked({ levels, guest, standing }: { levels?: LevelSummary[]; guest: boolean; standing: Lobby['standing'] | undefined }) {
  const needed = guest ? Math.max(0, ...(levels ?? []).filter((level) => !level.locked).map((level) => level.number)) : (standing?.clearFirst?.number ?? 0)
  const path = (levels ?? []).filter((level) => level.number <= needed)
  const cleared = path.at(-1)?.bestStars !== 0
  const locked = guest || !cleared
  const status = !cleared ? (guest ? `Clear Level\u00a0${needed} and sign in` : `Clear Solo Level\u00a0${needed}`) : guest ? 'Sign in to play' : 'Play for rating'
  return (
    <a className={`slab trim play-button ${locked ? 'iron' : 'metal'}`} href="#/ranked" aria-label={`${MODES.ranked}. ${locked ? 'Locked. ' : ''}${status}`}>
      <span className="medal">{locked ? <Padlock /> : <Shield />}</span>
      <span className="words">
        <strong className="raised">{MODES.ranked}</strong>
        <small>{status}</small>
        {!cleared && <span className="pips">{path.map((level) => <i key={level.id} className={level.bestStars > 0 ? 'done' : ''} />)}</span>}
      </span>
    </a>
  )
}

function Extra({ to, name, type, state, locked, waiting = 0 }: { to: string; name: string; type: string; state?: State; locked: boolean; waiting?: number }) {
  return (
    <a className="slab navy extra" href={`#/${to}`} aria-label={locked ? `${name}. Sign in first` : waiting > 0 ? `${name}. ${waiting} new` : name}>
      <span className="nook"><Character type={type} state={state} size={40} lit /></span>
      <span>{name}</span>
      {locked ? <Lock /> : waiting > 0 && <b className="news">{waiting}</b>}
    </a>
  )
}
