import { useState, type FormEvent } from 'react'
import { signIn, signUp } from '../api.ts'
import { Host, Place } from './Place.tsx'

/** Signing up or in. Both end at what the player was after, or else at the levels, which then show the account's progress. */
export function AccountScreen({ creating, next }: { creating: boolean; next: string }) {
  const [name, setName] = useState('')
  const [password, setPassword] = useState('')
  const [error, setError] = useState('')
  const [busy, setBusy] = useState(false)
  const action = creating ? 'Sign up' : 'Sign in'

  function send(event: FormEvent) {
    event.preventDefault()
    setBusy(true)
    setError('')
    const answer = creating ? signUp(name.trim(), password) : signIn(name.trim(), password)
    answer.then(() => { location.hash = `#/${next}` }, (e: Error) => {
      setError(e.message)
      setBusy(false)
    })
  }

  return (
    <Place title={action} layout="hosted">
      <Host type="load-balancer">{creating ? 'The stars and scores you earned in this browser come with you.' : 'Good to see you again!'}</Host>
      <div className="cards-column sign">
        <form className="card large" onSubmit={send}>
          <label>
            Name
            <input value={name} onChange={(e) => setName(e.target.value)} name="username" autoComplete="username" autoCapitalize="none" autoCorrect="off" spellCheck={false} maxLength={20} required />
            {creating && <small>3 to 20 letters, numbers or _</small>}
          </label>
          <label>
            Password
            <input value={password} onChange={(e) => setPassword(e.target.value)} type="password" name="password" autoComplete={creating ? 'new-password' : 'current-password'} required />
            {creating && <small>At least 8 characters. It cannot be reset yet, so keep it safe.</small>}
          </label>
          {creating && <p className="how">Other players can see your name, rating and latest matches. You can make your profile private at any time.</p>}
          {error && <p className="bad" role="alert">{error}</p>}
          <button className="main" disabled={busy}>{action}</button>
        </form>
        <a className="switch" href={`#/${creating ? 'sign-in' : 'sign-up'}${next && `?next=${next}`}`}>
          {creating ? 'Already have an account? Sign in' : 'New here? Sign up'}
        </a>
      </div>
    </Place>
  )
}
