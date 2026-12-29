import { useId, type ReactNode } from 'react'
import type { State } from '../api.ts'

const INK = '#10264A'

export type Family = 'traffic' | 'compute' | 'storage' | 'messaging' | 'protection'

const FAMILIES: Record<string, Family> = {
  cdn: 'traffic',
  'load-balancer': 'traffic',
  sharding: 'traffic',
  'data-service': 'traffic',
  'early-switch': 'traffic',
  'checked-switch': 'traffic',
  'app-server': 'compute',
  worker: 'compute',
  'id-generator': 'compute',
  database: 'storage',
  'nosql-database': 'storage',
  cache: 'storage',
  'big-cache': 'storage',
  'lease-cache': 'storage',
  'read-replica': 'storage',
  'object-storage': 'storage',
  queue: 'messaging',
  'event-stream': 'messaging',
  'rate-limiter': 'protection',
  'api-gateway': 'protection',
  'waiting-room': 'protection',
  'fair-queue': 'protection',
}

export const familyOf = (type: string): Family => FAMILIES[type] ?? 'compute'

/** What a body is painted with. Gear, such as a hat, has its own colours and keeps them until the component is down. */
interface Paint {
  base: string
  shade: string
  feet: string
  light: string
  hand: string
}

const HOT: Paint = { base: '#f27444', shade: '#db5630', feet: '#8e2f1b', light: '#ffb08a', hand: '#ff8f63' }
const OFF: Paint = { base: '#a9b4c8', shade: '#8795ae', feet: '#55617a', light: '#d3dae6', hand: '#c0c9d8' }

const paint = (state: State, own: Paint) => (state === 'DOWN' ? OFF : state === 'STRUGGLING' ? HOT : own)
const gear = (state: State, colour: string, off = OFF.shade) => (state === 'DOWN' ? off : colour)

interface Look {
  /** Middle of the face, how far each eye is from it, and the size of an eye. */
  x?: number
  y: number
  apart: number
  size: [number, number]
}

/** Two eyes that show how it is going. The lids take the colour of the body. */
function Eyes({ state, x = 120, y, apart, size: [rx, ry], lid }: Look & { state: State; lid: string }) {
  const [left, right] = [x - apart, x + apart]
  if (state === 'DOWN') {
    const cross = (cx: number) => `M${cx - 11} ${y - 11} L${cx + 11} ${y + 11} M${cx + 11} ${y - 11} L${cx - 11} ${y + 11}`
    return <path d={`${cross(left)} ${cross(right)}`} fill="none" strokeWidth={9} />
  }
  const pupil = rx * 0.6
  const tired = state === 'STRUGGLING'
  return (
    <>
      {[left, right].map((cx, i) => {
        const inward = i ? -2 : 2
        return (
          <g key={cx}>
            <ellipse cx={cx} cy={y} rx={rx} ry={ry} fill="#FFFFFF" strokeWidth={6} />
            <g stroke="none">
              <circle cx={cx + inward} cy={y + (tired ? 7 : 2)} r={tired ? 6 : pupil} fill={INK} />
              {!tired && <circle cx={cx + inward + 4} cy={y - 3} r={4} fill="#FFFFFF" />}
            </g>
            {tired && <path d={`M${cx - rx} ${y - 1} A${rx} ${ry} 0 0 1 ${cx + rx} ${y - 1}Z`} fill={lid} strokeWidth={6} />}
          </g>
        )
      })}
      {state === 'BUSY' && <path d={`M${left - rx} ${y - ry - 9} L${left + rx - 2} ${y - ry - 1} M${right + rx} ${y - ry - 9} L${right - rx + 2} ${y - ry - 1}`} fill="none" strokeWidth={9} />}
      {tired && <path d={`M${left - rx} ${y - ry + 1} L${left + rx - 4} ${y - ry - 8} M${right + rx} ${y - ry + 1} L${right - rx + 4} ${y - ry - 8}`} fill="none" strokeWidth={9} />}
    </>
  )
}

/** The happy mouth belongs to the character. The others are the same for everyone. */
function Mouth({ state, x = 120, y, children }: { state: State; x?: number; y: number; children: ReactNode }) {
  if (state === 'IDLE') return children
  if (state === 'BUSY') return <path d={`M${x - 14} ${y + 2} H${x + 14}`} fill="none" />
  if (state === 'DOWN') return <path d={`M${x - 14} ${y + 6} Q${x} ${y - 6} ${x + 14} ${y + 6}`} fill="none" />
  return (
    <>
      <path d={`M${x - 15} ${y} Q${x} ${y - 11} ${x + 15} ${y} V${y + 12} Q${x} ${y + 24} ${x - 15} ${y + 12}Z`} fill="#6B1F3C" strokeWidth={5} />
      <path d={`M${x - 8} ${y + 11} Q${x} ${y + 3} ${x + 8} ${y + 11} V${y + 25} Q${x} ${y + 33} ${x - 8} ${y + 25}Z`} fill="#FF8FA8" strokeWidth={4} />
    </>
  )
}

function Sweat({ state, x, y }: { state: State; x: number; y: number }) {
  if (state !== 'BUSY' && state !== 'STRUGGLING') return null
  return <path d={`M${x} ${y} q-11 18 0 22 q11 -4 0 -22Z`} fill="#8FD8FF" strokeWidth={4} />
}

function Smoke({ state }: { state: State }) {
  if (state !== 'STRUGGLING') return null
  return (
    <g className="smoke" strokeWidth={6}>
      <circle cx={84} cy={24} r={16} fill="#8088A8" />
      <circle cx={112} cy={16} r={13} fill="#A5ACC6" />
      <circle cx={152} cy={24} r={18} fill="#8088A8" />
    </g>
  )
}

/** An arm is a thick line with a thinner one on top, so it has an outline. */
function Arm({ d, fill, width = 14 }: { d: string; fill: string; width?: number }) {
  return (
    <>
      <path d={d} fill="none" strokeWidth={width + 13} />
      <path d={d} fill="none" stroke={fill} strokeWidth={width} />
    </>
  )
}

const Feet = ({ fill, xs, width = 32 }: { fill: string; xs: [number, number]; width?: number }) =>
  xs.map((x) => <rect key={x} x={x} y={196} width={width} height={24} rx={9} fill={fill} />)

type Drawing = (props: { state: State }) => ReactNode

