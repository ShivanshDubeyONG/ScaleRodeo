import { type KeyboardEvent, useEffect, useLayoutEffect, useMemo, useRef, useState } from 'react'
import type { ComponentSecond, Design, Rules, Second, State } from '../api.ts'
import { nodeName, STATES, whole } from '../names.ts'
import { Character } from './characters.tsx'
import { layout, plateWidth, type Point, tapPoints, USERS } from './layout.ts'
import { Gate, Island } from './Scenery.tsx'

export type Selection = { node: string } | { from: string; to: string } | null

/** What tapping does. */
export interface Editing {
  selection: Selection
  /** Components that glow, because tapping one finishes the connection. */
  targets: string[]
  onNode: (id: string) => void
  /** Left out in a replay, where only components can be picked. */
  onLink?: (from: string, to: string) => void
  onEmpty: () => void
}

interface Props {
  design: Design
  offered: Rules['offered']
  /** The moment of a replay to show. */
  moment?: Second
  /** What a component shows about itself in a replay. */
  badge?: (component: ComponentSecond) => { text: string; bad: boolean } | undefined
  editing?: Editing
}

/** Makes a shape work as a button for taps, clicks and the keyboard. */
function button(label: string, press: () => void, pressed: boolean) {
  return {
    role: 'button',
    tabIndex: 0,
    'aria-label': label,
    'aria-pressed': pressed,
    onClick: (event: { stopPropagation: () => void }) => {
      event.stopPropagation()
      press()
    },
    onKeyDown: (event: KeyboardEvent) => {
      if (event.key !== 'Enter' && event.key !== ' ') return
      event.preventDefault()
      press()
    },
  }
}

const BAR: Record<State, string> = { IDLE: 'good', BUSY: 'late', STRUGGLING: 'failed', DOWN: 'down' }

/** Fills its frame. A board that needs more room than that scrolls inside it. */
export function Board({ design, offered, moment, badge, editing }: Props) {
  const frame = useRef<HTMLDivElement>(null)
  const [room, setRoom] = useState<{ width: number; height: number }>()

  useLayoutEffect(() => {
    const element = frame.current!
    const measure = () => element.clientWidth && setRoom({ width: element.clientWidth, height: element.clientHeight })
    measure()
    const watcher = new ResizeObserver(measure)
    watcher.observe(element)
    return () => watcher.disconnect()
  }, [])

  // A board wider than its frame starts in the middle, where traffic comes in. One that splits records starts at its databases.
  const mounted = !!room
  const split = !!moment?.components.some((c) => c.shard)
  useLayoutEffect(() => {
    const element = frame.current!
    if (element.clientWidth < 700) element.scrollLeft = (element.scrollWidth - element.clientWidth) / 2
    if (split) element.scrollTop = element.scrollHeight
  }, [mounted, split])

  // A new component may land outside the frame.
  const before = useRef(design.nodes.length)
  useEffect(() => {
    if (design.nodes.length > before.current) {
      frame.current!.querySelector(`[data-node="${design.nodes.at(-1)!.id}"]`)?.scrollIntoView({ block: 'nearest', inline: 'nearest' })
    }
    before.current = design.nodes.length
  }, [design])

  // On a small screen the trouble may be out of sight. Go there when it starts, unless some of it can be seen already.
  const trouble = moment?.components.filter((c) => c.state === 'STRUGGLING' || c.state === 'DOWN').map((c) => c.id).join(' ')
  useEffect(() => {
    if (!trouble) return
    const box = frame.current!.getBoundingClientRect()
    const nodes = trouble.split(' ').map((id) => frame.current!.querySelector(`[data-node="${id}"]`))
    const seen = nodes.some((node) => {
      const at = node?.getBoundingClientRect()
      return at && at.top >= box.top - 20 && at.bottom <= box.bottom + 4 && at.left >= box.left - 20 && at.right <= box.right + 20
    })
    if (!seen) nodes[0]?.scrollIntoView({ block: 'nearest', inline: 'nearest' })
  }, [trouble])

  return (
    <div className="board-frame" ref={frame}>
      {room && <Drawing design={design} offered={offered} moment={moment} badge={badge} editing={editing} room={room} />}
    </div>
  )
}

