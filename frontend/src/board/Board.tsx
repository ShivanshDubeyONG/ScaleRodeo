import type { KeyboardEvent } from 'react'
import type { ComponentSecond, Design, Rules, Second } from '../api.ts'
import { nodeName, STATES } from '../names.ts'
import { layout, route, USERS } from './layout.ts'

const USERS_BOX = 44
const EDITING = { top: 90, box: 64, gap: 44 }
const REPLAYING = { top: 80, box: 106, gap: 30 }

/** On a phone, a very full board scrolls sideways instead of getting smaller than this. */
const SMALLEST = 0.5

const whole = (n: number) => Math.round(n).toLocaleString('en')

function barClass(component: ComponentSecond) {
  return { IDLE: 'good', BUSY: 'late', STRUGGLING: 'failed', DOWN: 'down' }[component.state]
}

/** The one thing worth knowing about this component beyond its load. */
function detail(now: ComponentSecond) {
  if (now.state === 'DOWN') return ''
  if (now.hitShare !== null) return `had ${Math.round(now.hitShare * 100)}% of it`
  if (now.behindSeconds !== null && now.behindSeconds >= 0.1) return `${now.behindSeconds.toFixed(1)} s behind`
  return now.waiting >= 1 ? `${whole(now.waiting)} waiting` : ''
}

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

export function Board({ design, offered, moment, editing }: Props) {
  const size = moment ? REPLAYING : EDITING
  const { width, height, places, lanes } = layout(design, offered, size)
  const selection = editing?.selection
  const source = selection && 'node' in selection ? selection.node : undefined

  const mark = (id: string) => (id === source ? ' selected' : editing?.targets.includes(id) ? ' target' : '')
  const press = (id: string) =>
    editing && (id !== USERS || editing.onLink) && button(nodeName(design, id), () => editing.onNode(id), id === source)

  const drawn = design.links.map(({ from, to }) => ({
    from,
    to,
    ...route(places.get(from)!, places.get(to)!, from === USERS ? USERS_BOX : size.box, width, lanes.get(`${from} ${to}`)),
  }))
  const users = places.get(USERS)!
  return (
    <div className="board-frame">
      <svg
        className={editing ? 'board editing' : 'board'}
        style={{ minWidth: width * SMALLEST }}
        viewBox={`0 0 ${width} ${height}`}
        role={editing ? 'group' : 'img'}
        aria-label="Your system, from users to database"
        onClick={editing?.onEmpty}
      >
        {drawn.map(({ from, to, path }) => {
          const target = moment?.components.find((c) => c.id === to)
          const chosen = !!selection && 'from' in selection && selection.from === from && selection.to === to
          const label = `Connection from ${nodeName(design, from)} to ${nodeName(design, to)}`
          return (
            <g
              key={`${from} ${to}`}
              data-link={`${from} ${to}`}
              {...(editing?.onLink && button(label, () => editing.onLink!(from, to), chosen))}
            >
              <path className={chosen ? 'pipe-edge selected' : 'pipe-edge'} d={path} />
              <path className="pipe" d={path} />
              {target && target.received > 0 && (
                <path className={target.errors > 0 ? 'traffic trouble' : 'traffic'} d={path} />
              )}
              {editing?.onLink && <path className="reach" d={path} />}
            </g>
          )
        })}

        {/* On top of every line, so a line next to this one cannot take the tap. */}
        {editing?.onLink && drawn.map(({ from, to, middle }) => (
          <circle
            key={`${from} ${to}`}
            data-reach={`${from} ${to}`}
            className="reach-middle"
            cx={middle.x}
            cy={middle.y}
            r={20}
            onClick={(event) => {
              event.stopPropagation()
              editing.onLink!(from, to)
            }}
          />
        ))}

        <g data-node={USERS} {...press(USERS)}>
          <rect className={`users${mark(USERS)}`} x={users.x - 95} y={users.y} width={190} height={USERS_BOX} rx={10} />
          <text className="on-blue name" x={users.x} y={moment ? 23 : 31}>
            {moment ? `Users ${whole(moment.newRequests)}/s` : 'Users'}
          </text>
          <text className="on-blue small" x={users.x} y={40}>
            {moment && moment.retries >= 1 ? `+ ${whole(moment.retries)} trying again` : ''}
          </text>
        </g>

        {design.nodes.map((node) => {
          const { x, y, width: box } = places.get(node.id)!
          const now = moment?.components.find((c) => c.id === node.id)
          const spec = offered.find((c) => c.type === node.type)
          const inner = box - 20
          return (
            <g key={node.id} data-node={node.id} data-state={now?.state} {...press(node.id)}>
              <rect
                className={`node ${now ? barClass(now) : ''}${mark(node.id)}`}
                x={x - box / 2}
                y={y}
                width={box}
                height={size.box}
                rx={12}
              />
              <text className={box < 110 ? 'name tight' : 'name'} x={x} y={y + 21}>
                {nodeName(design, node.id)}
              </text>
              {now ? (
                <>
                  <text className="small" x={x} y={y + 36}>
                    {STATES[now.state]}
                  </text>
                  <rect className="track" x={x - inner / 2} y={y + 43} width={inner} height={9} rx={4} />
                  <rect
                    className={`fill ${barClass(now)}`}
                    x={x - inner / 2}
                    y={y + 43}
                    width={now.state === 'DOWN' ? inner : inner * Math.min(1, now.load)}
                    height={9}
                    rx={4}
                  />
                  <text className="small" x={x} y={y + 69}>
                    {now.state === 'DOWN' ? `${whole(now.received)}/s arriving` : `${whole(now.received)} of ${whole(now.capacity)}/s`}
                  </text>
                  <text className="small" x={x} y={y + 84}>
                    {detail(now)}
                  </text>
                  <text className="small bad" x={x} y={y + 99}>
                    {now.errors >= 1 ? `${whole(now.errors)} failed` : ''}
                  </text>
                </>
              ) : (
                spec && (
                  <>
                    <text className="small" x={x} y={y + 39}>
                      {whole(spec.capacity)}/s
                    </text>
                    <text className="small" x={x} y={y + 55}>
                      ${spec.cost}
                    </text>
                  </>
                )
              )}
            </g>
          )
        })}
      </svg>
    </div>
  )
}