const LoadBalancer: Drawing = ({ state }) => {
  const p = paint(state, { base: '#ff9a1f', shade: '#e0740a', feet: '#9c4a06', light: '#ffc061', hand: '#F4F6FF' })
  return (
    <>
      <Smoke state={state} />
      <Arm d="M66 130 Q30 122 26 82" fill={p.shade} />
      <Arm d="M174 130 Q210 122 214 82" fill={p.shade} />
      <Arm d="M64 160 Q34 166 20 156" fill={p.shade} />
      <Arm d="M176 160 Q206 166 220 156" fill={p.shade} />
      <Feet fill={p.feet} xs={[78, 130]} />
      <path d="M58 116 Q58 64 120 64 Q182 64 182 116 V170 Q182 206 120 206 Q58 206 58 170Z" fill={p.base} />
      <path d="M61 160 Q120 192 179 160 V170 Q179 202 120 202 Q61 202 61 170Z" fill={p.shade} stroke="none" />
      <path d="M62 140 L112 198 M178 140 L128 198" stroke="#F4F6FF" strokeWidth={9} />
      <path d="M54 78 Q52 28 120 24 Q188 28 186 78 Q120 58 54 78Z" fill={gear(state, '#2f7bff')} />
      <path d="M50 82 Q120 60 190 82 Q168 98 120 92 Q72 98 50 82Z" fill={gear(state, '#1a4fc0', OFF.feet)} />
      <path d="M108 38 h24 l-4 20 h-16z" fill="#F4F6FF" strokeWidth={5} />
      <Eyes state={state} y={state === 'BUSY' || state === 'STRUGGLING' ? 122 : 118} apart={23} size={[17, 20]} lid={p.shade} />
      <Mouth state={state} y={152}><path d="M104 146 Q120 162 138 144" fill="none" /></Mouth>
      <Sweat state={state} x={172} y={100} />
      <circle cx={26} cy={72} r={17} fill="#F4F6FF" />
      <circle cx={214} cy={72} r={17} fill="#F4F6FF" />
      <circle cx={18} cy={154} r={15} fill="#F4F6FF" />
      <circle cx={222} cy={154} r={15} fill="#F4F6FF" />
    </>
  )
}

/** A globe with wings and flying goggles: it brings files to wherever people are. */
const Cdn: Drawing = ({ state }) => {
  const p = paint(state, { base: '#ff9a1f', shade: '#e0740a', feet: '#9c4a06', light: '#ffc061', hand: '#ffb84f' })
  // It has no hat, so the smoke sits lower.
  const wing = 'M58 112 Q30 78 6 90 Q2 106 16 114 Q4 122 12 136 Q22 144 32 140 Q30 156 44 158 Q56 158 64 146Z'
  return (
    <>
      <g transform="translate(0 28)"><Smoke state={state} /></g>
      <path d={wing} fill="#FFFFFF" />
      <path d={wing} fill="#FFFFFF" transform="translate(240 0) scale(-1 1)" />
      <path d="M20 113 L42 118 M32 139 L48 134 M220 113 L198 118 M208 139 L192 134" fill="none" strokeWidth={5} />
      <Feet fill={p.feet} xs={[78, 130]} />
      <circle cx={120} cy={134} r={72} fill={p.base} />
      <path d="M52 156 Q120 214 188 156 Q176 202 120 202 Q64 202 52 156Z" fill={p.shade} stroke="none" />
      <path d="M120 64 V204 M84 73 Q58 134 84 196 M156 73 Q182 134 156 196 M50 152 H190" fill="none" stroke={p.shade} strokeWidth={5} />
      <path d="M52 156 Q120 178 188 156" fill="none" stroke={p.feet} strokeOpacity={0.35} strokeWidth={5} />
      <path d="M58 98 Q120 66 182 98" fill="none" strokeWidth={22} />
      <path d="M58 98 Q120 66 182 98" fill="none" stroke={gear(state, '#2f62d9')} strokeWidth={9} />
      <circle cx={97} cy={74} r={20} fill={gear(state, '#9BE4FF', OFF.light)} />
      <circle cx={143} cy={74} r={20} fill={gear(state, '#9BE4FF', OFF.light)} />
      <path d="M88 70 q4 -8 12 -8 M134 70 q4 -8 12 -8" fill="none" stroke="#FFFFFF" strokeWidth={5} />
      <Eyes state={state} y={126} apart={23} size={[17, 19]} lid={p.shade} />
      <Mouth state={state} y={158}><path d="M102 154 Q120 178 138 154Z" fill="#6B1F3C" strokeWidth={6} /></Mouth>
      <Sweat state={state} x={176} y={112} />
    </>
  )
}

const AppServer: Drawing = ({ state }) => {
  const p = paint(state, { base: '#4C8DFF', shade: '#2F62D9', feet: '#1C3C8F', light: '#A9CBFF', hand: '#4C8DFF' })
  return (
    <>
      <Smoke state={state} />
      <Arm d="M58 146 Q30 150 34 180" fill={p.shade} />
      <Arm d="M182 146 Q212 136 206 104" fill={p.shade} />
      <path d="M196 100 L214 40" strokeWidth={17} />
      <path d="M196 100 L214 40" stroke="#C7D0EA" strokeWidth={7} />
      <path d="M200 40 Q194 14 214 12 L212 28 L222 32 L232 18 Q242 40 222 48Z" fill="#C7D0EA" />
      <Feet fill={p.feet} xs={[72, 132]} width={36} />
      <rect x={50} y={68} width={140} height={138} rx={28} fill={p.base} />
      <path d="M54 160 H186 V176 Q186 202 162 202 H78 Q54 202 54 176Z" fill={p.shade} stroke="none" />
      <path d="M56 74 Q60 26 120 26 Q180 26 184 74Z" fill={gear(state, '#ffd02e', OFF.light)} />
      <rect x={42} y={68} width={156} height={17} rx={8} fill={gear(state, '#f0a800')} />
      <path d="M120 28 V66" stroke={gear(state, '#fff2b0', '#eef2f8')} strokeWidth={13} />
      <Eyes state={state} y={state === 'BUSY' || state === 'STRUGGLING' ? 126 : 120} apart={26} size={[18, 21]} lid={p.shade} />
      <Mouth state={state} y={158}><path d="M100 150 Q120 174 140 150Z" fill="#6B1F3C" strokeWidth={6} /></Mouth>
      {state !== 'STRUGGLING' && <path d="M84 186 h30 M126 186 h30" stroke={p.light} strokeWidth={8} />}
      <Sweat state={state} x={62} y={98} />
      <circle cx={36} cy={184} r={15} fill={p.hand} />
      <circle cx={204} cy={102} r={15} fill={p.hand} />
    </>
  )
}

