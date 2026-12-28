import { useEffect, useState } from 'react'
import { type BoardName, getLeaderboard, type Leaderboard, SignInNeeded } from '../api.ts'
import { BOARDS } from '../names.ts'
import { Locked } from './Locked.tsx'

export function LeaderboardScreen({ board }: { board: BoardName }) {
  const [shown, setShown] = useState<Leaderboard & { board: BoardName }>()
  const [error, setError] = useState('')
  const [locked, setLocked] = useState(false)

  useEffect(() => {
    let current = true // an answer for the board before this one comes too late
    setError('')
    getLeaderboard(board).then((found) => current && setShown({ ...found, board }), (e: Error) => {
      if (e instanceof SignInNeeded) setLocked(true)
      else if (current) setError(e.message)
    })
    return () => { current = false }
  }, [board])

  if (locked) return <Locked to={`leaderboard/${board}`} />
  const now = shown?.board === board ? shown : undefined
  return (
    <main>
      <header className="hud">
        <a className="back" href="#/">‹ Home</a>
        <h1 className="long">Leaderboard</h1>
      </header>
      <div className="profile">
        <nav className="tabs" aria-label="Leaderboards">
          {(Object.keys(BOARDS) as BoardName[]).map((each) => (
            <a key={each} className={each === board ? 'button main' : 'button'} aria-current={each === board ? 'page' : undefined} href={`#/leaderboard/${each}`}>{BOARDS[each]}</a>
          ))}
        </nav>
        {error && <p className="card error" role="alert">{error}</p>}
        {now && (
          <section className="card">
            <h2>{board === 'college' ? now.college ?? 'Your college' : board === 'friends' ? 'You and your friends' : 'Best ratings'}</h2>
            {empty(board, now)}
            {now.hidden && board !== 'friends' && <p>Your profile is private, so you are not on this one. <a href="#/profile">Change it</a></p>}
            <ol className="people ranks">
              {now.rows.map((row) => (
                <li key={row.name} className={row.you ? 'you' : ''}>
                  <b>{row.place}</b>
                  <a href={row.you ? '#/profile' : `#/players/${row.name}`}>{row.name}</a>
                  <span>{row.rating}</span>
                </li>
              ))}
            </ol>
          </section>
        )}
      </div>
    </main>
  )
}

function empty(board: BoardName, { rows, college }: Leaderboard) {
  if (board === 'college' && !college) return <p>Choose your college in <a href="#/profile">your profile</a> to see who is best there.</p>
  if (rows.length) return null
  return <p>Nobody here has finished a Ranked match yet. <a href="#/ranked">Play one</a></p>
}
