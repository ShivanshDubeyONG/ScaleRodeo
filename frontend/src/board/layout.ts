import type { Design, Rules } from '../api.ts'

export interface Place {
  x: number
  y: number
  width: number
  row: number
}

export const USERS = 'users'
const EDGE = 20
const LANE = 18

type Lane = { side: 'left' | 'right'; lane: number }
type Lanes = Map<string, Lane>

export const nodeNumber = (id: string) => Number(id.match(/\d+$/)?.[0] ?? 1)

/**
 * One row per step that traffic can take, so types that are asked by the same one share a row. Rows depend on what is on the board and not on how
 * it is connected, so connecting things never moves them.
 */
export function layout(design: Design, offered: Rules['offered'], size: { top: number; box: number; gap: number }) {
  const depth = new Map(offered.map((c) => [c.type, 0]))
  for (let pass = 0; pass < offered.length; pass++) {
    for (const from of offered) {
      for (const to of from.connectsTo) depth.set(to, Math.max(depth.get(to) ?? 0, depth.get(from.type)! + 1))
    }
  }
  const rows: string[][] = []
  for (const { type } of offered) {
    const same = design.nodes.filter((n) => n.type === type).sort((a, b) => nodeNumber(a.id) - nodeNumber(b.id))
    if (same.length) (rows[depth.get(type)!] ??= []).push(...same.map((n) => n.id))
  }
  const used = rows.filter(Boolean)

  // Up to 3 fit side by side at full size. More than that and the whole board shrinks to fit.
  const inner = Math.max(320, ...used.map((row) => row.length * 107))
  const places = new Map<string, Place>([[USERS, { x: inner / 2, y: 4, width: 190, row: -1 }]])
  used.forEach((row, r) => {
    const slot = inner / row.length
    row.forEach((id, i) => {
      places.set(id, { x: slot * (i + 0.5), y: size.top + r * (size.box + size.gap), width: Math.min(190, slot - 7), row: r })
    })
  })

  // Every connection that could skip a row gets its own lane at the side. Users only ever have one connection.
  const lanes: Lanes = new Map()
  const count = { left: 0, right: 0 }
  for (const from of design.nodes) {
    for (const to of design.nodes) {
      const skips = places.get(to.id)!.row - places.get(from.id)!.row > 1
      if (skips && offered.find((c) => c.type === from.type)?.connectsTo.includes(to.type)) {
        const side = places.get(to.id)!.x > places.get(from.id)!.x + 1 ? 'right' : 'left'
        lanes.set(`${from.id} ${to.id}`, { side, lane: count[side]++ })
      }
    }
  }
  const edge = EDGE + LANE * Math.max(0, count.left - 1, count.right - 1)
  places.forEach((place) => (place.x += edge))
  const width = inner + 2 * edge
  const height = size.top + used.length * (size.box + size.gap) - (used.length ? size.gap : 0) + 10
  return { width, height, places, lanes }
}

/** The line from one place to another. One that skips a row goes around the side, not behind the boxes between. */
export function route(from: Place, to: Place, fromHeight: number, boardWidth: number, own?: Lane) {
  const bottom = from.y + fromHeight
  if (to.row - from.row <= 1) {
    return { path: `M${from.x} ${bottom}L${to.x} ${to.y}`, middle: { x: (from.x + to.x) / 2, y: (bottom + to.y) / 2 } }
  }
  const { side, lane } = own ?? { side: 'left', lane: 0 }
  const inward = side === 'left' ? 1 : -1
  const x = (side === 'left' ? 0 : boardWidth) + inward * (11 + LANE * lane)
  const start = from.y + fromHeight / 2
  const above = to.y - 20
  return {
    path: `M${from.x - (inward * from.width) / 2} ${start}H${x}V${above}H${to.x}V${to.y}`,
    // Lanes are close together, so the places to tap sit at different heights.
    middle: { x: x + inward * 8, y: start + (above - start) * [0.5, 0.8, 0.2][lane % 3] },
  }
}