/** Overalls, flat cap and a hammer: it takes one job after another from the queue. */
const Worker: Drawing = ({ state }) => {
  const p = paint(state, { base: '#8DBBFF', shade: '#5C93F0', feet: '#152C6B', light: '#CFE2FF', hand: '#8DBBFF' })
  return (
    <>
      <Smoke state={state} />
      <Arm d="M64 142 Q34 132 38 98" fill={p.shade} />
      <Arm d="M176 146 Q206 152 202 182" fill={p.shade} />
      <path d="M38 104 L30 44" strokeWidth={19} />
      <path d="M38 104 L30 44" stroke={gear(state, '#C98A4B')} strokeWidth={8} />
      <rect x={2} y={22} width={60} height={28} rx={8} fill={gear(state, '#C7D0EA', OFF.light)} transform="rotate(-7 32 36)" />
      <Feet fill={p.feet} xs={[74, 130]} width={36} />
      <path d="M58 112 Q58 58 120 58 Q182 58 182 112 V178 Q182 206 154 206 H86 Q58 206 58 178Z" fill={p.base} />
      <path d="M61 180 H179 Q178 203 154 203 H86 Q62 203 61 180Z" fill={gear(state, '#1F4BB8', OFF.shade)} stroke="none" />
      <path d="M61 180 H86 V166 H154 V180 H179" fill={gear(state, '#1F4BB8', OFF.shade)} />
      <path d="M52 92 Q54 34 120 34 Q178 34 188 82 L214 90 Q212 102 196 100 Q120 78 52 92Z" fill={gear(state, '#1F4BB8', OFF.feet)} />
      <circle cx={120} cy={34} r={8} fill={gear(state, '#ffd02e', OFF.light)} strokeWidth={6} />
      <Eyes state={state} y={118} apart={22} size={[16, 18]} lid={p.shade} />
      {state !== 'STRUGGLING' && <circle cx={120} cy={186} r={7} fill={gear(state, '#ffd02e', OFF.light)} strokeWidth={5} />}
      <Mouth state={state} y={144}><path d="M106 140 Q120 154 136 138" fill="none" /></Mouth>
      <Sweat state={state} x={172} y={104} />
      <circle cx={38} cy={102} r={15} fill={p.hand} />
      <circle cx={202} cy={184} r={15} fill={p.hand} />
    </>
  )
}

const Moustache = ({ d }: { d: string }) => <path d={d} fill="#ffffff" strokeWidth={6} />

const Database: Drawing = ({ state }) => {
  if (state === 'STRUGGLING') {
    return (
      <>
        <Smoke state={state} />
        <Feet fill="#8e2f1b" xs={[58, 140]} width={42} />
        <path d="M48 156 V186 A72 20 0 0 0 192 186 V156Z" fill="#b83e22" />
        <path d="M36 108 V148 A76 21 0 0 0 188 148 V108Z" fill="#db5630" />
        <path d="M56 52 V100 A72 20 0 0 0 200 100 V52Z" fill="#f27444" />
        <ellipse cx={128} cy={52} rx={72} ry={20} fill="#ffb08a" />
        <path d="M184 70 V110 M172 128 V160 M176 176 V192" stroke="#a53a1e" strokeWidth={10} fill="none" />
        <Arm d="M38 128 Q12 150 26 186" fill="#db5630" width={17} />
        <Arm d="M186 128 Q226 146 216 186" fill="#db5630" width={17} />
        <circle cx={28} cy={196} r={20} fill="#ff8f63" />
        <circle cx={214} cy={196} r={20} fill="#ff8f63" />
        <Eyes state={state} x={128} y={96} apart={24} size={[16, 16]} lid="#c94a28" />
        <Mouth state={state} x={127} y={141}>{null}</Mouth>
        <Moustache d="M128 122 Q108 110 84 132 Q72 150 62 150 Q80 160 100 148 Q118 142 128 132 Q138 142 156 148 Q176 160 190 150 Q182 150 170 132 Q148 110 128 122Z" />
        <path d="M70 58 l8 16 l-9 12 l7 14 M54 164 l12 10 l-4 14" fill="none" strokeWidth={5} />
        <Sweat state={state} x={188} y={74} />
      </>
    )
  }
  const down = state === 'DOWN'
  const p = paint(state, { base: '#45cf72', shade: '#2fb45c', feet: '#1b6b3a', light: '#a6f2b8', hand: '#5fdb86' })
  return (
    <>
      <Feet fill={p.feet} xs={[62, 136]} width={42} />
      <path d="M48 154 V186 A72 20 0 0 0 192 186 V154Z" fill={down ? '#6f7d97' : '#23934c'} />
      <path d="M44 106 V146 A76 21 0 0 0 196 146 V106Z" fill={p.shade} />
      <path d="M48 48 V98 A72 20 0 0 0 192 98 V48Z" fill={p.base} />
      <ellipse cx={120} cy={48} rx={72} ry={20} fill={p.light} />
      <path d="M176 66 V108 M180 126 V156 M176 174 V192" stroke={down ? '#6f7d97' : '#1f8444'} strokeWidth={10} fill="none" />
      <path d="M62 72 V96" stroke={down ? '#eef2f8' : '#d8ffe0'} strokeWidth={8} fill="none" />
      <Arm d="M46 124 Q14 128 18 164" fill={p.shade} width={17} />
      <Arm d="M194 124 Q226 128 222 164" fill={p.shade} width={17} />
      <circle cx={24} cy={174} r={21} fill={p.hand} />
      <circle cx={216} cy={174} r={21} fill={p.hand} />
      <path d="M16 182 v8 M28 183 v8 M212 183 v8 M224 182 v8" fill="none" strokeWidth={5} />
      <Eyes state={down ? state : 'IDLE'} y={92} apart={24} size={[15, 16]} lid={p.shade} />
      {!down && <path d={state === 'BUSY' ? 'M76 70 L109 82 M164 70 L131 82' : 'M76 76 L108 80 M164 76 L132 80'} strokeWidth={11} fill="none" />}
      <Moustache d="M120 118 Q100 102 72 126 Q62 134 56 128 Q64 154 92 146 Q112 142 120 130 Q128 142 148 146 Q176 154 184 128 Q178 134 168 126 Q140 102 120 118Z" />
      <Sweat state={state} x={176} y={60} />
      <g fill={gear(state, '#ffe14d', OFF.light)} strokeWidth={4}>
        <circle cx={96} cy={184} r={6} />
        <circle cx={120} cy={187} r={6} />
        <circle cx={144} cy={184} r={6} />
      </g>
    </>
  )
}

