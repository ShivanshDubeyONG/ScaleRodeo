import { type ReactNode, useState } from 'react'
import type { Design, Rules } from '../api.ts'
import { Side } from '../screens/Frame.tsx'
import { abilityOf, componentName, nodeName } from '../names.ts'
import { Board, type Selection } from './Board.tsx'
import { Character, familyOf } from './characters.tsx'
import { add, atLimit, connect, type Edit, removeLink, removeNode, targets } from './edit.ts'
import { USERS } from './layout.ts'
import { NodeCard, PartCard } from './PartCard.tsx'

interface Props {
  rules: Rules
  design: Design
  /** The board to go back to. */
  start: Design
  busy: boolean
  /** Why the server would not run the board, if it would not. */
  problem: string
  onChange: (design: Design) => void
  /** The player tapped the board, so the last problem has been read. */
  onTouch: () => void
  /** Closes the side on a phone. */
  onBuild: () => void
  /** What the side says above the parts. */
  brief: ReactNode
  /** The buttons that run the board. */
  children: ReactNode
}

const START = 'Tap a part below to add it. Tap a part on the board to connect it.'

/** More parts than this do not fit in one row on a phone, so there they fold away. */
const ONE_ROW = 5

export function Parts({ rules, title = 'Your parts' }: { rules: Rules; title?: string }) {
  return (
    <section>
      <h2 className="on-sky">{title}</h2>
      <ul className="parts">{rules.offered.map((part) => <PartCard key={part.type} part={part} />)}</ul>
    </section>
  )
}

export function Editor({ rules, design, start, busy, problem, onChange, onTouch, onBuild, brief, children }: Props) {
  const [selection, setSelection] = useState<Selection>(null)
  const [note, setNote] = useState({ text: START, failed: false })
  const folds = rules.offered.length > ONE_ROW
  const [unfolded, setUnfolded] = useState(design.nodes.length === 0)

  const source = selection && 'node' in selection ? selection.node : undefined
  const link = selection && 'from' in selection ? selection : undefined
  const open = source ? targets(rules, design, source) : []

  function say(text: string, failed = false) {
    setNote({ text, failed })
    onTouch()
  }

  function apply(edit: Edit) {
    say(edit.message, edit.failed)
    if (edit.failed) return // keep the selection, so the next tap can put it right
    setSelection(null)
    onChange(edit.design)
  }

  function pickNode(id: string) {
    if (source === id) return cancel()
    if (source && design.links.some((l) => l.from === source && l.to === id)) return pickLink(source, id)
    if (source) return apply(connect(rules, design, source, id))
    setSelection({ node: id })
    const part = rules.offered.find((c) => c.type === design.nodes.find((n) => n.id === id)?.type)
    const name = `${nodeName(design, id)}${part ? `: ${abilityOf(part)}` : ' selected'}.`
    say(`${name} ${targets(rules, design, id).length ? 'Tap a yellow spot to connect to it.' : 'Nothing new here to connect it to.'}`)
  }

  function pickLink(from: string, to: string) {
    setSelection({ from, to })
    say(`${nodeName(design, from)} → ${nodeName(design, to)} selected.`)
  }

  function cancel() {
    setSelection(null)
    say(START)
  }

  return (
    <>
      <div className="stage">
        <Board
          design={design}
          offered={rules.offered}
          editing={{ selection, targets: open, onNode: pickNode, onLink: pickLink, onEmpty: () => selection && cancel() }}
        />
      </div>

      <Side buttons={<button type="button" className="main" onClick={onBuild}>Build</button>}>
        {source && source !== USERS && <NodeCard design={design} rules={rules} id={source} />}
        {brief}
        {design !== start && (
          <button
            type="button"
            onClick={() => {
              apply({ design: start, message: 'Back to the starting design.' })
              onBuild()
            }}
          >
            Start over
          </button>
        )}
        <Parts rules={rules} />
      </Side>

      <div className="panel build">
        <p className={problem || note.failed ? 'note failed' : 'note'} role="status">{problem || note.text}</p>
        <div className={`tray n${rules.offered.length}${folds ? ' folds' : ''}${folds && !unfolded ? ' folded' : ''}`}>
          {rules.offered.map((part) => {
            const full = atLimit(rules, design, part.type)
            return (
              <button
                key={part.type}
                type="button"
                className={familyOf(part.type)}
                disabled={busy || full}
                onClick={() => apply(add(design, part.type))}
              >
                <i className="art"><Character type={part.type} size={52} /></i>
                <span>{componentName(part.type)}</span>
                <small>{full ? `Limit ${rules.limits[part.type]}` : `$${part.cost}`}</small>
              </button>
            )
          })}
        </div>
        {/* These take the place of the other buttons, so the board keeps its size between two taps. */}
        {selection ? (
          <div className="buttons">
            {source !== USERS && (
              <button type="button" className="remove" onClick={() => apply(link ? removeLink(design, link.from, link.to) : removeNode(design, source!))}>
                Remove {link ? 'connection' : nodeName(design, source!)}
              </button>
            )}
            <button type="button" onClick={cancel}>Cancel</button>
          </div>
        ) : (
          <div className="buttons">
            {folds && (
              <button type="button" className="phone-only" aria-expanded={unfolded} onClick={() => setUnfolded(!unfolded)}>
                {unfolded ? 'Hide parts' : 'Add part'}
              </button>
            )}
            {children}
          </div>
        )}
      </div>
    </>
  )
}
