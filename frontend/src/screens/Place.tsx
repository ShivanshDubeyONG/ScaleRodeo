import type { ReactNode } from 'react'
import type { State } from '../api.ts'
import { ArenaScene, Backdrop, Stand } from './ArenaScene.tsx'

interface PlaceProps {
  /** What the wooden sign says. */
  title: string
  /** The sign in full, when what it shows is short. */
  label?: string
  /** What stands where the way home is, on a page nobody should leave. */
  corner?: ReactNode
  right?: ReactNode
  /** How the page is laid out, as a class. */
  layout?: string
  children: ReactNode
}

/** A page around the game. It stands in the same land as the home page, under a wooden sign with its name. */
export function Place({ title, label, corner, right, layout = '', children }: PlaceProps) {
  return (
    <main className={`lodge place ${layout}`}>
      <Backdrop />
      <header className="place-top">
        {corner ?? <a className="slab navy small" href="#/">‹ Home</a>}
        <h1 className="wood wood-sign" aria-label={label}><span>{title}</span></h1>
        <div className="hud-right">{right}</div>
      </header>
      <div className="place-body">{children}</div>
    </main>
  )
}

/** Before a match. The arena carries the sign here, and what there is to know stands next to it. */
export function ArenaPlace({ title, searching, children }: { title: string; searching?: boolean; children: ReactNode }) {
  return (
    <main className="lodge place in-arena">
      <Backdrop />
      <h1 className="unseen">{title}</h1>
      <header className="place-top"><a className="slab navy small" href="#/">‹ Home</a></header>
      <div className="place-body">
        <ArenaScene sign={title} searching={searching} />
        <div className="cards-column">{children}</div>
      </div>
    </main>
  )
}

/** Whose page it is: the character from its button on the home page, with something to say. */
export function Host({ type, state, children }: { type: string; state?: State; children?: ReactNode }) {
  return (
    <div className="host">
      {children && <p className="says">{children}</p>}
      <Stand type={type} state={state} />
    </div>
  )
}