/** The database's younger twin, with glasses and a notebook: it copies everything down. */
const ReadReplica: Drawing = ({ state }) => {
  const p = paint(state, { base: '#8fe6a5', shade: '#56c97a', feet: '#1b6b3a', light: '#d5fadd', hand: '#a9efba' })
  return (
    <>
      <Smoke state={state} />
      <Arm d="M62 146 Q32 150 40 178" fill={p.shade} />
      <Feet fill={p.feet} xs={[76, 130]} width={34} />
      <path d="M58 56 V186 A62 18 0 0 0 182 186 V56Z" fill={p.base} />
      <path d="M61 148 A62 18 0 0 0 179 148 V186 A60 16 0 0 1 61 186Z" fill={p.shade} stroke="none" />
      <path d="M58 146 A62 18 0 0 0 182 146" fill="none" />
      <ellipse cx={120} cy={56} rx={62} ry={18} fill={p.light} />
      <path d="M72 82 V126" stroke={p.light} strokeWidth={8} fill="none" />
      <Eyes state={state} y={106} apart={25} size={[14, 15]} lid={p.shade} />
      {state !== 'BUSY' && state !== 'STRUGGLING' && <path d="M81 84 Q95 76 108 84 M132 84 Q145 76 159 84" fill="none" strokeWidth={5} />}
      <circle cx={95} cy={107} r={23} fill="none" stroke={gear(state, '#1a4fc0', OFF.feet)} strokeWidth={6} />
      <circle cx={145} cy={107} r={23} fill="none" stroke={gear(state, '#1a4fc0', OFF.feet)} strokeWidth={6} />
      <Mouth state={state} y={140}><path d="M108 138 Q120 150 134 137" fill="none" /></Mouth>
      <Sweat state={state} x={176} y={74} />
      <Arm d="M178 146 Q200 146 196 164" fill={p.shade} />
      <g transform="rotate(8 186 178)">
        <rect x={160} y={152} width={58} height={54} rx={6} fill="#FFFFFF" />
        <path d="M172 168 h34 M172 180 h34 M172 192 h20" stroke="#8FB0E8" strokeWidth={5} />
      </g>
      <path d="M224 128 L204 168" strokeWidth={15} />
      <path d="M224 128 L206 164" stroke={gear(state, '#ffd02e', OFF.light)} strokeWidth={6} />
      <circle cx={214} cy={158} r={13} fill={p.hand} strokeWidth={6} />
      <circle cx={42} cy={182} r={14} fill={p.hand} />
    </>
  )
}

/** A stack of boxes, each packed in its own way. When it gets tight, you put another stack next to it. */
const NosqlDatabase: Drawing = ({ state }) => {
  const p = paint(state, { base: '#4cc75f', shade: '#2f9e45', feet: '#1b6b3a', light: '#a6f2b8', hand: '#74dc84' })
  return (
    <>
      <Smoke state={state} />
      <Arm d="M52 150 Q22 150 24 180" fill={p.shade} />
      <Arm d="M188 150 Q218 150 216 180" fill={p.shade} />
      <Feet fill={p.feet} xs={[72, 134]} width={34} />
      <rect x={96} y={18} width={34} height={40} rx={5} fill="#FFFFFF" transform="rotate(-9 113 38)" />
      <rect x={124} y={22} width={32} height={36} rx={5} fill={gear(state, '#ffd02e', OFF.light)} transform="rotate(10 140 40)" />
      <rect x={72} y={44} width={98} height={40} rx={9} fill={p.light} />
      <path d="M86 64 h18 M114 64 h10 M134 64 h22" stroke={p.shade} strokeWidth={7} />
      <rect x={44} y={82} width={152} height={72} rx={14} fill={p.base} />
      <rect x={56} y={152} width={128} height={54} rx={12} fill={p.shade} />
      <circle cx={80} cy={180} r={9} fill={gear(state, '#5ce1ff', OFF.light)} strokeWidth={5} />
      <rect x={104} y={171} width={32} height={18} rx={4} fill="#FFFFFF" strokeWidth={5} />
      <path d="M160 170 L171 189 H149Z" fill={gear(state, '#ffd02e', OFF.light)} strokeWidth={5} />
      <Eyes state={state} y={111} apart={27} size={[16, 17]} lid={p.shade} />
      <Mouth state={state} y={136}><path d="M104 133 Q120 149 136 133" fill="none" /></Mouth>
      <Sweat state={state} x={184} y={62} />
      <circle cx={24} cy={184} r={15} fill={p.hand} />
      <circle cx={216} cy={184} r={15} fill={p.hand} />
    </>
  )
}

/** A bucket full of files. */
const ObjectStorage: Drawing = ({ state }) => {
  const p = paint(state, { base: '#4CC75F', shade: '#2f9e45', feet: '#1b6b3a', light: '#a6f2b8', hand: '#74dc84' })
  return (
    <>
      <Smoke state={state} />
      <rect x={60} y={34} width={48} height={64} rx={6} fill="#FFFFFF" transform="rotate(-12 84 66)" />
      <path d="M68 56 l26 -6 M71 68 l26 -6" stroke="#8FB0E8" strokeWidth={5} />
      <rect x={134} y={32} width={52} height={60} rx={6} fill={gear(state, '#5CE1FF', OFF.light)} transform="rotate(12 160 62)" />
      <path d="M152 50 L172 64 L148 72Z" fill="#FFFFFF" strokeWidth={5} />
      <rect x={98} y={20} width={44} height={64} rx={6} fill={gear(state, '#ffd02e', OFF.base)} />
      <circle cx={120} cy={42} r={8} fill="#FFFFFF" strokeWidth={5} />
      <Arm d="M58 128 Q24 126 30 164" fill={p.shade} />
      <Arm d="M182 128 Q216 126 210 164" fill={p.shade} />
      <Feet fill={p.feet} xs={[78, 130]} />
      <path d="M46 88 L62 194 Q64 206 78 206 H162 Q176 206 178 194 L194 88Z" fill={p.base} />
      <path d="M57 160 H183 L178 194 Q175 203 162 203 H78 Q65 203 62 194Z" fill={p.shade} stroke="none" />
      <rect x={38} y={76} width={164} height={22} rx={11} fill={p.light} />
      <path d="M64 112 L70 146" stroke={p.light} strokeWidth={8} fill="none" />
      <Eyes state={state} y={132} apart={24} size={[17, 19]} lid={p.shade} />
      <Mouth state={state} y={166}><path d="M104 162 Q120 180 136 162Z" fill="#6B1F3C" strokeWidth={6} /></Mouth>
      <Sweat state={state} x={174} y={108} />
      <circle cx={30} cy={168} r={15} fill={p.hand} />
      <circle cx={210} cy={168} r={15} fill={p.hand} />
    </>
  )
}

