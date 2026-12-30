import { useEffect, useState } from 'react'
import { addressOf, getLobby, type Lobby, type Mode, SignInNeeded } from '../api.ts'
import { MODES } from '../names.ts'
import { Flag, Shield } from './icons.tsx'
import { Locked } from './Locked.tsx'
import { ArenaPlace } from './Place.tsx'
import { Searching } from './Searching.tsx'

/** What a match is, and the button that starts one. Whoever is in a match goes straight back to it, because its clock runs on. */
export function LobbyScreen({ mode }: { mode: Mode }) {
  const [lobby, setLobby] = useState<Lobby>()
  const [searching, setSearching] = useState(false)
  const [error, setError] = useState('')
  const [locked, setLocked] = useState(false)

  useEffect(() => {
    if (searching) return
    getLobby(mode).then(
      (found) => (found.open ? location.replace(addressOf(found.open)) : setLobby(found)),
      (e: Error) => (e instanceof SignInNeeded ? setLocked(true) : setError(e.message)),
    )
  }, [mode, searching])

  if (locked) return <Locked to={mode} />

  if (searching) return <Searching mode={mode} onStop={(problem) => { setError(problem); setSearching(false) }} />

  const clearFirst = lobby?.standing?.clearFirst
  return (
    <ArenaPlace title={MODES[mode]}>
      {error && <p className="card error" role="alert">{error}</p>}
      {lobby?.missed && (
        <section className="card news-card" role="status">
          <Missed {...lobby.missed} graceSeconds={lobby.graceSeconds} />
          <a className="button" href={`#/${mode}/${lobby.missed.id}`}>See the result</a>
        </section>
      )}
      {lobby?.crate && (
        <section className="card news-card" role="status">
          <p><strong>Your Supply Crate is still closed.</strong> You earned it with your first win.</p>
          <a className="button" href={addressOf(lobby.crate)}>Go and open it</a>
        </section>
      )}
      {lobby && (
        <section className="card large lobby">
          {lobby.standing && <Standing {...lobby.standing} />}
          <h2>You against one opponent</h2>
          {clearFirst
            ? <><p><strong>Get a star at Solo Level {clearFirst.number} first.</strong> Then Ranked opens.</p><a className="button main big" href={`#/${clearFirst.id}`}>Play Level {clearFirst.number}</a></>
            : <button type="button" className="main big" onClick={() => setSearching(true)}>Play</button>}
          <ol>
            <li><strong>Read the case.</strong> {lobby.readSeconds} seconds.</li>
            {lobby.picks > 0 && <li><strong>Pick {lobby.picks} parts.</strong> {lobby.pickSeconds} seconds. You both pick from the same ones, in secret. An app server and a database are always yours.</li>}
            <li><strong>Build a system.</strong> {lobby.buildSeconds / 60} minutes and {lobby.tests} test runs. You both have {lobby.picks > 0 ? '' : 'the same parts and '}the same budget.</li>
            <li><strong>Submit before the time is up.</strong> Both designs then face the same final test.</li>
            {lobby.attacks > 0 && <li><strong>Attack the other design.</strong> {lobby.attackSeconds} seconds for {lobby.attacks} attacks. Your opponent attacks yours. Surviving is worth 20 of the 100 points.</li>}
          </ol>
          <p className="how">Stay until the end. Against a real player, {lobby.graceSeconds} seconds away lose the match.</p>
          <p className="how">The higher score wins. Within {lobby.tieWithin} points, 3 quick questions decide. If your opponent's design is from an earlier match, the cheaper one wins instead.{lobby.standing && ' A win raises your rating, a loss lowers it.'}</p>
        </section>
      )}
    </ArenaPlace>
  )
}

function Missed({ opponent, reason, graceSeconds }: NonNullable<Lobby['missed']> & { graceSeconds: number }) {
  const both = reason === 'BOTH_TIME' || reason === 'BOTH_LEFT'
  const left = reason === 'LEFT' || reason === 'BOTH_LEFT'
  return (
    <p>
      <strong>{both ? 'Nobody' : opponent} won your last match.</strong>{' '}
      {left ? `You were away for more than ${graceSeconds} seconds` : 'The time was up before you submitted'}, so it counts as a loss.
    </p>
  )
}

/** The same plates as at the top of the home page, and how far the next arena is. */
function Standing({ rating, arena, upAt, downAt }: NonNullable<Lobby['standing']>) {
  return (
    <div className="navy standing">
      <span className="chip"><Shield /><span><small>Rating</small> {rating}</span></span>
      <span className="chip"><Flag /><span><small>Arena</small> {arena}</span></span>
      {(upAt || downAt) && <p>{upAt && `Arena ${arena + 1} opens at ${upAt}. `}{downAt && `You drop to Arena ${arena - 1} at ${downAt}.`}</p>}
    </div>
  )
}
