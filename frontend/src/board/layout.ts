import type { Design, Rules } from '../api.ts'
import { nodeName } from '../names.ts'

export const USERS = 'users'

export interface Point {
  x: number
  y: number
}

/** Sizes in real pixels. Boards never shrink below the smallest one, so names stay readable, and scroll instead. */
export interface Size {
  art: number
  label: number
  labelHeight: number
  foot: [number, number]
  /** Least room between neighbours, side by side and from one step to the next. */
  beside: number
  step: number
  /** Outline and inside of a pipe. */
  pipe: [number, number]
  /** The same for pipes that run next to each other, and the room each of those takes. */
  thin: [number, number]
  track: number
}

const SMALL: Size = { art: 72, label: 12, labelHeight: 25, foot: [38, 16], beside: 100, step: 112, pipe: [24, 16], thin: [15, 9], track: 18 }
const MEDIUM: Size = { art: 88, label: 13, labelHeight: 29, foot: [45, 20], beside: 116, step: 134, pipe: [26, 18], thin: [15, 9], track: 18 }
const LARGE: Size = { art: 124, label: 16, labelHeight: 36, foot: [66, 28], beside: 176, step: 200, pipe: [32, 23], thin: [22, 14], track: 26 }
const FITS_MORE = 46

export interface Layout {
  width: number
  height: number
  /** Traffic flows from left to right on a wide board, and from top to bottom on a tall one. */
  wide: boolean
  size: Size
  pipe: [number, number]
  /** Where each component stands. */
  places: Map<string, Point>
  gate: Point
  route: (from: string, to: string) => Point[]
}

/** Room for a name on its white plate. */
export const plateWidth = (name: string, size: Size) => Math.max(size.art * 0.94, name.length * size.label * 0.565 + 16)

export const nodeNumber = (id: string) => Number(id.match(/\d+$/)?.[0] ?? 1)

/** What a component of this type can reach, by the rules. */
const reaches = (offered: Rules['offered'], entry: string[], type: string) =>
  type === USERS ? entry : offered.find((c) => c.type === type)?.connectsTo ?? []

/** One step for each move that traffic can make. It depends on the parts and not on the lines, so connecting never moves them. */
function steps(design: Design, offered: Rules['offered']): string[][] {
  const depth = new Map(offered.map((c) => [c.type, 0]))
  for (let pass = 0; pass < offered.length; pass++) {
    for (const from of offered) {
      for (const to of from.connectsTo) if (depth.has(to)) depth.set(to, Math.max(depth.get(to)!, depth.get(from.type)! + 1))
    }
  }
  const rows: string[][] = []
  for (const { type } of offered) {
    const same = design.nodes.filter((n) => n.type === type).sort((a, b) => nodeNumber(a.id) - nodeNumber(b.id))
    if (same.length) (rows[depth.get(type)!] ??= []).push(...same.map((n) => n.id))
  }
  return rows.filter(Boolean)
}

export function layout(design: Design, offered: Rules['offered'], frame: { width: number; height: number }): Layout {
  const wide = frame.width > frame.height * 1.15 && frame.width > 560
  const choices = wide ? [LARGE, MEDIUM, SMALL] : [MEDIUM, SMALL]
  const all = choices.map((size) => arrange(design, offered, frame, wide, size))
  return all.find((l) => l.width <= frame.width && l.height <= frame.height) ?? all.at(-1)!
}

/**
 * Works in two directions: "along" the traffic and "across" it. Along is down on a tall board and right on a wide one,
 * so both use the same rules.
 */
