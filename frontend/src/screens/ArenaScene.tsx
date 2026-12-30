import type { State } from '../api.ts'
import { Character } from '../board/characters.tsx'
import { APP_NAME } from '../names.ts'
import stone from '../textures/stone.webp'

/** The lines of traffic in the gate. They repeat every 170, so the fall has no visible seam. */
const FALLING = 'M46 40 v60 M86 24 v34 M116 64 v74 M152 22 v52 M188 50 v70 M68 116 v36'

interface SceneProps {
  /** What the sign over the gate says. */
  sign?: string
  /** Nobody knows yet who the opponent is. */
  searching?: boolean
}

/** The floating stone arena with two rivals on it. Traffic comes in through the gate and runs to both of them, as in a match. */
export function ArenaScene({ sign = APP_NAME, searching = false }: SceneProps) {
  return (
    <div className="arena-scene" aria-hidden="true">
      <div className="arena-glow" />
      <svg className="arena-stone" viewBox="0 0 1000 700">
        <defs>
          <pattern id="grain" width="192" height="192" patternUnits="userSpaceOnUse"><image href={stone} width="192" height="192" /></pattern>
          <radialGradient id="floor" cx=".5" cy=".28" r=".75"><stop stopColor="#FFF9E8" /><stop offset=".55" stopColor="#EBDBB6" /><stop offset="1" stopColor="#C6AC7B" /></radialGradient>
          <linearGradient id="wall"><stop stopColor="#8A6F47" /><stop offset=".3" stopColor="#C4A877" /><stop offset=".55" stopColor="#D3B988" /><stop offset="1" stopColor="#7C633E" /></linearGradient>
          <linearGradient id="fall" x2="0" y2="1"><stop stopColor="#3A2A12" stopOpacity="0" /><stop offset="1" stopColor="#3A2A12" stopOpacity=".45" /></linearGradient>
          <linearGradient id="rock" x2="0" y2="1"><stop stopColor="#8C7A63" /><stop offset=".5" stopColor="#5F6B80" /><stop offset="1" stopColor="#4A76A8" /></linearGradient>
          <linearGradient id="turf" x2="0" y2="1"><stop stopColor="#9BE35C" /><stop offset="1" stopColor="#3F9B33" /></linearGradient>
          <linearGradient id="pillar"><stop stopColor="#A78C60" /><stop offset=".35" stopColor="#F0E2C2" /><stop offset="1" stopColor="#A1865A" /></linearGradient>
          <linearGradient id="beam" x2="0" y2="1"><stop stopColor="#F7EBCF" /><stop offset="1" stopColor="#B79C6E" /></linearGradient>
          <linearGradient id="portal" x2="0" y2="1"><stop stopColor="#0F4FB4" /><stop offset=".6" stopColor="#2F9BFF" /><stop offset="1" stopColor="#C9F2FF" /></linearGradient>
          <linearGradient id="plank" x2="0" y2="1"><stop stopColor="#B4692C" /><stop offset="1" stopColor="#74390F" /></linearGradient>
          <linearGradient id="cloth-left" x2="0" y2="1"><stop stopColor="#2F86F2" /><stop offset="1" stopColor="#0F4BAA" /></linearGradient>
          <linearGradient id="cloth-right" x2="0" y2="1"><stop stopColor="#FF8A3D" /><stop offset="1" stopColor="#C94A17" /></linearGradient>
        </defs>

        {/* The island it stands on */}
        <path d="M70 470 L128 566 L196 588 L246 640 L330 640 L398 690 L486 672 L566 700 L640 650 L716 648 L768 596 L858 570 L930 470Z" fill="url(#rock)" />
        <path d="M128 566 L220 500 L246 640Z M330 640 L380 520 L398 690Z M486 672 L570 520 L566 700Z M716 648 L700 520 L768 596Z" fill="#FFFFFF" opacity=".12" />
        <path d="M196 588 L290 510 L330 640 L246 640Z M398 690 L450 530 L486 672Z M640 650 L650 520 L716 648Z M768 596 L820 510 L858 570Z" fill="#16294A" opacity=".18" />
        <path d="M22 452 Q14 500 74 522 Q92 552 122 536 Q150 582 190 566 Q222 604 262 586 Q306 622 346 600 Q392 632 434 608 Q486 640 528 610 Q576 634 614 606 Q664 622 700 592 Q746 606 778 574 Q824 582 848 548 Q890 552 906 522 Q984 502 978 452Z" fill="url(#turf)" />
        <ellipse cx="500" cy="452" rx="478" ry="142" fill="#A9E968" />
        <ellipse cx="500" cy="458" rx="446" ry="136" fill="#2C6E22" opacity=".45" />

        {/* The wall and the floor */}
        <path d="M70 392 V446 A430 128 0 0 0 930 446 V392Z" fill="url(#wall)" />
        <path d="M70 392 V446 A430 128 0 0 0 930 446 V392Z" fill="url(#grain)" />
        <path d="M70 392 V446 A430 128 0 0 0 930 446 V392Z" fill="url(#fall)" />
        <path d="M130 459 v52 M212 487 v54 M306 508 v54 M404 519 v55 M500 522 v52 M596 519 v55 M694 508 v54 M788 487 v54 M870 459 v52" stroke="#5E4826" strokeOpacity=".55" strokeWidth="3" />
        <path d="M133 459 v52 M215 487 v54 M309 508 v54 M407 519 v55 M503 522 v52 M599 519 v55 M697 508 v54 M791 487 v54 M873 459 v52" stroke="#FFF3D2" strokeOpacity=".4" strokeWidth="2" />
        <ellipse cx="500" cy="400" rx="430" ry="128" fill="url(#gold)" />
        <ellipse cx="500" cy="392" rx="430" ry="128" fill="#FFF7E0" />
        <ellipse cx="500" cy="395" rx="427" ry="125" fill="url(#floor)" />
        <ellipse cx="500" cy="395" rx="427" ry="125" fill="url(#grain)" />
        <g fill="none">
          <ellipse cx="500" cy="395" rx="372" ry="107" stroke="#9C8152" strokeOpacity=".7" strokeWidth="4" />
          <ellipse cx="500" cy="398" rx="372" ry="107" stroke="#FFFDF2" strokeOpacity=".8" strokeWidth="2" />
          <path d="M128 395 H74 M872 395 H926 M237 319 L198 303 M763 319 L802 303 M237 471 L198 488 M763 471 L802 488 M500 502 V518" stroke="#9C8152" strokeOpacity=".6" strokeWidth="4" />
        </g>

        {/* The gate */}
        <path d="M380 306 V112 H620 V306Z" fill="url(#portal)" />
        <path d="M380 118 H620 V146 H380Z" fill="#062A66" opacity=".35" />
        <ellipse cx="500" cy="310" rx="150" ry="22" fill="#5B4522" opacity=".28" />
        {[330, 616].map((x) => (
          <g key={x}>
            <rect x={x} y="124" width="54" height="186" fill="url(#pillar)" />
            <rect x={x} y="124" width="54" height="186" fill="url(#grain)" />
            <path d={`M${x} 172 h54 M${x} 218 h54 M${x} 264 h54`} stroke="#8A6F47" strokeOpacity=".6" strokeWidth="3" />
            <path d={`M${x} 175 h54 M${x} 221 h54 M${x} 267 h54`} stroke="#FFFBEA" strokeOpacity=".7" strokeWidth="2" />
            <rect x={x - 8} y="296" width="70" height="20" rx="5" fill="url(#pillar)" stroke="#8A6F47" />
            <rect x={x - 7} y="112" width="68" height="16" rx="5" fill="url(#gold)" />
          </g>
        ))}
        <rect x="304" y="84" width="392" height="34" rx="6" fill="url(#beam)" stroke="#8A6F47" strokeWidth="1.5" />
        <rect x="304" y="84" width="392" height="34" rx="6" fill="url(#grain)" />
        <path d="M309 87 H691" stroke="#FFFDF2" strokeWidth="3" strokeLinecap="round" />
        {[322, 678].map((x) => <circle key={x} cx={x} cy="74" r="13" fill="url(#gold)" stroke="#8A5509" />)}

        {/* Two streams cut into the floor */}
        <g fill="none" strokeLinejoin="round" strokeLinecap="round">
          <path d="M500 308 V372 M500 372 Q500 404 440 408 L286 418 M500 372 Q500 404 560 408 L714 418" stroke="#8C7243" strokeWidth="26" />
          <path d="M500 310 V374 M500 374 Q500 406 440 410 L286 420 M500 374 Q500 406 560 410 L714 420" stroke="#1257BD" strokeWidth="19" />
          <path d="M500 310 V374 M500 374 Q500 406 440 410 L286 420 M500 374 Q500 406 560 410 L714 420" stroke="#4FC0FF" strokeWidth="9" />
        </g>

        {/* Flags behind the rivals */}
        {[{ x: 128, cloth: 'left' }, { x: 872, cloth: 'right' }].map(({ x, cloth }) => (
          <g key={x}>
            <rect x={x - 5} y="120" width="10" height="262" rx="4" fill="url(#plank)" />
            <circle cx={x} cy="116" r="11" fill="url(#gold)" stroke="#8A5509" />
            <path d={`M${x - 38} 140 h76 v112 l-38 -24 l-38 24Z`} fill={`url(#cloth-${cloth})`} />
            <path d={`M${x - 20} 140 v102 M${x + 8} 140 v88`} stroke="#fff" strokeOpacity=".16" strokeWidth="9" />
            <rect x={x - 46} y="133" width="92" height="10" rx="5" fill="url(#gold)" stroke="#8A5509" />
          </g>
        ))}

        {/* Where the rivals stand */}
        <Pedestal x={250} />
        <Pedestal x={750} />
      </svg>
      <div className="gate-traffic">
        <svg viewBox="0 0 232 340">{[0, 170].map((y) => <path key={y} transform={`translate(0 ${y})`} d={FALLING} />)}</svg>
      </div>
      <svg className="arena-pulse" viewBox="0 0 1000 700">
        <g fill="none" stroke="#D8F6FF" strokeLinecap="round">
          <path d="M500 310 V374 M500 374 Q500 406 440 410 L360 415 M500 374 Q500 406 560 410 L640 415" strokeWidth="5" />
          <path d="M500 310 V374 M500 374 Q500 406 440 410 L360 415 M500 374 Q500 406 560 410 L640 415" strokeWidth="22" opacity=".25" />
        </g>
      </svg>
      <div className="arena-sign wood"><span>{sign}</span></div>
      <div className="rival left"><Character type="load-balancer" size={240} lit /></div>
      <div className={searching ? 'rival right unknown' : 'rival right'}><Character type="cache" size={240} lit /></div>
    </div>
  )
}