const Cache: Drawing = ({ state }) => {
  if (state === 'STRUGGLING') {
    return (
      <>
        <path d="M74 98 L30 50 L68 56 L70 34 L108 74 Z" fill="#e39a22" />
        <path d="M166 98 L210 50 L172 56 L170 34 L132 74 Z" fill="#e39a22" />
        <ellipse cx={86} cy={206} rx={20} ry={11} fill="#b96e10" />
        <ellipse cx={154} cy={206} rx={20} ry={11} fill="#b96e10" />
        <ellipse cx={120} cy={138} rx={80} ry={67} fill="#ffd04a" />
        <path d="M44 156 Q120 218 196 156 Q184 202 120 202 Q56 202 44 156Z" fill="#f0a92c" stroke="none" />
        <circle cx={56} cy={158} r={32} fill="#ff7350" />
        <circle cx={184} cy={158} r={32} fill="#ff7350" />
        <path d="M42 146 q5 -9 14 -10 M170 146 q5 -9 14 -10" fill="none" stroke="#ffd0bf" strokeWidth={6} />
        <circle cx={93} cy={118} r={25} fill="#FFFFFF" strokeWidth={6} />
        <circle cx={147} cy={118} r={25} fill="#FFFFFF" strokeWidth={6} />
        <g stroke="none" fill={INK}>
          <circle cx={96} cy={120} r={7} />
          <circle cx={144} cy={120} r={7} />
        </g>
        <path d="M68 84 L92 78 M172 84 L148 78" fill="none" />
        <path d="M96 168 q8 -11 16 0 t16 0 t16 0" fill="none" strokeWidth={6} />
        <g className="smoke" fill="#5CE1FF" strokeWidth={5}>
          <rect x={8} y={86} width={26} height={26} rx={6} transform="rotate(-20 21 99)" />
          <rect x={206} y={92} width={26} height={26} rx={6} transform="rotate(24 219 105)" />
          <rect x={107} y={14} width={28} height={28} rx={6} transform="rotate(14 121 28)" />
        </g>
        <Sweat state={state} x={48} y={104} />
        <Sweat state={state} x={194} y={102} />
      </>
    )
  }
  const p = paint(state, { base: '#9be23f', shade: '#63b92b', feet: '#3f8f22', light: '#f4ffdc', hand: '#9be23f' })
  return (
    <>
      <path d="M74 92 L52 26 L84 44 L92 22 L112 68 Z" fill={p.shade} />
      <path d="M166 92 L188 26 L156 44 L148 22 L128 68 Z" fill={p.shade} />
      <ellipse cx={90} cy={206} rx={20} ry={11} fill={p.feet} />
      <ellipse cx={150} cy={206} rx={20} ry={11} fill={p.feet} />
      <ellipse cx={120} cy={134} rx={74} ry={70} fill={p.base} />
      <path d="M51 152 Q120 214 189 152 Q180 201 120 201 Q60 201 51 152Z" fill={p.shade} stroke="none" />
      <path d="M66 104 Q78 78 104 73" fill="none" stroke={p.light} strokeWidth={9} />
      {state === 'DOWN' ? (
        <Eyes state={state} y={122} apart={27} size={[20, 24]} lid={p.shade} />
      ) : (
        <>
          <ellipse cx={93} cy={122} rx={20} ry={24} fill="#FFFFFF" strokeWidth={6} />
          <ellipse cx={147} cy={122} rx={20} ry={24} fill="#FFFFFF" strokeWidth={6} />
          <g stroke="none">
            <ellipse cx={97} cy={125} rx={12} ry={15} fill={INK} />
            <ellipse cx={143} cy={125} rx={12} ry={15} fill={INK} />
            <circle cx={101} cy={118} r={5} fill="#FFFFFF" />
            <circle cx={147} cy={118} r={5} fill="#FFFFFF" />
            <ellipse cx={66} cy={148} rx={10} ry={6} fill="#ff9c7a" />
            <ellipse cx={174} cy={148} rx={10} ry={6} fill="#ff9c7a" />
          </g>
          {state === 'BUSY' && <path d="M72 88 L108 96 M168 88 L132 96" fill="none" strokeWidth={9} />}
        </>
      )}
      <Mouth state={state} y={150}><path d="M107 147 Q120 166 133 147 Z" fill="#7a1f2e" strokeWidth={5} /></Mouth>
      <Sweat state={state} x={182} y={92} />
      <rect x={104} y={168} width={32} height={32} rx={7} fill={gear(state, '#5CE1FF', OFF.light)} strokeWidth={6} />
      <path d="M112 177 h9" stroke="#FFFFFF" strokeWidth={5} />
      <circle cx={97} cy={184} r={12} fill={p.hand} strokeWidth={6} />
      <circle cx={143} cy={184} r={12} fill={p.hand} strokeWidth={6} />
    </>
  )
}

/** The cache with a full bag on each side. */
const BigCache: Drawing = ({ state }) => (
  <>
    {[4, 172].map((x) => (
      <g key={x}>
        <rect x={x + 8} y={62} width={32} height={32} rx={7} fill={gear(state, '#5CE1FF', OFF.light)} transform={`rotate(${x === 4 ? -10 : 10} ${x + 24} 78)`} />
        <rect x={x} y={88} width={64} height={92} rx={14} fill={gear(state, '#2f7bff')} />
        <path d={`M${x + 4} 112 H${x + 60}`} fill="none" strokeWidth={6} />
      </g>
    ))}
    <Cache state={state} />
  </>
)

/** The cache with one ticket to give out: whoever has it fetches, the others wait. */
const LeaseCache: Drawing = ({ state }) => (
  <>
    <Cache state={state} />
    <g transform="rotate(-10 196 176)">
      <path d="M168 156 H224 V168 A8 8 0 0 0 224 184 V196 H168 V184 A8 8 0 0 0 168 168Z" fill={gear(state, '#ffd02e', OFF.light)} strokeWidth={6} />
      <path d="M190 168 l8 -5 V188" fill="none" strokeWidth={7} />
    </g>
    <path d="M58 88 Q120 52 182 88" fill="none" strokeWidth={20} />
    <path d="M58 88 Q120 52 182 88" fill="none" stroke={gear(state, '#2f7bff')} strokeWidth={8} />
  </>
)

/** A sorter with a rack of pigeonholes on its back: every letter has one place where it belongs. The gear differs. */
const sorter = (cap: string, item: (state: State) => ReactNode): Drawing => ({ state }) => {
  const p = paint(state, { base: '#ff9a1f', shade: '#e0740a', feet: '#9c4a06', light: '#ffc061', hand: '#ffb84f' })
  const letter = (x: number, y: number) => <path d={`M${x} ${y} h16 v11 h-16Z`} fill="#FFFFFF" strokeWidth={4} />
  return (
    <>
      <rect x={22} y={70} width={196} height={92} rx={10} fill={gear(state, '#C98A4B', OFF.light)} />
      <path d="M24 116 H216 M54 72 V160 M186 72 V160" fill="none" strokeWidth={6} />
      {letter(30, 97)}
      {letter(30, 143)}
      {letter(194, 97)}
      <Smoke state={state} />
      <Arm d="M66 150 Q38 158 40 184" fill={p.shade} />
      <Arm d="M174 150 Q200 156 200 178" fill={p.shade} />
      <Feet fill={p.feet} xs={[78, 130]} />
      <rect x={60} y={66} width={120} height={140} rx={34} fill={p.base} />
      <path d="M63 164 H177 V172 Q177 203 146 203 H94 Q63 203 63 172Z" fill={p.shade} stroke="none" />
      <path d="M62 78 Q62 34 120 34 Q178 34 178 78Z" fill={gear(state, cap)} />
      <path d="M52 80 Q120 58 188 80 Q168 96 120 90 Q72 96 52 80Z" fill={gear(state, INK, OFF.feet)} />
      <path d="M108 46 h24 v16 h-24Z" fill="#FFFFFF" strokeWidth={5} />
      <Eyes state={state} y={119} apart={23} size={[16, 18]} lid={p.shade} />
      <Mouth state={state} y={150}><path d="M104 146 Q120 162 136 146" fill="none" /></Mouth>
      <Sweat state={state} x={170} y={100} />
      <circle cx={40} cy={186} r={15} fill={p.hand} />
      {item(state)}
      <circle cx={200} cy={184} r={14} fill={p.hand} />
    </>
  )
}