function arrange(design: Design, offered: Rules['offered'], frame: { width: number; height: number }, wide: boolean, size: Size): Layout {
  const { track } = size
  const plate = Math.max(0, ...design.nodes.map((n) => plateWidth(nodeName(design, n.id), size)))
  const rows = steps(design, offered)
  const rowOf = new Map([[USERS, -1], ...rows.flatMap((row, r) => row.map((id) => [id, r] as [string, number]))])
  const typeOf = (id: string) => design.nodes.find((n) => n.id === id)?.type ?? USERS
  const count = (row: number) => (row < 0 ? 1 : rows[row]?.length ?? 0)
  const mayReach = (from: string, row: number) =>
    row >= 0 && row < rows.length && rows[row].some((to) => reaches(offered, [], typeOf(from)).includes(typeOf(to)))

  // A line that passes over a step runs along the side, in a lane that belongs to where it starts.
  const usersSkip = design.links.some((l) => l.from === USERS && rowOf.get(l.to)! > 0)
  const skippers = [
    ...(usersSkip ? [USERS] : []),
    ...design.nodes.map((n) => n.id).filter((id) => rows.some((_, r) => r > rowOf.get(id)! + 1 && mayReach(id, r))),
  ].sort((a, b) => rowOf.get(a)! - rowOf.get(b)! || rows[rowOf.get(a)!].indexOf(a) - rows[rowOf.get(b)!].indexOf(b))
  const lanes = new Map(skippers.map((id, i) => {
    const row = rows[rowOf.get(id)!]
    const first = row && row.length > 1 ? row.indexOf(id) < row.length / 2 : i % 2 === 1
    return [id, { first, order: 0 }]
  }))
  const laneCount = { first: 0, last: 0 }
  lanes.forEach((lane) => (lane.order = laneCount[lane.first ? 'first' : 'last']++))

  // Lines that turn between two steps get a track there, one for each start. Lines that all end at one component share theirs.
  // On a tall board, a step with one component needs none.
  const direct = (row: number) => !wide && count(row) === 1
  const trackOf = (id: string, next: number) => (count(next) === 1 && rowOf.get(id) === next - 1 ? 'shared' : id)
  const tracks = rows.concat([[]]).map((_, gap) => {
    const row = gap - 1
    const next = gap
    const used: string[] = []
    if (next >= rows.length) return used
    for (const id of row < 0 ? [USERS] : rows[row]) {
      const turns = row < 0 ? wide && count(next) > 1 : mayReach(id, next) && !direct(next)
      if (!direct(row) && turns && !used.includes(trackOf(id, next))) used.push(trackOf(id, next))
      if (!direct(row) && lanes.has(id) && !used.includes(id)) used.push(id)
    }
    if (!direct(next)) skippers.filter((id) => rowOf.get(id)! < row && (id === USERS || mayReach(id, next))).forEach((id) => used.push(`lane ${id}`))
    return used
  })
  const busiest = Math.max(0, ...tracks.map((t) => t.length))
  const pipe = busiest > 1 || lanes.size > 1 ? size.thin : size.pipe
  const laneRoom = (n: number) => (n ? 10 + track * n : 0)

  // Along the traffic.
  const body = wide ? size.foot[0] * 2 + 20 : size.art + size.labelHeight
  const least = tracks.slice(1, rows.length).map((t) => Math.max(size.step, wide ? plate + 14 : 0, body + 16 + (t.length > 1 || (wide && t.length) ? track * t.length : 0)))
  const before = wide ? (size === LARGE ? 290 : 224) : 72 + size.art * 0.875 + (tracks[0]?.length ?? 0) * track * (count(0) > 1 && !direct(-1) ? 1 : 0)
  const after = wide ? (size === LARGE ? 150 : 100) : size.art * 0.125 + size.labelHeight + 32
  const need = before + least.reduce((a, b) => a + b, 0) + after
  const alongFrame = wide ? frame.width : frame.height
  const spare = Math.max(0, alongFrame - need)
  const stretch = least.length ? Math.min(FITS_MORE, spare / least.length) : 0
  const start = before + (wide ? 0 : Math.min(30, (spare - stretch * least.length) / 2))
  const along = [start]
  least.forEach((pitch) => along.push(along.at(-1)! + pitch + stretch))
  const alongTotal = Math.max(alongFrame, need)

  // Across it.
  const beside = wide ? size.art + size.labelHeight + 14 : Math.max(size.beside, plate + 6)
  const [edgeFirst, edgeLast] = wide ? [26, 50] : [laneCount.first && 12, laneCount.last && 12]
  const [roomFirst, roomLast] = [edgeFirst + laneRoom(laneCount.first), edgeLast + laneRoom(laneCount.last)]
  const widest = Math.max(1, ...rows.map((row) => row.length))
  const acrossTotal = Math.max(wide ? frame.height : frame.width, roomFirst + roomLast + widest * beside)
  const inner = acrossTotal - roomFirst - roomLast
  // On a wide board a component is taller above its feet than below.
  const shift = wide ? size.art * 0.375 - size.labelHeight / 2 + 7 : 0
  const across = (i: number, n: number) => roomFirst + (inner * (i + 0.5)) / n + shift

  const spot = new Map<string, { along: number; across: number }>()
  spot.set(USERS, { along: wide ? 97 : 32, across: across(0, 1) })
  rows.forEach((row, r) => row.forEach((id, i) => spot.set(id, { along: along[r], across: across(i, row.length) })))

  const trackAt = (gap: number, key: string) => {
    const used = tracks[gap]
    const [from, to] = gap === 0 ? [spot.get(USERS)!.along, along[0]] : [along[gap - 1], along[gap]]
    const middle = wide ? (from + to) / 2 : to - size.art * 0.875 - (to - from - body) / 2
    return middle + track * (used.indexOf(key) - (used.length - 1) / 2)
  }
  const laneAt = ({ first, order }: { first: boolean; order: number }) =>
    first ? edgeFirst + 14 + track * order : acrossTotal - edgeLast - 14 - track * order

  const point = (a: number, c: number): Point => (wide ? { x: a, y: c } : { x: c, y: a })

  function route(from: string, to: string): Point[] {
    const [a, b] = [spot.get(from)!, spot.get(to)!]
    const [rowA, rowB] = [rowOf.get(from)!, rowOf.get(to)!]
    const ends = (...middle: [number, number][]) => [point(a.along, a.across), ...middle.map(([m, c]) => point(m, c)), point(b.along, b.across)]
    if (rowB - rowA === 1) {
      if (Math.abs(a.across - b.across) < 1) return ends()
      if (direct(rowA)) return ends([a.along, b.across])
      if (direct(rowB)) return ends([b.along, a.across])
      const turn = trackAt(rowB, trackOf(from, rowB))
      return ends([turn, a.across], [turn, b.across])
    }
    const lane = laneAt(lanes.get(from)!)
    const out = direct(rowA) ? a.along : trackAt(rowA + 1, from)
    const back = direct(rowB) ? b.along : trackAt(rowB, `lane ${from}`)
    return ends([out, a.across], [out, lane], [back, lane], [back, b.across])
  }

  return {
    width: wide ? alongTotal : acrossTotal,
    height: wide ? acrossTotal : alongTotal,
    wide,
    size,
    pipe,
    places: new Map(design.nodes.map((n) => [n.id, point(spot.get(n.id)!.along, spot.get(n.id)!.across)])),
    gate: point(spot.get(USERS)!.along, spot.get(USERS)!.across),
    route,
  }
}

/** For each line, the place to tap it: as far as possible from the other lines, and not behind a component. */
export function tapPoints(lines: Point[][], blocked: (p: Point) => boolean): Point[] {
  const dots = lines.map((line) =>
    line.slice(1).flatMap((to, i) => {
      const from = line[i]
      const pieces = Math.max(1, Math.round(Math.hypot(to.x - from.x, to.y - from.y) / 9))
      return Array.from({ length: pieces }, (_, k) => ({ x: from.x + ((to.x - from.x) * (k + 0.5)) / pieces, y: from.y + ((to.y - from.y) * (k + 0.5)) / pieces }))
    }),
  )
  return dots.map((own, i) => {
    const others = dots.flatMap((d, j) => (j === i ? [] : d))
    const free = own.filter((p) => !blocked(p))
    let best = own[Math.floor(own.length / 2)]
    let score = -1
    ;(free.length ? free : own).forEach((p) => {
      const room = Math.min(44, ...others.map((o) => Math.hypot(o.x - p.x, o.y - p.y)))
      if (room > score + 0.5) [best, score] = [p, room]
    })
    return best
  })
}
