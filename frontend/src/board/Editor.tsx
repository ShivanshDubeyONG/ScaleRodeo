import { useState } from 'react'
import type { Design, Level } from '../api.ts'
import { componentName, nodeName } from '../names.ts'
import { Board, type Selection } from './Board.tsx'
import { add, atLimit, connect, cost, type Edit, removeLink, removeNode, targets } from './edit.ts'
import { USERS } from './layout.ts'

interface Props {
  level: Level
  design: Design
  busy: boolean
  /** Why the server would not run the board, if it would not. */
  problem: string
  onChange: (design: Design) => void
  /** The player tapped the board, so the last problem has been read. */
  onTouch: () => void
  onTest: () => void
  onSubmit: () => void
}

const START = 'Tap a part below to add it. Tap a part on the board to connect it. Tap a line to remove it.'

export function Editor({ level, design, busy, problem, onChange, onTouch, onTest, onSubmit }: Props) {
  const [selection, setSelection] = useState<Selection>(null)
  const [note, setNote] = useState({ text: START, failed: false })

  const source = selection && 'node' in selection ? selection.node : undefined
  const link = selection && 'from' in selection ? selection : undefined
  const open = source ? targets(level, design, source) : []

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
    if (source) return apply(connect(level, design, source, id))
    setSelection({ node: id })
    const name = nodeName(design, id)
    const next = targets(level, design, id)
    say(next.length ? `${name} selected. Tap a yellow part to connect to it.` : `${name} selected. Nothing here for it to connect to.`)
  }

  function cancel() {
    setSelection(null)
    say(START)
  }

  const spent = cost(level, design)
  return (
    <>
      <Board
        design={design}
        offered={level.offered}
        editing={{
          selection,
          targets: open,
          onNode: pickNode,
          onLink: (from, to) => {
            setSelection({ from, to })
            say(`Connection from ${nodeName(design, from)} to ${nodeName(design, to)} selected.`)
          },
          onEmpty: () => selection && cancel(),
        }}
      />
      {design !== level.startingDesign && (
        <button type="button" className="last" onClick={() => apply({ design: level.startingDesign, message: 'Back to the starting design.' })}>
          Start over
        </button>
      )}
      <div className="panel">
        <div className="panel-top">
          <p className={problem || note.failed ? 'note failed' : 'note'} role="status">{problem || note.text}</p>
          <p className={spent > level.budget ? 'spent over' : 'spent'}>${spent} / ${level.budget}</p>
        </div>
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
          <div className={`buttons tray${level.offered.length > 4 ? ' two-rows' : ''}`}>
            {level.offered.map((part) => {
              const full = atLimit(level, design, part.type)
              return (
                <button key={part.type} type="button" disabled={busy || full} onClick={() => apply(add(design, part.type))}>
                  <span>{componentName(part.type)}</span>
                  <small>{full ? `Limit ${level.limits[part.type]}` : `+ $${part.cost}`}</small>
                </button>
              )
            })}
          </div>
        )}
        <div className="buttons">
          <button type="button" disabled={busy} onClick={onTest}>Test</button>
          <button type="button" className="main" disabled={busy} onClick={onSubmit}>Submit</button>
        </div>
      </div>
    </>
  )
}