function Drawing({ design, offered, moment, badge, editing, room }: Props & { room: { width: number; height: number } }) {
  const map = useMemo(() => layout(design, offered, room), [design, offered, room])
  const { size, places, gate, wide, pipe: [edge, inside] } = map
  const [above, below] = [size.art * 0.875, size.art * 0.125]

  const lines = useMemo(() => {
    const points = design.links.map((l) => map.route(l.from, l.to))
    const hidden = (p: Point) =>
      [...places.values()].some((at) => Math.abs(p.x - at.x) < size.beside * 0.4 && p.y > at.y - above && p.y < at.y + below + size.labelHeight)
      || (wide ? p.x < gate.x + 60 : p.y < 66)
    const taps = tapPoints(points, hidden)
    return design.links.map((link, i) => ({
      ...link,
      path: `M${points[i].map((p) => `${p.x} ${p.y}`).join('L')}`,
      tap: taps[i],
      reach: Math.min(24, ...taps.map((t, j) => (j === i ? 24 : Math.hypot(t.x - taps[i].x, t.y - taps[i].y) / 2))),
    }))
  }, [design, map, places, size, above, below, wide, gate])

  const selection = editing?.selection
  const source = selection && 'node' in selection ? selection.node : undefined
  const now = (id: string) => moment?.components.find((c) => c.id === id)
  const chosen = (l: { from: string; to: string }) => !!selection && 'from' in selection && selection.from === l.from && selection.to === l.to
  // Pipes from the selected component light up, so it is clear what it already connects to.
  const lit = (l: { from: string; to: string }) => (chosen(l) ? ' chosen' : l.from === source ? ' lit' : '')
  const press = (id: string, label: string) =>
    editing && (id !== USERS || editing.onLink) && button(label, () => editing.onNode(id), id === source)

  return (
    <svg
      className={editing ? 'board editing' : 'board'}
      width={map.width}
      height={map.height}
      viewBox={`0 0 ${map.width} ${map.height}`}
      role={editing ? 'group' : 'img'}
      aria-label="Your system, from users to database"
      onClick={editing?.onEmpty}
    >
      <Island width={map.width} height={map.height} wide={wide} />

      {/* All outlines first, so pipes that meet run into each other. */}
      {lines.map((l) => <path key={`${l.from} ${l.to}`} className={`pipe-edge${lit(l)}`} d={l.path} strokeWidth={edge} />)}
      {lines.map((l) => <path key={`${l.from} ${l.to}`} className={`pipe${moment ? ' open' : ''}${lit(l)}`} d={l.path} strokeWidth={inside} />)}
      {lines.map((l) => {
        const target = now(l.to)
        if (!target || target.received <= 0 || now(l.from)?.state === 'DOWN') return null
        const trouble = target.errors > 0 || target.state === 'STRUGGLING' || target.state === 'DOWN'
        return <path key={`${l.from} ${l.to}`} className={trouble ? 'dots trouble' : 'dots'} d={l.path} strokeWidth={inside * 0.62} />
      })}
      {editing?.onLink && lines.map((l) => (
        <g
          key={`${l.from} ${l.to}`}
          data-link={`${l.from} ${l.to}`}
          {...button(`Connection from ${nodeName(design, l.from)} to ${nodeName(design, l.to)}`, () => editing.onLink!(l.from, l.to), chosen(l))}
        >
          <path className="reach" d={l.path} strokeWidth={edge + 4} />
        </g>
      ))}
      {/* Above all the lines, so each line keeps one spot that is only its own. */}
      {editing?.onLink && lines.map((l) => (
        <circle
          key={`${l.from} ${l.to}`}
          data-reach={`${l.from} ${l.to}`}
          className="reach-middle"
          cx={l.tap.x}
          cy={l.tap.y}
          r={l.reach}
          onClick={(event) => {
            event.stopPropagation()
            editing.onLink!(l.from, l.to)
          }}
        />
      ))}

      <g data-node={USERS} {...press(USERS, 'Users')}>
        <Gate x={gate.x} y={gate.y} wide={wide} className={source === USERS ? 'users selected' : 'users'} />
        <text className="gate" x={gate.x} y={wide ? gate.y - (moment ? 8 : -6) : moment?.retries! >= 1 ? 22 : 30} fontSize={wide ? 17 : 14}>
          {wide || !moment ? 'Users' : `Users ${whole(moment.newRequests)}/s`}
        </text>
        {moment && wide && <text className="gate" x={gate.x} y={gate.y + 15} fontSize={17}>{whole(moment.newRequests)}/s</text>}
        {moment && moment.retries >= 1 && (
          <text className="gate again" x={gate.x} y={wide ? gate.y + 38 : 38} fontSize={12}>+{whole(moment.retries)} again</text>
        )}
      </g>

      {design.nodes.length === 0 && <Slot x={wide ? 290 : map.width / 2} y={wide ? gate.y : 150} />}

      {design.nodes.map((node) => {
        const { x, y } = places.get(node.id)!
        const second = now(node.id)
        const state = second?.state ?? 'IDLE'
        const name = nodeName(design, node.id)
        const label = second ? `${name}, ${STATES[state]}` : name
        const width = plateWidth(name, size)
        const [rx, ry] = size.foot
        const mark = node.id === source ? ' selected' : editing?.targets.includes(node.id) ? ' target' : ''
        const bar = size.label * 0.55
        const labelY = y + below
        const note = second && badge?.(second)
        const noteWidth = note ? note.text.length * size.label * 0.56 + 14 : 0
        return (
          <g key={node.id} data-node={node.id} data-state={second?.state} className={`node${mark}`} {...press(node.id, label)}>
            <rect className="touch" x={x - Math.max(44, width / 2)} y={y - above} width={Math.max(88, width)} height={above + below + size.labelHeight} />
            <ellipse className="base" cx={x} cy={y + 7} rx={rx} ry={ry + 1} />
            <ellipse className={`stand ${state.toLowerCase()}`} cx={x} cy={y} rx={rx} ry={ry} />
            <Character type={node.type} state={state} size={size.art} x={x - size.art / 2} y={y - above} />
            <rect className="plate" x={x - width / 2} y={labelY} width={width} height={second ? size.labelHeight : size.labelHeight - bar} rx={size.label * 0.7} />
            {second && (
              <>
                <clipPath id={`bar-${node.id}`}>
                  <rect x={x - width / 2 + 1.5} y={labelY} width={width - 3} height={size.labelHeight - 1.5} rx={size.label * 0.6} />
                </clipPath>
                <g clipPath={`url(#bar-${node.id})`}>
                  <rect className="track" x={x - width / 2} y={labelY + size.labelHeight - bar - 2} width={width} height={bar + 2} />
                  <rect
                    className={`fill ${BAR[state]}`}
                    x={x - width / 2}
                    y={labelY + size.labelHeight - bar - 2}
                    width={state === 'DOWN' ? width : width * Math.min(1, second.load)}
                    height={bar + 2}
                  />
                </g>
                <rect className="plate rim" x={x - width / 2} y={labelY} width={width} height={size.labelHeight} rx={size.label * 0.7} />
              </>
            )}
            {note && (
              <g className={note.bad ? 'holds bad' : 'holds'}>
                <rect x={x - noteWidth / 2} y={labelY - size.label * 1.5} width={noteWidth} height={size.label * 1.4} rx={size.label * 0.7} />
                <text x={x} y={labelY - size.label * 0.45} fontSize={size.label}>{note.text}</text>
              </g>
            )}
            <text className="name" x={x} y={labelY + size.label * 1.18} fontSize={size.label}>{name}</text>
          </g>
        )
      })}
    </svg>
  )
}

/** An empty place, to show where building starts. */
function Slot({ x, y }: { x: number; y: number }) {
  return (
    <g className="slot">
      <ellipse cx={x} cy={y} rx={46} ry={22} />
      <path d={`M${x - 11} ${y} h22 M${x} ${y - 11} v22`} />
    </g>
  )
}
