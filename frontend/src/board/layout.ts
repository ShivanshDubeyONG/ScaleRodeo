import type { Design, Level } from '../api.ts'

export interface Place {
  x: number
  y: number
  width: number
  row: number
}

export const USERS = 'users'
const EDGE = 20

export const nodeNumber = (id: string) => Number(id.match(/\d+$/)?.[0] ?? 1)

/**
 * One row per component type, in the order traffic can reach them. Rows depend on what is on the board and not on how
 * it is connected, so connecting things never moves them.
 */
export function layout(design: Design, offered: Level['offered'], size: { top: number; box: number; gap: number }) {
  const depth = new Map(offered.map((c) => [c.type, 0]))
  for (let pass = 0; pass < offered.length; pass++) {
    for (const from of offered) {
      for (const to of from.connectsTo) depth.set(to, Math.max(depth.get(to) ?? 0, depth.get(from.type)! + 1))
    }
  }
  const rows: string[][] = []
  for (const node of design.nodes) (rows[depth.get(node.type) ?? 0] ??= []).push(node.id)
  const used = rows.filter(Boolean)

  // Up to 3 fit side by side at full size. More than that and the whole board shrinks to fit.
  const width = Math.max(360, ...used.map((row) => row.length * 107 + 2 * EDGE))
  const places = new Map<string, Place>([[USERS, { x: width / 2, y: 4, width: 190, row: -1 }]])
  used.forEach((row, r) => {
    const slot = (width - 2 * EDGE) / row.length
    row.sort((a, b) => nodeNumber(a) - nodeNumber(b))
    row.forEach((id, i) => {
      places.set(id, {
        x: EDGE + slot * (i + 0.5),
        y: size.top + r * (size.box + size.gap),
        width: Math.min(190, slot - 7),
        row: r,
      })
    })
  })
  return { width, height: size.top + used.length * (size.box + size.gap) - (used.length ? size.gap : 0) + 10, places }
}

/** The line from one place to another. One that skips a row goes around the side, not behind the boxes between. */
export function route(from: Place, to: Place, fromHeight: number) {
  const bottom = from.y + fromHeight
  if (to.row - from.row <= 1) {
    return { path: `M${from.x} ${bottom}L${to.x} ${to.y}`, middle: { x: (from.x + to.x) / 2, y: (bottom + to.y) / 2 } }
  }
  const side = 11
  const above = to.y - 20
  return {
    path: `M${from.x - from.width / 2} ${from.y + fromHeight / 2}H${side}V${above}H${to.x}V${to.y}`,
    middle: { x: side + 8, y: (from.y + fromHeight / 2 + above) / 2 },
  }
}
