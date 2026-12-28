import { useEffect, useState } from 'react'
import { getAccount, getFriends, getLevels, signOut, type Account, type LevelSummary } from '../api.ts'
import { Character } from '../board/characters.tsx'
import { Hills } from '../board/Scenery.tsx'
import { APP_NAME, CHAPTERS } from '../names.ts'
import { Lock } from './Locked.tsx'
import { Stars } from './Stars.tsx'
import { WideHome } from './WideHome.tsx'

const WIDE = matchMedia('(min-width: 960px)')

export function LevelList() {
  const [levels, setLevels] = useState<LevelSummary[]>()
  const [account, setAccount] = useState<Account>()
  /** Requests and challenges from friends that wait for an answer. */
  const [waiting, setWaiting] = useState(0)
  const [error, setError] = useState('')
  const [wide, setWide] = useState(WIDE.matches)
  const failed = (e: Error) => setError(e.message)

  useEffect(() => {
    getAccount().then((found) => {
      setAccount(found)
      if (found.name) getFriends().then(({ players, challenges }) => setWaiting(players.filter((each) => each.relation === 'RECEIVED').length + challenges.length), () => undefined)
    }, failed)
    getLevels().then(setLevels, failed)
  }, [])

  useEffect(() => {
    const update = () => setWide(WIDE.matches)
    WIDE.addEventListener('change', update)
    return () => WIDE.removeEventListener('change', update)
  }, [])

  /** The levels are asked for again, so nothing of this account stays on the screen. */
  function leave() {
    setError('')
    signOut().then((guest) => {
      setAccount(guest)
      setLevels(undefined)
      return getLevels().then(setLevels)
    }).catch(failed)
  }

  if (wide) return <WideHome levels={levels} account={account} waiting={waiting} error={error} leave={leave} />

  const guest = account && !account.name
  const next = levels?.find((level) => !level.locked && level.bestStars === 0)

  return (
    <main className="home">
      <header className="scene">
        <Hills />
        <h1>{APP_NAME}</h1>
        <div className="cast">
          {['load-balancer', 'app-server', 'cache', 'database', 'queue'].map((type) => <Character key={type} type={type} size={96} />)}
        </div>
      </header>
      <nav className="account" aria-label="Account">
        {account && (account.name
          ? <><a className="button who" href="#/profile"><span>{account.name}</span><b>Profile</b></a><button type="button" onClick={leave}>Sign out</button></>
          : <>{next && <a className="button main play-solo" href={`#/${next.id}`}>Play Level {next.number}</a>}<a className="sign-in" href="#/sign-in">Sign in</a></>)}
      </nav>
      <div className="lists">
        <section className="casual">
          <h2 className="on-sky">Casual</h2>
          <a className="card level" href="#/casual">
            <i className="number"><Character type="load-balancer" size={48} /></i>
            <strong>Same case, same clock. The better design wins</strong>
            <span>1v1</span>
          </a>
        </section>
        <section>
          <h2 className="on-sky">Ranked</h2>
          <a className={guest ? 'card level locked' : 'card level'} href="#/ranked">
            <i className="number"><Character type="cdn" size={48} /></i>
            <strong>Win to raise your rating</strong>
            <span>{guest ? <><Lock /> Locked</> : '1v1'}</span>
          </a>
        </section>
        <section className="daily">
          <h2 className="on-sky">Daily Bug</h2>
          <a className={guest ? 'card level locked' : 'card level'} href="#/daily">
            <i className="number"><Character type="app-server" state="DOWN" size={48} /></i>
            <strong>One broken system a day. Find the best fix</strong>
            <span>{guest ? <><Lock /> Locked</> : 'One try'}</span>
          </a>
        </section>
        <section>
          <h2 className="on-sky">Players</h2>
          <a className={guest ? 'card level locked' : 'card level'} href="#/friends">
            <i className="number"><Character type="read-replica" size={48} /></i>
            <strong>Friends</strong>
            <span>{guest ? <><Lock /> Locked</> : waiting > 0 ? <b className="tag new">{waiting} new</b> : 'Add one'}</span>
          </a>
          <a className={guest ? 'card level locked' : 'card level'} href="#/leaderboard">
            <i className="number"><Character type="object-storage" size={48} /></i>
            <strong>Leaderboard</strong>
            <span>{guest ? <><Lock /> Locked</> : 'Best ratings'}</span>
          </a>
        </section>
        <section className="solo">
          <h2 className="on-sky">Solo</h2>
          {error && <p className="card error" role="alert">{error}</p>}
          {levels && [...new Set(levels.map((level) => level.chapter))].map((chapter) => {
            const own = levels.filter((level) => level.chapter === chapter)
            return (
              <div key={chapter} className="chapter">
                <h3 className="on-sky">Chapter {chapter}: {CHAPTERS[chapter]}</h3>
                {own.map((level) => (
                  <a key={level.id} className={level.locked ? 'card level locked' : 'card level'} href={`#/${level.id}`}>
                    <b className="number">{level.number}</b>
                    <strong>{level.title}</strong>
                    {level.locked
                      ? <span><Lock /> Locked</span>
                      : level.bestScore === null
                        ? <span>New</span>
                        : <span><Stars count={level.bestStars} /> Best {level.bestScore}</span>}
                  </a>
                ))}
              </div>
            )
          })}
        </section>
        <section>
          <h2 className="on-sky">Simulation</h2>
          <a className={guest ? 'card level locked' : 'card level'} href="#/simulate">
            <i className="number"><Character type="database" state="STRUGGLING" size={48} /></i>
            <strong>Build your own system, then break it</strong>
            <span>{guest ? <><Lock /> Locked</> : 'No budget'}</span>
          </a>
        </section>
      </div>
    </main>
  )
}
