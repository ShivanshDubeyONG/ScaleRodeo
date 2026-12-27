import { useEffect, useState } from 'react'
import { getLobby, type Lobby, startMatch } from '../api.ts'
import { Character } from '../board/characters.tsx'

/** What a match is, and the button that starts one. Whoever is in a match goes straight back to it, because its clock runs on. */
export function CasualScreen() {
  const [lobby, setLobby] = useState<Lobby>()
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState('')

  useEffect(() => {
    getLobby().then((found) => (found.match ? location.replace(`#/casual/${found.match}`) : setLobby(found)), (e: Error) => setError(e.message))
  }, [])

  function play() {
    setBusy(true)
    setError('')
    startMatch().then(({ match }) => (location.hash = `#/casual/${match}`), (e: Error) => {
      setError(e.message)
      setBusy(false)
    })
  }

  return (
    <main>
      <header className="hud">
        <a className="back" href="#/">‹ Home</a>
        <h1>Casual</h1>
      </header>
      <div className="profile">
        {error && <p className="card error" role="alert">{error}</p>}
        {lobby?.missed && (
          <section className="card missed" role="status">
            <p><strong>{lobby.missed.opponent} won your last match.</strong> The time was up before you submitted, so it counts as a loss.</p>
            <a className="button" href={`#/casual/${lobby.missed.id}`}>See the result</a>
          </section>
        )}
        {lobby && (
          <section className="card lobby">
            <div className="cast">{['app-server', 'database', 'cache'].map((type) => <Character key={type} type={type} size={80} />)}</div>
            <h2>You against one opponent</h2>
            <ol>
              <li><strong>Read the case.</strong> {lobby.readSeconds} seconds.</li>
              <li><strong>Build a system.</strong> {lobby.buildSeconds / 60} minutes and {lobby.tests} test runs. You both have the same parts and the same budget.</li>
              <li><strong>Submit before the time is up.</strong> Both designs then face the same final test.</li>
            </ol>
            <p>The higher score wins. Within {lobby.tieWithin} points, the cheaper design wins.</p>
            <button type="button" className="main" disabled={busy} onClick={play}>{busy ? 'Finding an opponent' : 'Play'}</button>
          </section>
        )}
      </div>
    </main>
  )
}
