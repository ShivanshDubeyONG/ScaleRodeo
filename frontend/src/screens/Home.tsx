import { useEffect, useState } from 'react'
import { getAccount, getFriends, getLevels, getLobby, signOut, type Account, type LevelSummary, type Lobby, type State } from '../api.ts'
import { Character } from '../board/characters.tsx'
import { Lock } from './Locked.tsx'
import { Backdrop, TestYard } from './TestYard.tsx'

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
    <main className="yard">
      <Backdrop />
      {account && <AccountTag name={account.name} leave={leave} />}
      <TestYard />
      <Checkpoint levels={levels} error={error} />
      <a className="paint blue push casual-play" href="#/casual">Play Casual 1v1</a>
      <Milestone levels={levels} guest={guest} standing={standing} />
      <nav className="extras" aria-label="More to play">
        <Extra to="daily" name="Daily Bug" type="app-server" state="DOWN" locked={guest} />
        <Extra to="simulate" name="Simulation" type="database" locked={guest} />
        <Extra to="friends" name="Friends" type="read-replica" locked={guest} waiting={waiting} />
        <Extra to="leaderboard" name="Leaderboard" type="object-storage" locked={guest} />
      </nav>
    </main>
  )
}

function AccountTag({ name, leave }: { name: string | null; leave: () => void }) {
  if (!name) return <a className="paint push account-tag" href="#/sign-in"><Person />Sign in</a>
  return (
    <>
      <button type="button" className="paint push account-tag" popoverTarget="account-menu"><Person /><span>{name}</span><i aria-hidden="true" /></button>
      <div id="account-menu" className="paint" popover="auto">
        <a href="#/profile">Profile</a>
        <button type="button" onClick={leave}>Sign out</button>
      </div>
    </>
  )
}

/** The Solo level to play now. With every level cleared, that is the one with the fewest stars. */
function Checkpoint({ levels, error }: { levels?: LevelSummary[]; error: string }) {
  const open = levels?.find((level) => level.bestStars === 0)
  const level = open ?? levels?.reduce((least, each) => (each.bestStars < least.bestStars ? each : least))
  const fresh = levels?.every((each) => each.bestScore === null)
  const stars = levels?.reduce((sum, each) => sum + each.bestStars, 0)
  return (
    <section className="checkpoint" aria-label="Solo">
      <i className="beacon" aria-hidden="true" />
      <div className="paint board-sign">
        {level && (
          <>
            <h2>Solo Level {level.number}</h2>
            <p>{level.title}</p>
            {!open && <small>All levels cleared. {level.bestStars} of 3 stars here.</small>}
            {level.locked && <small>Sign in to keep going. Your stars come with you.</small>}
            <a className="paint yellow push" href={`#/${level.id}`}>{!open ? 'Replay level' : level.locked ? 'Sign in' : fresh ? `Start Level ${level.number}` : 'Continue'}</a>
          </>
        )}
        {error && <p role="alert" className="bad">{error}</p>}
        <a className="all-levels" href="#/solo"><b>All levels</b>{levels && <span>{stars} of {levels.length * 3} stars</span>}</a>
      </div>
    </section>
  )
}

/** The server opens Ranked with a star at one Solo level and says which. For a guest that is the last one they can play. */
function Milestone({ levels, guest, standing }: { levels?: LevelSummary[]; guest: boolean; standing: Lobby['standing'] | undefined }) {
  const needed = guest ? Math.max(0, ...(levels ?? []).filter((level) => !level.locked).map((level) => level.number)) : (standing?.clearFirst?.number ?? 0)
  const path = (levels ?? []).filter((level) => level.number <= needed)
  const cleared = path.at(-1)?.bestStars !== 0
  if (!guest && cleared) {
    return (
      <a className="paint push milestone" href="#/ranked">
        <Shield />
        <strong>Play Ranked</strong>
        {standing && <span>Rating {standing.rating}, Arena {standing.arena}</span>}
      </a>
    )
  }
  const rule = cleared ? 'Sign in' : guest ? `Clear Level ${needed} and sign in` : `Clear Solo Level ${needed}`
  return (
    <a className="paint grey push milestone" href="#/ranked" aria-label={`Ranked. Locked. ${rule} to unlock`}>
      <Lock />
      <strong>Ranked</strong>
      <span>{rule}</span>
      {!cleared && <span className="pips" aria-hidden="true">{path.map((level) => <i key={level.id} className={level.bestStars > 0 ? 'done' : ''} />)}</span>}
    </a>
  )
}

function Extra({ to, name, type, state, locked, waiting = 0 }: { to: string; name: string; type: string; state?: State; locked: boolean; waiting?: number }) {
  return (
    <a href={`#/${to}`} aria-label={locked ? `${name}. Sign in first` : waiting > 0 ? `${name}. ${waiting} new` : name}>
      <span className="face"><Character type={type} state={state} size={44} />{locked ? <Lock /> : waiting > 0 && <b>{waiting}</b>}</span>
      {name}
    </a>
  )
}

function Person() {
  return <svg viewBox="0 0 24 24" width="20" height="20" aria-hidden="true"><circle cx="12" cy="7.500" r="4.500" /><path d="M3 21 Q3.500 14 12 14 Q20.500 14 21 21Z" /></svg>
}

function Shield() {
  return (
    <svg viewBox="0 0 24 24" width="24" height="24" aria-hidden="true">
      <path d="M12 2 L21 5 V12 Q21 19 12 22.500 Q3 19 3 12 V5Z" fill="#2F82EE" stroke="#10264A" strokeWidth="2" strokeLinejoin="round" />
      <path d="M7.500 13 L12 9 L16.500 13 M7.500 17 L12 13 L16.500 17" fill="none" stroke="#fff" strokeWidth="2.200" strokeLinecap="round" strokeLinejoin="round" />
    </svg>
  )
}