/** What everyone stands on. */
function Pedestal({ x }: { x: number }) {
  return (
    <g>
      <defs>
        <linearGradient id="gold" x2="0" y2="1"><stop stopColor="#FFF0AE" /><stop offset=".4" stopColor="#F4BF3D" /><stop offset=".75" stopColor="#C27E10" /><stop offset="1" stopColor="#EDB536" /></linearGradient>
        <linearGradient id="drum"><stop stopColor="#4C688F" /><stop offset=".3" stopColor="#C3D6EE" /><stop offset=".55" stopColor="#8FA9CB" /><stop offset="1" stopColor="#3C557A" /></linearGradient>
        <radialGradient id="pad" cy=".3"><stop stopColor="#FFFFFF" /><stop offset="1" stopColor="#B9CCE4" /></radialGradient>
      </defs>
      <ellipse cx={x + 8} cy="444" rx="130" ry="38" fill="#4A3716" opacity=".34" />
      <ellipse cx={x} cy="436" rx="116" ry="35" fill="url(#gold)" />
      <path d={`M${x - 108} 402 V430 A108 32 0 0 0 ${x + 108} 430 V402Z`} fill="url(#drum)" />
      <path d={`M${x - 108} 414 A108 32 0 0 0 ${x + 108} 414`} fill="none" stroke="#fff" strokeOpacity=".35" strokeWidth="2" />
      <ellipse cx={x} cy="402" rx="108" ry="32" fill="#fff" />
      <ellipse cx={x} cy="404" rx="106" ry="30.5" fill="url(#pad)" />
      <ellipse cx={x + 5} cy="406" rx="78" ry="20" fill="#0F2E5E" opacity=".32" />
    </g>
  )
}

