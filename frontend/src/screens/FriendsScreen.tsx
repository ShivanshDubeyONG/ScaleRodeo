import { useEffect, useState, type FormEvent } from 'react'
import { addFriend, type Friends, getFriends, removeFriend, SignInNeeded } from '../api.ts'
import { Locked } from './Locked.tsx'

export function FriendsScreen() {
  const [friends, setFriends] = useState<Friends>()
  const [name, setName] = useState('')
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState('')
  const [locked, setLocked] = useState(false)
  const failed = (e: Error) => (e instanceof SignInNeeded ? setLocked(true) : setError(e.message))

  useEffect(() => {
    getFriends().then(setFriends, failed)
  }, [])

  if (locked) return <Locked to="friends" />

  function change(what: Promise<Friends>, then?: () => void) {
    setBusy(true)
    setError('')
    what.then((now) => { setFriends(now); then?.() }, failed).finally(() => setBusy(false))
  }
  function add(event: FormEvent) {
    event.preventDefault()
    change(addFriend(name.trim()), () => setName(''))
  }

  const those = (relation: string) => friends?.players.filter((each) => each.relation === relation) ?? []
  return (
    <main>
      <header className="hud">
        <a className="back" href="#/">‹ Home</a>
        <h1>Friends</h1>
      </header>
      <div className="profile">
        {friends?.challenges.map(({ match, from }) => (
          <section key={match} className="card missed">
            <p><strong>{from} challenges you.</strong> Same case, same clock, not rated.</p>
            <a className="button main" href={`#/challenge/${match}`}>See the challenge</a>
          </section>
        ))}
        <form className="card add" onSubmit={add}>
          <label htmlFor="friend">Add a friend by name</label>
          <input id="friend" value={name} onChange={(e) => setName(e.target.value)} autoComplete="off" autoCapitalize="none" autoCorrect="off" spellCheck={false} maxLength={20} required />
          <button className="main" disabled={busy}>Add</button>
          {error && <p className="bad" role="alert">{error}</p>}
        </form>
        {those('RECEIVED').length > 0 && (
          <section className="card">
            <h2>Want to be your friend</h2>
            <ul className="people">
              {those('RECEIVED').map((each) => (
                <li key={each.name}>
                  <a href={`#/players/${each.name}`}>{each.name}</a>
                  <button type="button" className="main" disabled={busy} onClick={() => change(addFriend(each.name))}>Accept</button>
                  <button type="button" disabled={busy} onClick={() => change(removeFriend(each.name))}>No</button>
                </li>
              ))}
            </ul>
          </section>
        )}
        {friends && (
          <section className="card">
            <h2>Your friends</h2>
            {those('FRIENDS').length === 0 && <p>Nobody yet. Friends can send you challenges, and they see your profile even if it is private.</p>}
            <ul className="people">
              {those('FRIENDS').map((each) => (
                <li key={each.name}><a href={`#/players/${each.name}`}>{each.name}</a><span>{each.rating ?? 'No rating yet'}</span></li>
              ))}
              {those('SENT').map((each) => (
                <li key={each.name}>
                  <a href={`#/players/${each.name}`}>{each.name}</a>
                  <span>Asked</span>
                  <button type="button" disabled={busy} onClick={() => change(removeFriend(each.name))}>Take back</button>
                </li>
              ))}
            </ul>
          </section>
        )}
      </div>
    </main>
  )
}
