const INK = '#10264A'

export function Tree({ x, y, size = 0.8 }: { x: number; y: number; size?: number }) {
  return (
    <g transform={`translate(${x} ${y}) scale(${size})`} stroke={INK} strokeWidth={3} strokeLinejoin="round">
      <rect x={-4} y={6} width={8} height={14} rx={2} fill="#A8622C" />
      <circle cy={-6} r={16} fill="#35A83E" />
      <path d="M-10 -10 A11 11 0 0 1 2 -18" fill="none" stroke="#9BE86A" strokeWidth={4} strokeLinecap="round" />
    </g>
  )
}

function House({ x, y, size = 1, roof = '#FF6B4A' }: { x: number; y: number; size?: number; roof?: string }) {
  return (
    <g transform={`translate(${x} ${y}) scale(${size})`} stroke={INK} strokeWidth={3} strokeLinejoin="round">
      <rect x={-16} y={-8} width={32} height={26} rx={3} fill="#FFF6DF" />
      <path d="M-22 -6 L0 -26 L22 -6Z" fill={roof} />
      <rect x={-5} y={4} width={10} height={14} rx={2} fill="#3C7BE8" />
    </g>
  )
}

/** The island everything stands on. It fills the frame, or the whole board when that is bigger. */
export function Island({ width: w, height: h, wide }: { width: number; height: number; wide: boolean }) {
  const small = !wide && w < 360
  const edge = wide ? 20 : small ? 4 : 10
  const top = wide ? 20 : 14
  const grass = wide ? 40 : small ? 13 : 24
  const round = wide ? 60 : 46
  const land = { x: edge, width: w - 2 * edge, height: h - top - (wide ? 36 : 26) }
  const sand = { x: edge + grass, y: top + (wide ? 38 : 32), width: w - 2 * (edge + grass), height: land.height - (wide ? 84 : 58) }
  const cell = wide ? 74 : 54
  const lines = (from: number, length: number) => {
    const n = Math.max(2, Math.round(length / cell))
    return Array.from({ length: n - 1 }, (_, i) => from + (length * (i + 1)) / n)
  }
  const waves = [[14, 40], [w - 40, 24], [4, h * 0.54], [w - 28, h * 0.61], [w * 0.2, h - 12], [w * 0.62, h - 10], ...(wide ? [[w * 0.3, 12], [w * 0.7, 10]] : [])]
  return (
    <g>
      <rect width={w} height={h} fill="#3DB4F2" />
      <g fill="none" stroke="#A9E2FF" strokeWidth={4} strokeLinecap="round">
        {waves.map(([x, y], i) => <path key={i} d={`M${x} ${y} q7 -7 14 0 t14 0`} />)}
      </g>
      <rect {...land} y={top + (wide ? 16 : 12)} rx={round} fill="#B8733A" stroke={INK} strokeWidth={4} />
      <rect {...land} y={top} rx={round} fill="#7FD648" stroke={INK} strokeWidth={4} />
      <rect {...sand} y={sand.y + 6} rx={wide ? 44 : 34} fill="#E2BF78" />
      <rect {...sand} rx={wide ? 44 : 34} fill="#F7E2AE" />
      <g stroke="#EBCF92" strokeWidth={3}>
        {lines(sand.y, sand.height).map((y, i, all) => {
          const inset = i === 0 || i === all.length - 1 ? 10 : 0
          return <path key={y} d={`M${sand.x + inset} ${y} H${sand.x + sand.width - inset}`} />
        })}
        {lines(sand.x, sand.width).map((x) => <path key={x} d={`M${x} ${sand.y + 2} V${sand.y + sand.height - 2}`} />)}
      </g>
      {wide ? (
        <>
          <Tree x={62} y={110} size={1.1} />
          <Tree x={w - 56} y={96} size={1.1} />
          <Tree x={w * 0.39} y={40} size={0.9} />
          <Tree x={w * 0.52} y={h - 62} size={1} />
          <Tree x={w - 50} y={h * 0.66} size={1} />
          <House x={96} y={h - 84} size={1.3} />
          <House x={w - 90} y={h - 74} size={1.2} roof="#FFD02E" />
        </>
      ) : (
        <>
          <Tree x={edge + (small ? 18 : 30)} y={64} />
          <Tree x={w - edge - (small ? 16 : 28)} y={60} />
          <Tree x={edge + 14} y={h * 0.37} size={0.75} />
          <Tree x={w - edge - 14} y={h * 0.4} size={0.75} />
          <House x={edge + 28} y={h - 54} size={small ? 0.8 : 1} />
          <Tree x={edge + 56} y={h - 40} size={0.7} />
          <Tree x={w - edge - 18} y={h - 52} />
        </>
      )}
    </g>
  )
}

/** Where traffic comes in: an arch at the top of a tall board, a house at the left of a wide one. */
export function Gate({ x, y, wide, className }: { x: number; y: number; wide: boolean; className: string }) {
  return (
    <g className={className} stroke={INK} strokeWidth={4} strokeLinejoin="round">
      {wide ? (
        <>
          <path d={`M${x - 53} ${y - 62} h106 v124 h-106Z`} fill="#2F8CFF" />
          <path d={`M${x - 61} ${y - 58} l61 -38 l61 38Z`} fill="#1768E0" />
        </>
      ) : (
        <path d={`M${x - 69} 64 V22 Q${x} -6 ${x + 69} 22 V64 h-26 V46 h-86 V64Z`} fill="#2F8CFF" />
      )}
    </g>
  )
}

export function Hills() {
  return (
    <svg className="hills" viewBox="0 0 264 120" preserveAspectRatio="none" aria-hidden="true">
      <path d="M0 58 Q66 22 140 52 T264 42 V120 H0Z" fill="#8EDC4E" />
      <path d="M0 94 Q132 72 264 94 V120 H0Z" fill="#62BB35" />
    </svg>
  )
}