/** Someone from the board on a pedestal, as large as the box around them. */
export function Stand({ type, state }: { type: string; state?: State }) {
  return (
    <div className="post" aria-hidden="true">
      <svg viewBox="100 148 300 340"><Pedestal x={250} /></svg>
      <div className="rival"><Character type={type} state={state} size={240} lit /></div>
    </div>
  )
}

const CLOUD = 'M18 56 Q2 56 4 42 Q6 30 20 31 Q22 12 42 12 Q56 12 61 23 Q68 17 78 21 Q90 25 89 37 Q104 36 105 47 Q105 57 92 56Z'

/** Everything behind the arena, from far to near. */
export function Backdrop() {
  return (
    <div className="backdrop" aria-hidden="true">
      <svg className="far" viewBox="0 0 1600 420" preserveAspectRatio="xMidYMax slice">
        <defs>
          <linearGradient id="peaks" x2="0" y2="1"><stop stopColor="#8CC4F2" /><stop offset="1" stopColor="#C6E9FC" /></linearGradient>
          <linearGradient id="peaks-near" x2="0" y2="1"><stop stopColor="#5BA6E4" /><stop offset="1" stopColor="#A5DAF6" /></linearGradient>
        </defs>
        <path d="M0 260 L120 150 L210 220 L340 90 L450 210 L560 140 L700 250 L860 120 L980 220 L1130 70 L1260 200 L1380 130 L1500 230 L1600 170 V420 H0Z" fill="url(#peaks)" />
        <path d="M340 90 L300 132 L326 126 L346 148 L364 128 L392 142Z M1130 70 L1080 124 L1112 116 L1136 142 L1158 118 L1192 134Z M860 120 L826 148 L850 146 L868 160 L896 152Z" fill="#fff" opacity=".85" />
        <path d="M0 330 L160 230 L280 310 L430 220 L600 330 L760 260 L940 340 L1090 240 L1240 320 L1400 220 L1600 320 V420 H0Z" fill="url(#peaks-near)" />
      </svg>
      {[0, 1, 2].map((n) => (
        <svg key={n} className={`cloud c${n}`} viewBox="0 0 108 62">
          <defs><linearGradient id="cloud" x2="0" y2="1"><stop offset=".3" stopColor="#fff" /><stop offset="1" stopColor="#B4D9F6" /></linearGradient></defs>
          <path d={CLOUD} fill="url(#cloud)" />
        </svg>
      ))}
      <svg className="middle" viewBox="0 0 1600 300" preserveAspectRatio="xMidYMax slice">
        <defs>
          <linearGradient id="hill-back" x2="0" y2="1"><stop stopColor="#A6E27C" /><stop offset="1" stopColor="#5DBB57" /></linearGradient>
          <linearGradient id="hill-front" x2="0" y2="1"><stop stopColor="#7ED64C" /><stop offset="1" stopColor="#2F9440" /></linearGradient>
        </defs>
        <path d="M0 110 Q200 20 430 90 T860 80 T1280 70 T1600 100 V300 H0Z" fill="url(#hill-back)" />
        <path d="M0 190 Q260 90 560 180 T1120 176 T1600 160 V300 H0Z" fill="url(#hill-front)" />
        <path d="M0 193 Q260 93 560 183 T1120 179 T1600 163" fill="none" stroke="#D4F7A6" strokeOpacity=".7" strokeWidth="4" />
      </svg>
      <svg className="near left" viewBox="0 0 300 170"><Bushes /></svg>
      <svg className="near right" viewBox="0 0 300 170"><Bushes /></svg>
    </div>
  )
}

function Bushes() {
  return (
    <>
      <defs>
        <linearGradient id="bush-back" x2="0" y2="1"><stop stopColor="#2F9450" /><stop offset="1" stopColor="#0E4A38" /></linearGradient>
        <linearGradient id="bush" x2="0" y2="1"><stop stopColor="#56BE50" /><stop offset="1" stopColor="#176041" /></linearGradient>
      </defs>
      <path d="M0 170 V60 Q24 34 52 52 Q74 22 108 48 Q136 34 150 66 Q186 62 194 98 Q232 96 238 130 Q272 134 280 170Z" fill="url(#bush-back)" />
      <path d="M0 170 V92 Q26 70 50 90 Q78 68 102 94 Q134 86 146 118 Q180 118 190 146 Q214 148 222 170Z" fill="url(#bush)" />
      <path d="M8 88 Q26 74 44 88 M62 88 Q80 76 96 92 M112 100 Q128 98 136 112" fill="none" stroke="#7FD65A" strokeOpacity=".7" strokeWidth="5" strokeLinecap="round" />
    </>
  )
}
