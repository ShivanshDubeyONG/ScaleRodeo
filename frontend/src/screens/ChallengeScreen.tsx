import { useEffect, useState } from 'react'
import { addressOf, type Challenge, getChallenge, getFriends, playChallenge, sendChallenge } from '../api.ts'
import { Character } from '../board/characters.tsx'
import { CopyButton } from './CopyButton.tsx'

/** Where the link of a challenge leads. */
export function ChallengeScreen({ id }: { id: string }) {
  const [challenge, setChallenge] = useState<Challenge>()
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState('')

  useEffect(() => {
    getChallenge(id).then(setChallenge, (e: Error) => setError(e.message))
  }, [id])

  function play() {
    setBusy(true)
    setError('')
    playChallenge(id).then((open) => (location.hash = addressOf(open)), (e: Error) => {
      setError(e.message)
      setBusy(false)
    })
  }

  return (
    <main>
      <header className="hud">
        <a className="back" href="#/">‹ Home</a>
        <h1>Challenge</h1>
      </header>
      <div className="profile">
        {error && <p className="card error" role="alert">{error}</p>}
        {challenge && (
          <section className="card lobby">
            <div className="cast">{['app-server', 'load-balancer'].map((type) => <Character key={type} type={type} size={80} />)}</div>
            {challenge.yours
              ? <><h2>This is your challenge</h2><Share id={id} answers={challenge.answers} /></>
              : (
                <>
                  <h2>{challenge.from ?? 'A friend'} challenges you</h2>
                  <p>You get the case they had: the same parts, budget and final test. {challenge.buildSeconds / 60} minutes to build, {challenge.tests} test runs. The better design wins.</p>
                  <p>It is not rated, and you can play it once.</p>
                  {challenge.played
                    ? <a className="button main" href={`#/casual/${challenge.played}`}>See your match</a>
                    : <button type="button" className="main" disabled={busy} onClick={play}>Play</button>}
                </>
              )}
          </section>
        )}
      </div>
    </main>
  )
}

/** On the result of a Casual match: nothing is asked for until it is opened. */
export function ChallengeFriend({ id }: { id: string }) {
  const [challenge, setChallenge] = useState<Challenge>()
  const [error, setError] = useState('')
  const open = () => { if (!challenge) getChallenge(id).then(setChallenge, (e: Error) => setError(e.message)) }
  return (
    <details className="challenge" onToggle={open}>
      <summary>Challenge a friend</summary>
      {error && <p className="bad" role="alert">{error}</p>}
      {challenge && <Share id={id} answers={challenge.answers} />}
    </details>
  )
}

/** The link, friends to send it to, and how it went for whoever played it. */
function Share({ id, answers }: { id: string; answers: Challenge['answers'] }) {
  const [friends, setFriends] = useState<string[]>([])
  const [sent, setSent] = useState<string[]>([])
  const [error, setError] = useState('')

  useEffect(() => {
    // A guest has none, and the link works without them.
    getFriends().then((all) => setFriends(all.players.filter((each) => each.relation === 'FRIENDS').map((each) => each.name)), () => undefined)
  }, [])

  function send(name: string) {
    setError('')
    sendChallenge(id, name).then(() => setSent((before) => [...before, name]), (e: Error) => setError(e.message))
  }

  return (
    <div className="share">
      <p>They get the same case, and play against your design.</p>
      <CopyButton label="Copy link" text={`${location.origin}${location.pathname}#/challenge/${id}`} />
      {error && <p className="bad" role="alert">{error}</p>}
      {friends.length > 0 && (
        <ul className="people">
          {friends.map((name) => (
            <li key={name}>
              <strong>{name}</strong>
              <button type="button" disabled={sent.includes(name)} onClick={() => send(name)}>{sent.includes(name) ? 'Sent' : 'Send'}</button>
            </li>
          ))}
        </ul>
      )}
      {answers.length > 0 && (
        <>
          <h3>Played by</h3>
          <ul className="people">
            {answers.map(({ name, outcome, score }, i) => (
              <li key={i}>
                <strong>{name ?? 'A friend'}</strong>
                <span>{{ WIN: 'Won', LOSS: 'Lost', DRAW: 'Draw' }[outcome]}{score === null ? ', out of time' : ` with ${score}`}</span>
              </li>
            ))}
          </ul>
        </>
      )}
    </div>
  )
}