const Sharding = sorter('#2f7bff', () => (
  <g transform="rotate(-8 202 164)">
    <rect x={176} y={144} width={54} height={36} rx={5} fill="#FFFFFF" strokeWidth={6} />
    <path d="M178 147 L203 166 L228 147" fill="none" strokeWidth={5} />
  </g>
))

/** One letter for many people. */
const DataService = sorter('#1fb3ad', (state) => (
  <g strokeWidth={5}>
    <rect x={172} y={128} width={48} height={32} rx={5} fill="#FFFFFF" />
    <rect x={178} y={138} width={48} height={32} rx={5} fill="#FFFFFF" />
    <rect x={184} y={148} width={48} height={32} rx={5} fill="#FFFFFF" />
    <path d="M186 151 L208 167 L230 151" fill="none" />
    <circle cx={186} cy={132} r={13} fill={gear(state, '#ffd02e', OFF.light)} />
    <path d="M183 129 l5 -3 V139" fill="none" />
  </g>
))

/** An alarm clock: it goes when the clock says so. */
const EarlySwitch = sorter('#e8453c', (state) => (
  <g strokeWidth={6}>
    <path d="M182 128 l-8 8 M220 128 l8 8" fill="none" strokeWidth={9} />
    <circle cx={201} cy={152} r={25} fill="#FFFFFF" />
    <circle cx={201} cy={152} r={18} fill={gear(state, '#ffe9e2', OFF.light)} strokeWidth={4} />
    <path d="M201 140 V153 L211 158" fill="none" strokeWidth={5} />
  </g>
))

/** A checklist with everything ticked. */
const CheckedSwitch = sorter('#2f9e45', (state) => (
  <g strokeWidth={5} transform="rotate(6 202 152)">
    <rect x={178} y={122} width={48} height={60} rx={6} fill="#FFFFFF" strokeWidth={6} />
    <rect x={191} y={115} width={22} height={13} rx={4} fill={gear(state, '#ffd02e', OFF.light)} />
    <path d="M186 141 l5 5 l9 -10 M186 161 l5 5 l9 -10" fill="none" stroke={gear(state, '#2f9e45', OFF.feet)} strokeWidth={6} />
    <path d="M207 142 h11 M207 162 h11" />
  </g>
))

/** A clerk with a stamp. The counter on its chest goes one up each time, and the first digit is always its own. */
const IdGenerator: Drawing = ({ state }) => {
  const p = paint(state, { base: '#4C8DFF', shade: '#2F62D9', feet: '#1C3C8F', light: '#A9CBFF', hand: '#8DBBFF' })
  const digit = (x: number, fill: string, d: string) => (
    <>
      <rect x={x} y={160} width={26} height={33} rx={5} fill={fill} strokeWidth={5} />
      <path d={d} fill="none" strokeWidth={5} />
    </>
  )
  return (
    <>
      <Smoke state={state} />
      <Arm d="M64 150 Q36 154 38 184" fill={p.shade} />
      <Arm d="M176 146 Q206 142 204 112" fill={p.shade} />
      <Feet fill={p.feet} xs={[74, 132]} width={34} />
      <path d="M56 104 Q56 52 120 52 Q184 52 184 104 V180 Q184 206 158 206 H82 Q56 206 56 180Z" fill={p.base} />
      <path d="M59 154 H181 V180 Q181 203 158 203 H82 Q59 203 59 180Z" fill={p.shade} stroke="none" />
      <path d="M58 84 Q120 58 182 84 V70 Q178 36 120 36 Q62 36 58 70Z" fill={gear(state, '#FFFFFF', OFF.light)} />
      <path d="M44 92 Q120 56 196 92 Q176 106 120 98 Q64 106 44 92Z" fill={gear(state, '#38c172', OFF.feet)} />
      <Eyes state={state} y={122} apart={25} size={[16, 18]} lid={p.shade} />
      <Mouth state={state} y={147}><path d="M106 143 Q120 156 134 143" fill="none" /></Mouth>
      {digit(77, gear(state, '#ffd02e', OFF.light), 'M88 170 l5 -3 V185')}
      {digit(107, '#FFFFFF', 'M120 168 q-6 0 -6 8.5 q0 8.5 6 8.5 q6 0 6 -8.5 q0 -8.5 -6 -8.5Z')}
      {digit(137, '#FFFFFF', 'M144 169 H156 L149 185')}
      <Sweat state={state} x={66} y={112} />
      <circle cx={38} cy={186} r={15} fill={p.hand} />
      <path d="M204 100 V72" strokeWidth={19} />
      <path d="M204 100 V72" stroke={gear(state, '#C98A4B', OFF.light)} strokeWidth={8} />
      <rect x={178} y={50} width={52} height={24} rx={6} fill={gear(state, '#C98A4B', OFF.light)} />
      <rect x={184} y={38} width={40} height={12} rx={3} fill={gear(state, '#e8453c', OFF.shade)} strokeWidth={5} />
      <circle cx={204} cy={104} r={15} fill={p.hand} />
    </>
  )
}

const Queue: Drawing = ({ state }) => {
  const p = paint(state, { base: '#2ad1c9', shade: '#17aeb0', feet: '#0a5560', light: '#a5f3ee', hand: '#FFFFFF' })
  const suit = gear(state, '#0e8e95')
  return (
    <>
      <Smoke state={state} />
      <Arm d="M80 142 Q48 150 40 120" fill={p.shade} />
      <Arm d="M160 142 Q192 160 196 178" fill={p.shade} />
      <Feet fill={p.feet} xs={[86, 124]} width={30} />
      <path d="M76 92 Q76 62 120 62 Q164 62 164 92 L172 186 Q172 206 120 206 Q68 206 68 186Z" fill={p.base} />
      <path d="M70 150 L69 186 Q70 202 120 202 Q170 202 171 186 L168 150 L120 172Z" fill={suit} stroke="none" />
      <path d="M71 148 L120 174 L169 148" fill="none" />
      <rect x={84} y={14} width={72} height={48} rx={9} fill={suit} />
      <path d="M88 48 H152" stroke={gear(state, '#ffe06a', OFF.light)} strokeWidth={9} />
      <rect x={68} y={58} width={104} height={15} rx={7} fill={suit} />
      <Eyes state={state} y={104} apart={20} size={[15, 18]} lid={p.shade} />
      {state === 'IDLE' && <path d="M82 92 Q100 82 118 94 L118 100 L82 100Z M122 94 Q140 82 158 92 L158 100 L122 100Z" fill={p.shade} strokeWidth={5} />}
      <Mouth state={state} y={137}><path d="M108 136 Q120 144 134 134" fill="none" /></Mouth>
      <Sweat state={state} x={164} y={82} />
      {state !== 'STRUGGLING' && <circle cx={120} cy={184} r={4} fill={gear(state, '#ffe06a', OFF.light)} strokeWidth={5} />}
      <path d="M40 112 V84 M52 108 V80 M28 110 V86" stroke="#FFFFFF" strokeWidth={12} />
      <circle cx={40} cy={116} r={19} fill="#FFFFFF" />
      <circle cx={197} cy={182} r={15} fill="#FFFFFF" />
    </>
  )
}

