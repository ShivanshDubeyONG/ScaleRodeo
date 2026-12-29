import { useEffect, useRef, useState } from 'react'
import { addressOf, connect, joinSearch, type Mode, type OpenMatch, startMatch } from '../api.ts'
import { Character } from '../board/characters.tsx'
import { MODES } from '../names.ts'

interface Props {
  mode: Mode
  /** With what went wrong, or nothing if the player stopped it. */
  onStop: (problem: string) => void
}

/** Looks for an opponent as long as it is on the screen. The server finds a real player, or someone to stand in for one. */
export function Searching({ mode, onStop }: Props) {
  const [seconds, setSeconds] = useState(0)
  const stop = useRef(onStop)
  stop.current = onStop

  useEffect(() => {
    let gone = false
    let line: WebSocket | undefined
    const clock = setInterval(() => setSeconds((before) => before + 1), 1000)
    const go = (match: OpenMatch) => { if (!gone) location.hash = addressOf(match) }
    const fail = (e: Error) => { if (!gone) stop.current(e.message) }

    joinSearch(mode).then(({ open }) => {
      if (gone) return
      if (open) return go(open)
      let connected = false
      let found = false
      line = connect(mode)
      line.onopen = () => { connected = true }
      line.onmessage = ({ data }) => {
        const [kind, match] = String(data).split(' ')
        found = true
        go({ mode: kind as OpenMatch['mode'], match })
      }
      line.onclose = () => {
        if (found || gone) return
        // Some networks let no such connection through. A saved design or a bot needs none.
        if (connected) fail(new Error('The search was interrupted. Try again.'))
        else startMatch(mode).then(go, fail)
      }
    }).catch(fail)

    return () => {
      gone = true
      clearInterval(clock)
      line?.close()
    }
  }, [mode])

  return (
    <main>
      <header className="hud">
        <a className="back" href="#/">‹ Home</a>
        <h1>{MODES[mode]}</h1>
      </header>
      <div className="profile">
        <section className="card lobby searching">
          <div className="cast">{['app-server', 'load-balancer'].map((type) => <Character key={type} type={type} size={80} />)}</div>
          <h2 role="status">Finding an opponent</h2>
          <p aria-hidden="true">{seconds} s</p>
          <button type="button" onClick={() => onStop('')}>Cancel</button>
        </section>
      </div>
    </main>
  )
}
