import { useEffect, useState, type ReactNode } from 'react'
import { getAccount, getFriends, getLevels, getLobby, signOut, type Account, type LevelSummary, type Lobby, type State } from '../api.ts'
import { Character } from '../board/characters.tsx'
import { APP_NAME, MODES } from '../names.ts'
import { ArenaScene, Backdrop } from './ArenaScene.tsx'
import { Lock } from './Locked.tsx'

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
  return (
    <main className="lodge">
      <Backdrop />
      <h1 className="unseen">{APP_NAME}</h1>
      <header className="top-bar">
        {account && (account.name ? (
          <>
            <strong className="player-name">{account.name}</strong>
            {standing && (
              <>
                <span className="chip"><Shield /><span><small>Rating</small> {standing.rating}</span></span>
                <span className="chip"><Flag /><span><small>Arena</small> {standing.arena}</span></span>
              </>
            )}
            <a className="slab metal small" href="#/profile"><Person /><span>Profile</span></a>
          </>
        ) : (
          <>
            <strong className="player-name">Guest</strong>
            <a className="slab metal small" href="#/sign-in"><Person /><span>Sign in</span></a>
          </>
        ))}
      </header>
      <div className="lodge-middle">
        <div className="duel">
          <ArenaScene />
          <nav className="matches" aria-label="Play 1v1">
            <a className="slab wood trim match" href="#/casual">
              <span className="medal"><Horseshoe /></span>
              <span className="words"><strong className="raised">{MODES.casual}</strong><small>Play 1v1</small></span>
            </a>
            <RankedMatch levels={levels} guest={guest} standing={standing} />
          </nav>
        </div>
        <SoloCard levels={levels} error={error} />
        <nav className="shelf" aria-label="More to play">
          <Mode to="daily" name="Daily Bug" type="app-server" state="DOWN" locked={guest}>One try</Mode>
          <Mode to="simulate" name="Simulation" type="database" locked={guest}>Build anything</Mode>
          <Mode to="friends" name="Friends" type="read-replica" locked={guest}>{waiting > 0 ? <b className="news">{waiting} new</b> : 'Add one'}</Mode>
          <Mode to="leaderboard" name="Leaderboard" type="object-storage" locked={guest}>Best ratings</Mode>
        </nav>
        {account?.name && <button type="button" className="leave" onClick={leave}>Sign out</button>}
      </div>
    </main>
  )
}

/** The server says which Solo level opens Ranked. For a guest that is the last one they can play. */
function RankedMatch({ levels, guest, standing }: { levels?: LevelSummary[]; guest: boolean; standing: Lobby['standing'] | undefined }) {
  const needed = guest ? Math.max(0, ...(levels ?? []).filter((level) => !level.locked).map((level) => level.number)) : (standing?.clearFirst?.number ?? 0)
  const path = (levels ?? []).filter((level) => level.number <= needed)
  const left = path.filter((level) => level.bestStars === 0).length
  const locked = guest || left > 0
  const status = left > 0 ? `${left} Solo ${left === 1 ? 'level' : 'levels'} to go` : guest ? 'Sign in to play' : 'Play for rating'
  return (
    <a className={`slab trim match ${locked ? 'iron' : 'metal'}`} href="#/ranked" aria-label={`${MODES.ranked}. ${locked ? 'Locked. ' : ''}${status}`}>
      <span className="medal">{locked ? <Padlock /> : <Shield />}</span>
      <span className="words">
        <strong className="raised">{MODES.ranked}</strong>
        <small>{status}</small>
        {left > 0 && <span className="pips">{path.map((level) => <i key={level.id} className={level.bestStars > 0 ? 'done' : ''} />)}</span>}
      </span>
    </a>
  )
}

function SoloCard({ levels, error }: { levels?: LevelSummary[]; error: string }) {
  const next = levels?.find((level) => level.bestStars === 0)
  const stars = levels?.reduce((sum, level) => sum + level.bestStars, 0) ?? 0
  const most = (levels?.length ?? 0) * 3
  return (
    <a className="slab stone solo-card" href="#/solo" aria-label={levels && `Solo. ${stars} of ${most} stars. ${next ? `Next: level ${next.number}, ${next.title}` : 'Every level cleared'}`}>
      <span className="solo-top"><strong>Solo</strong>{levels && <span className="star-count"><Star />{stars}<small>/{most}</small></span>}</span>
      {error ? <span className="solo-next" role="alert">{error}</span> : levels && (
        <span className="solo-next">
          {next ? (
            <>
              <b className="gem">{next.number}</b>
              <span><small>{next.locked ? 'Sign in for the next level' : 'Next level'}</small>{next.title}</span>
            </>
          ) : <span>Every level cleared</span>}
        </span>
      )}
      <span className="solo-bar"><i style={{ width: `${most ? (100 * stars) / most : 0}%` }} /></span>
    </a>
  )
}

