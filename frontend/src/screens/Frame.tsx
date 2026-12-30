import type { ReactNode } from 'react'
import { Backdrop } from './ArenaScene.tsx'

interface HudProps {
  /** What the way back is called, and where it goes. */
  place?: string
  to?: string
  title: ReactNode
  /** The title in full, when what is shown is short. */
  label?: string
  right?: ReactNode
  goal: ReactNode
  detail: ReactNode
  /** On a phone the bar under the title opens and closes the side. */
  open: boolean
  onToggle: () => void
}

export function Hud({ place = 'Home', to = '#/', title, label, right, goal, detail, open, onToggle }: HudProps) {
  return (
    <header className="hud">
      <a className="back" href={to}>‹ {place}</a>
      <h1 aria-label={label}>{title}</h1>
      <span className="hud-right">{right}</span>
      <button type="button" className="goal" aria-expanded={open} onClick={onToggle}>
        <span>{goal}</span>
        <b>{detail}</b>
      </button>
    </header>
  )
}

/** Beside the board on a wide screen. On a phone it takes the place of the board, with its own buttons to go back. */
export function Side({ children, buttons }: { children: ReactNode; buttons: ReactNode }) {
  return (
    <aside className="side">
      <Backdrop />
      <div className="cards">{children}</div>
      <div className="panel phone-only"><div className="buttons">{buttons}</div></div>
    </aside>
  )
}