/** An old tape recorder: it writes everything down, so it can keep a lot. */
const EventStream: Drawing = ({ state }) => {
  const p = paint(state, { base: '#2ad1c9', shade: '#17aeb0', feet: '#0a5560', light: '#a5f3ee', hand: '#FFFFFF' })
  const reel = (cx: number) => (
    <>
      <circle cx={cx} cy={58} r={31} fill={gear(state, '#0e8e95')} />
      <circle cx={cx} cy={58} r={18} fill={p.light} strokeWidth={5} />
      <circle cx={cx} cy={58} r={4} fill={INK} stroke="none" />
      <path d={`M${cx} 45 v5 M${cx - 12} 65 l4 -3 M${cx + 12} 65 l-4 -3`} strokeWidth={5} />
    </>
  )
  return (
    <>
      <g transform="translate(0 -8)"><Smoke state={state} /></g>
      <Arm d="M54 146 Q28 150 30 178" fill={p.shade} />
      <Arm d="M186 146 Q212 150 210 178" fill={p.shade} />
      <Feet fill={p.feet} xs={[74, 134]} />
      {reel(80)}
      {reel(160)}
      <rect x={46} y={80} width={148} height={126} rx={22} fill={p.base} />
      <path d="M50 164 H190 V184 Q190 202 172 202 H68 Q50 202 50 184Z" fill={p.shade} stroke="none" />
      <rect x={66} y={170} width={108} height={22} rx={6} fill={gear(state, '#ffe06a', OFF.light)} strokeWidth={6} />
      <path d="M84 176 v10 M102 176 v10 M120 176 v10 M138 176 v10 M156 176 v10" strokeWidth={5} />
      <Eyes state={state} y={116} apart={26} size={[16, 19]} lid={p.shade} />
      <Mouth state={state} y={144}><path d="M104 142 Q120 158 136 142" fill="none" /></Mouth>
      <Sweat state={state} x={180} y={96} />
      <circle cx={30} cy={182} r={15} fill={p.hand} />
      <circle cx={210} cy={182} r={15} fill={p.hand} />
    </>
  )
}

const PINK: Paint = { base: '#ff8fb3', shade: '#ee5486', feet: '#1b2a55', light: '#ffd3e0', hand: '#ff8fb3' }

/** The bouncer from the samples. His frown is his happy face, and trouble makes him lose the sunglasses. */
const RateLimiter: Drawing = ({ state }) => {
  const p = paint(state, PINK)
  const suit = gear(state, '#2b3f78')
  const sleeve = gear(state, '#4a66ab', OFF.base)
  const calm = state === 'IDLE' || state === 'BUSY'
  return (
    <>
      <Smoke state={state} />
      <Feet fill={p.feet} xs={[74, 126]} width={40} />
      <path d="M120 92 Q152 90 176 98 Q212 108 208 150 Q204 202 120 202 Q36 202 32 150 Q28 108 64 98 Q88 90 120 92Z" fill={suit} />
      <path d="M110 106 H130 L128 118 L135 138 L120 152 L105 138 L112 118Z" fill={gear(state, '#ff5f95', OFF.light)} strokeWidth={6} />
      <rect x={76} y={26} width={88} height={82} rx={34} fill={p.base} />
      <path d="M80 78 Q120 92 160 78 Q158 104 130 104 H110 Q82 104 80 78Z" fill={p.shade} stroke="none" />
      {calm ? (
        <>
          <path d="M70 52 H170 L164 76 Q146 86 128 74 Q120 68 112 74 Q94 86 76 76Z" fill={INK} />
          <path d="M88 62 h12 M138 62 h12" stroke="#7cc8ff" strokeWidth={7} />
          <path d="M106 95 Q120 84 134 95" fill="none" />
        </>
      ) : (
        <>
          <Eyes state={state} y={64} apart={20} size={[13, 14]} lid={p.shade} />
          <path d="M106 96 Q120 86 134 96" fill="none" />
        </>
      )}
      <path d="M46 122 Q38 164 74 168 L148 172" fill="none" strokeWidth={41} />
      <path d="M46 122 Q38 164 74 168 L148 172" fill="none" stroke={sleeve} strokeWidth={28} />
      <path d="M194 122 Q202 160 162 160 L98 148" fill="none" strokeWidth={41} />
      <path d="M194 122 Q202 160 162 160 L98 148" fill="none" stroke={sleeve} strokeWidth={28} />
      <circle cx={90} cy={147} r={16} fill={p.hand} />
      <Sweat state={state} x={174} y={46} />
    </>
  )
}

/** A gatehouse with a barrier. It looks at everyone, and knows which door is open. */
const ApiGateway: Drawing = ({ state }) => {
  const p = paint(state, PINK)
  const door = (x: number, fill: string) => <path d={`M${x} 206 V178 Q${x} 160 ${x + 17} 160 Q${x + 34} 160 ${x + 34} 178 V206Z`} fill={fill} strokeWidth={6} />
  return (
    <>
      <g transform="translate(0 -8)"><Smoke state={state} /></g>
      <Arm d="M58 140 Q28 146 32 180" fill={p.shade} />
      <Feet fill={p.feet} xs={[66, 142]} />
      <path d="M52 48 H78 V62 H107 V48 H133 V62 H162 V48 H188 V206 H52Z" fill={p.base} />
      <path d="M55 150 H185 V203 H55Z" fill={p.shade} stroke="none" />
      <path d="M52 82 H188" stroke={gear(state, '#2b3f78')} strokeWidth={13} />
      {door(76, gear(state, '#2b3f78', OFF.feet))}
      {door(130, gear(state, '#ffe9a8', OFF.light))}
      <Eyes state={state} y={112} apart={26} size={[16, 18]} lid={p.shade} />
      <Mouth state={state} y={138}><path d="M105 137 Q120 149 135 137" fill="none" /></Mouth>
      <Sweat state={state} x={70} y={92} />
      <path d="M184 138 Q208 138 208 118" fill="none" strokeWidth={27} />
      <path d="M184 138 Q208 138 208 118" fill="none" stroke={p.shade} strokeWidth={14} />
      <path d="M208 122 L216 30" strokeWidth={21} />
      <path d="M208 122 L216 30" stroke="#FFFFFF" strokeWidth={9} />
      <path d="M209 106 L211 90 M213 70 L214 54" stroke={gear(state, '#e8453c', OFF.shade)} strokeWidth={9} strokeLinecap="butt" />
      <circle cx={208} cy={118} r={15} fill={p.hand} />
      <circle cx={32} cy={184} r={15} fill={p.hand} />
    </>
  )
}