function Mode({ to, name, type, state, locked, children }: { to: string; name: string; type: string; state?: State; locked: boolean; children: ReactNode }) {
  return (
    <a className="mode" href={`#/${to}`}>
      <Character type={type} state={state} size={44} lit />
      <strong>{name}</strong>
      <small>{locked ? <><Lock /> Sign in</> : children}</small>
    </a>
  )
}

const GOLD = <linearGradient id="icon-gold" x2="0" y2="1"><stop stopColor="#FFF0AE" /><stop offset=".45" stopColor="#F4BF3D" /><stop offset="1" stopColor="#B87409" /></linearGradient>

function Horseshoe() {
  return (
    <svg viewBox="0 0 48 48" aria-hidden="true">
      <defs><linearGradient id="shoe" x2="0" y2="1"><stop stopColor="#F5FAFF" /><stop offset="1" stopColor="#8FA6C2" /></linearGradient></defs>
      <path d="M12 41 Q3 27 8 17 Q13 6 24 6 Q35 6 40 17 Q45 27 36 41 L28 38 Q35 27 32 20 Q29 14 24 14 Q19 14 16 20 Q13 27 20 38Z" fill="url(#shoe)" stroke="#4E6480" strokeWidth="1.5" strokeLinejoin="round" />
      <g fill="#4E6480"><circle cx="12" cy="20" r="1.7" /><circle cx="36" cy="20" r="1.7" /><circle cx="12" cy="29" r="1.7" /><circle cx="36" cy="29" r="1.7" /><circle cx="17" cy="12" r="1.7" /><circle cx="31" cy="12" r="1.7" /></g>
    </svg>
  )
}

function Shield() {
  return (
    <svg viewBox="0 0 48 48" aria-hidden="true">
      <defs>{GOLD}<linearGradient id="shield-face" x2="0" y2="1"><stop stopColor="#5FB1FF" /><stop offset="1" stopColor="#1558C0" /></linearGradient></defs>
      <path d="M24 3 L42 9 V23 Q42 38 24 46 Q6 38 6 23 V9Z" fill="url(#icon-gold)" stroke="#8A5509" strokeWidth="1.2" strokeLinejoin="round" />
      <path d="M24 8.5 L37.5 13 V23 Q37.5 34.5 24 40.5 Q10.500 34.5 10.500 23 V13Z" fill="url(#shield-face)" />
      <path d="M15 24 L24 16 L33 24 V29.500 L24 21.500 L15 29.500Z M17 33 L24 26.500 L31 33 V37 L24 31 L17 37Z" fill="#fff" />
    </svg>
  )
}

function Padlock() {
  return (
    <svg viewBox="0 0 48 48" aria-hidden="true">
      <defs>{GOLD}</defs>
      <path d="M14 23 V16 Q14 6 24 6 Q34 6 34 16 V23" fill="none" stroke="#3F5068" strokeWidth="8" />
      <path d="M14 23 V16 Q14 6 24 6 Q34 6 34 16 V23" fill="none" stroke="#DDE7F2" strokeWidth="4.500" />
      <rect x="8" y="21" width="32" height="23" rx="5" fill="url(#icon-gold)" stroke="#8A5509" strokeWidth="1.2" />
      <path d="M24 28 a3.500 3.500 0 0 1 2 6.300 V39 h-4 V34.300 A3.500 3.500 0 0 1 24 28Z" fill="#5B3A08" />
    </svg>
  )
}

function Flag() {
  return (
    <svg viewBox="0 0 48 48" aria-hidden="true">
      <defs><linearGradient id="flag-face" x2="0" y2="1"><stop stopColor="#FFA45C" /><stop offset="1" stopColor="#D9541C" /></linearGradient></defs>
      <rect x="9" y="4" width="5" height="41" rx="2.500" fill="#F0D9A8" />
      <path d="M14 7 H42 L35 17 L42 27 H14Z" fill="url(#flag-face)" />
    </svg>
  )
}

function Person() {
  return <svg viewBox="0 0 48 48" aria-hidden="true"><circle cx="24" cy="15" r="9.500" fill="#fff" /><path d="M6 43 Q7 28 24 28 Q41 28 42 43Z" fill="#fff" /></svg>
}

function Star() {
  return (
    <svg viewBox="0 0 24 24" aria-hidden="true">
      <defs>{GOLD}</defs>
      <path d="M12 1.800l3.100 6.600 7.200.900-5.300 5 1.400 7.100L12 17.900l-6.400 3.500L7 14.300l-5.300-5 7.200-.900z" fill="url(#icon-gold)" stroke="#8A5509" strokeWidth="1" strokeLinejoin="round" />
    </svg>
  )
}
