import type { ComponentSecond, Design, Level, Second } from '../api.ts'
import { nodeName, STATES } from '../names.ts'
import { rows } from './rows.ts'

const WIDTH = 360
const BOX = 106
const STEP = 136
const TOP = 80

const whole = (n: number) => Math.round(n).toLocaleString('en')

function barClass(component: ComponentSecond) {
  return { IDLE: 'good', BUSY: 'late', STRUGGLING: 'failed', DOWN: 'down' }[component.state]
}

interface Props {
  design: Design
  offered: Level['offered']
  /** The moment to show. Without one, the board shows what each part can do. */
  moment?: Second
}

export function Board({ design, offered, moment }: Props) {
  const place = new Map<string, { x: number; y: number; width: number }>()
  rows(design).forEach((row, r) => {
    const width = Math.min(190, (WIDTH - 8) / row.length - 8)
    row.forEach((id, i) => {
      place.set(id, { x: (WIDTH * (i + 0.5)) / row.length, y: TOP + r * STEP, width })
    })
  })
  const height = Math.max(...[...place.values()].map((p) => p.y)) + BOX + 12

  return (
    <svg className="board" viewBox={`0 0 ${WIDTH} ${height}`} role="img" aria-label="Your system, from users to database">
      {design.links.map(({ from, to }) => {
        const start = from === 'users' ? { x: WIDTH / 2, y: 50 - BOX } : place.get(from)!
        const end = place.get(to)!
        const target = moment?.components.find((c) => c.id === to)
        const trouble = target && target.errors > 0
        const line = { x1: start.x, y1: start.y + BOX, x2: end.x, y2: end.y }
        return (
          <g key={`${from} ${to}`}>
            <line className="pipe-edge" {...line} />
            <line className="pipe" {...line} />
            {target && target.received > 0 && <line className={trouble ? 'traffic trouble' : 'traffic'} {...line} />}
          </g>
        )
      })}

      <g>
        <rect className="users" x={WIDTH / 2 - 95} y={4} width={190} height={46} rx={10} />
        <text className="on-blue name" x={WIDTH / 2} y={24}>
          {moment ? `Users ${whole(moment.newRequests)}/s` : 'Users'}
        </text>
        <text className="on-blue small" x={WIDTH / 2} y={41}>
          {moment && moment.retries >= 1 ? `+ ${whole(moment.retries)} trying again` : ''}
        </text>
      </g>

      {design.nodes.map((node) => {
        const { x, y, width } = place.get(node.id)!
        const now = moment?.components.find((c) => c.id === node.id)
        const spec = offered.find((c) => c.type === node.type)
        const inner = width - 20
        return (
          <g key={node.id} data-node={node.id} data-state={now?.state}>
            <rect className={`node ${now ? barClass(now) : ''}`} x={x - width / 2} y={y} width={width} height={BOX} rx={12} />
            <text className="name" x={x} y={y + 21}>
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
                  {now.waiting >= 1 ? `${whole(now.waiting)} waiting` : ''}
                </text>
                <text className="small bad" x={x} y={y + 99}>
                  {now.errors >= 1 ? `${whole(now.errors)} failed` : ''}
                </text>
              </>
            ) : (
              spec && (
                <>
                  <text className="small" x={x} y={y + 52}>
                    Handles {whole(spec.capacity)}/s
                  </text>
                  <text className="small" x={x} y={y + 72}>
                    ${spec.cost}
                  </text>
                </>
              )
            )}
          </g>
        )
      })}
    </svg>
  )
}