/** A doorman behind a velvet rope. */
const WaitingRoom: Drawing = ({ state }) => {
  const p = paint(state, PINK)
  const gold = gear(state, '#ffd02e', OFF.light)
  const post = (x: number) => (
    <>
      <path d={`M${x} 214 V150`} strokeWidth={18} />
      <path d={`M${x} 214 V150`} stroke={gold} strokeWidth={7} />
      <circle cx={x} cy={144} r={13} fill={gold} strokeWidth={6} />
    </>
  )
  return (
    <>
      <Smoke state={state} />
      <Feet fill={p.feet} xs={[78, 130]} />
      <path d="M58 118 Q58 58 120 58 Q182 58 182 118 V184 Q182 206 160 206 H80 Q58 206 58 184Z" fill={p.base} />
      <path d="M61 160 H179 V184 Q179 203 160 203 H80 Q61 203 61 184Z" fill={p.shade} stroke="none" />
      <path d="M78 64 Q78 30 120 30 Q162 30 162 64 Q120 50 78 64Z" fill={gear(state, '#2b3f78')} />
      <path d="M78 62 Q120 48 162 62" fill="none" stroke={gold} strokeWidth={6} />
      <Eyes state={state} y={106} apart={23} size={[16, 19]} lid={p.shade} />
      <Mouth state={state} y={138}><path d="M104 134 Q120 152 136 134Z" fill="#6B1F3C" strokeWidth={6} /></Mouth>
      <Sweat state={state} x={174} y={84} />
      <path d="M36 158 Q120 212 204 158" fill="none" strokeWidth={21} />
      <path d="M36 158 Q120 212 204 158" fill="none" stroke={gear(state, '#c42c5e', OFF.feet)} strokeWidth={9} />
      {post(34)}
      {post(206)}
    </>
  )
}

/** A ticket machine: everyone gets a number, and numbers are called in order. */
const FairQueue: Drawing = ({ state }) => {
  const p = paint(state, PINK)
  const number = { stroke: 'none', textAnchor: 'middle' as const, fontFamily: 'Bungee, sans-serif' }
  return (
    <>
      <g transform="translate(0 -6)"><Smoke state={state} /></g>
      <Arm d="M62 146 Q34 150 34 178" fill={p.shade} />
      <Arm d="M178 142 Q206 142 208 112" fill={p.shade} />
      <Feet fill={p.feet} xs={[78, 130]} />
      <rect x={58} y={64} width={124} height={142} rx={24} fill={p.base} />
      <path d="M61 162 H179 V182 Q179 203 158 203 H82 Q61 203 61 182Z" fill={p.shade} stroke="none" />
      <rect x={72} y={28} width={96} height={46} rx={11} fill={gear(state, '#2b3f78')} />
      <text x={120} y={62} fontSize={30} fill={gear(state, '#ffd02e', OFF.light)} {...number}>1 2 3</text>
      <Eyes state={state} y={112} apart={24} size={[16, 19]} lid={p.shade} />
      <Mouth state={state} y={143}><path d="M102 140 Q120 158 138 140" fill="none" /></Mouth>
      <Sweat state={state} x={70} y={84} />
      <path d="M94 176 H146" strokeWidth={11} />
      <path d="M102 178 h36 v20 l-6 -5 l-6 5 l-6 -5 l-6 5 l-6 -5 l-6 5Z" fill="#FFFFFF" strokeWidth={5} />
      <g transform="rotate(8 208 74)">
        <rect x={184} y={46} width={48} height={50} rx={7} fill="#FFFFFF" />
        <text x={208} y={83} fontSize={32} fill={INK} {...number}>1</text>
      </g>
      <circle cx={208} cy={108} r={15} fill={p.hand} />
      <circle cx={34} cy={182} r={15} fill={p.hand} />
    </>
  )
}

const DRAWINGS: Record<string, Drawing> = {
  cdn: Cdn,
  'load-balancer': LoadBalancer,
  'app-server': AppServer,
  worker: Worker,
  database: Database,
  'nosql-database': NosqlDatabase,
  'read-replica': ReadReplica,
  'object-storage': ObjectStorage,
  cache: Cache,
  'big-cache': BigCache,
  'lease-cache': LeaseCache,
  sharding: Sharding,
  'data-service': DataService,
  'early-switch': EarlySwitch,
  'checked-switch': CheckedSwitch,
  'id-generator': IdGenerator,
  queue: Queue,
  'event-stream': EventStream,
  'rate-limiter': RateLimiter,
  'api-gateway': ApiGateway,
  'waiting-room': WaitingRoom,
  'fair-queue': FairQueue,
}

interface Props {
  type: string
  state?: State
  size: number
  /** Where it stands, when it is part of a bigger drawing. */
  x?: number
  y?: number
  /** Adds light from above and shade below, for a scene with depth. The drawing stays the same. */
  lit?: boolean
}

/** The character for a component. Its mood shows how it is coping. It never replaces the name, which is always next to it. */
export function Character({ type, state = 'IDLE', size, x, y, lit }: Props) {
  const Drawing = DRAWINGS[type]
  const id = useId()
  const body = Drawing && (
    <g className="body" stroke={INK} strokeWidth={7} strokeLinejoin="round" strokeLinecap="round">
      <Drawing state={state} />
    </g>
  )
  return (
    <svg className={`character ${state.toLowerCase()}`} x={x} y={y} width={size} height={size} viewBox="0 0 240 240" aria-hidden="true">
      <ellipse cx={120} cy={222} rx={type === 'database' ? 96 : 72} ry={10} fill={state === 'STRUGGLING' ? '#c4482e' : '#0B3A66'} fillOpacity={state === 'STRUGGLING' ? 1 : 0.28} />
      {body}
      {lit && (
        <>
          <linearGradient id={`${id}l`} x2="0" y2="1">
            <stop offset=".08" stopColor="#fff" stopOpacity=".85" />
            <stop offset=".42" stopColor="#fff" stopOpacity="0" />
            <stop offset=".56" stopColor="#001A40" stopOpacity="0" />
            <stop offset=".94" stopColor="#001A40" stopOpacity=".7" />
          </linearGradient>
          <mask id={`${id}m`} style={{ maskType: 'alpha' }}>{body}</mask>
          <rect className="light" width={240} height={240} fill={`url(#${id}l)`} mask={`url(#${id}m)`} />
        </>
      )}
    </svg>
  )
}
