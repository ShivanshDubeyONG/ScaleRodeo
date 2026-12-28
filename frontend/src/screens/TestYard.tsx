import { Character } from '../board/characters.tsx'
import { APP_NAME } from '../names.ts'

const INK = '#10264A'
const CREAM = '#FFF8EA'
const BLUE = '#2F82EE'
const DARK = '#1956BE'

/** From the junction to the left station. The right one is its mirror image. */
const BRANCH = 'M500 486 H376 Q346 486 330 466'
const mirrored = 'translate(1000 0) scale(-1 1)'

/** Where designs are tested: a painted deck under a frame, two rivals at their stations, and one signal line that splits to both of them. */
export function TestYard() {
  return (
    <div className="test-yard">
      <svg viewBox="0 0 1000 640" aria-hidden="true">
        <defs>
          <clipPath id="deck-side"><path d="M90 420 V458 A410 118 0 0 0 910 458 V420 A410 118 0 0 1 90 420Z" /></clipPath>
        </defs>
        <ellipse cx="500" cy="486" rx="462" ry="122" fill="#3E9A3B" opacity=".55" />

        {/* The deck, with a striped edge like a test track */}
        <g stroke={INK} strokeWidth="6" strokeLinejoin="round">
          <path d="M90 420 V458 A410 118 0 0 0 910 458 V420Z" fill={BLUE} />
          <g clipPath="url(#deck-side)" stroke="none">
            <path d="M124 440 L128 560 H190 L184 440Z M262 440 L268 600 H344 L338 440Z M424 440 L428 620 H502 L500 440Z M586 440 L584 620 H660 L664 440Z M740 440 L734 600 H806 L812 440Z M872 440 L866 560 H920 V440Z" fill={CREAM} />
            <path d="M90 442 V470 A410 118 0 0 0 910 470 V442 A410 118 0 0 1 90 442Z" fill={INK} opacity=".16" />
          </g>
          <path d="M90 420 V458 A410 118 0 0 0 910 458 V420" fill="none" />
          <ellipse cx="500" cy="420" rx="410" ry="118" fill="#F3E9D3" />
        </g>
        <path d="M96 424 A404 112 0 0 0 904 424 A404 100 0 0 1 96 424Z" fill="#E2D4B4" />
        <ellipse cx="500" cy="416" rx="338" ry="86" fill="none" stroke="#A9CBEE" strokeWidth="8" strokeDasharray="54 26" />

        {/* The frame */}
        <g stroke={INK} strokeWidth="6" strokeLinejoin="round">
          {[112, 854].map((x) => (
            <g key={x}>
              <rect x={x} y="96" width="34" height="300" fill={BLUE} />
              <path d={`M${x + 22} 99 h9 v294 h-9Z`} fill={DARK} stroke="none" />
              <path d={`M${x} 236 h34 v34 h-34Z M${x} 304 h34 v34 h-34Z`} fill={CREAM} />
              <rect x={x - 15} y="384" width="64" height="24" rx="6" fill={CREAM} />
            </g>
          ))}
          <path d="M132 96 L186 142 L240 96 L294 142 L348 96 M868 96 L814 142 L760 96 L706 142 L652 96" fill="none" strokeWidth="16" />
          <path d="M132 96 L186 142 L240 96 L294 142 L348 96 M868 96 L814 142 L760 96 L706 142 L652 96" fill="none" stroke={BLUE} strokeWidth="6" />
          <rect x="94" y="78" width="812" height="20" rx="6" fill={BLUE} />
          <rect x="94" y="136" width="812" height="20" rx="6" fill={BLUE} />
          <path d="M100 149 H900" stroke={DARK} strokeWidth="6" />
        </g>

        {/* The signal line */}
        <g fill="none" strokeLinecap="round" strokeLinejoin="round">
          <g stroke={INK} strokeWidth="26"><path d="M500 150 V612" /><path d={BRANCH} /><path d={BRANCH} transform={mirrored} /></g>
          <g stroke="#2F9BFF" strokeWidth="14"><path d="M500 150 V612" /><path d={BRANCH} /><path d={BRANCH} transform={mirrored} /></g>
        </g>

        <g stroke={INK} strokeWidth="6" strokeLinejoin="round">
          <ellipse cx="500" cy="486" rx="34" ry="16" fill={CREAM} />
          <ellipse cx="500" cy="485" rx="15" ry="6.500" fill="#2F9BFF" strokeWidth="4" />
          <rect x="292" y="34" width="416" height="118" rx="20" fill={CREAM} />
          <path d="M296 128 H704 V132 Q704 149 688 149 H312 Q296 149 296 132Z" fill="#E8DABB" stroke="none" />
          {[290, 710].map((x) => (
            <g key={x}>
              <path d={`M${x} 156 v18`} strokeWidth="9" />
              <ellipse cx={x} cy="200" rx="17" ry="10" fill="#8FB9E6" />
              <path d={`M${x - 30} 200 L${x - 15} 174 h30 L${x + 30} 200Z`} fill={CREAM} />
              <path d={`M${x - 94} 446 v14 a94 28 0 0 0 188 0 v-14Z`} fill={BLUE} />
              <ellipse cx={x} cy="446" rx="94" ry="28" fill={CREAM} />
              <ellipse cx={x} cy="446" rx="68" ry="18" fill="#BCD6F1" stroke="none" />
            </g>
          ))}
          <g className="cone" transform="translate(-66 62)">
            <path d="M922 506 L940 440 h16 L974 506Z" fill="#FF8A2B" />
            <path d="M931 474 L936 455 h24 L965 474Z" fill={CREAM} strokeWidth="4" />
            <rect x="908" y="500" width="80" height="16" rx="6" fill="#FF8A2B" />
          </g>
        </g>
      </svg>
      <svg className="trace" viewBox="0 0 1000 640" aria-hidden="true">
        <path d="M500 612 V486 H376 Q346 486 330 466" pathLength={1} />
        <path d="M500 612 V486 H624 Q654 486 670 466" pathLength={1} />
      </svg>
      {['left', 'right'].map((side) => (
        <svg key={side} className={`answer ${side}`} viewBox="0 0 1000 640" aria-hidden="true">
          <g transform={side === 'left' ? undefined : mirrored}>
            <path d="M262 206 L196 446 A94 28 0 0 0 384 446 L318 206Z" fill="#E9FAFF" opacity=".45" />
            <ellipse cx="290" cy="201" rx="15" ry="8" fill="#fff" />
            <ellipse cx="290" cy="446" rx="81" ry="23" fill="none" stroke="#5CC9FF" strokeWidth="9" />
          </g>
        </svg>
      ))}
      <i className="signal left" />
      <i className="signal right" />
      <div className="rival left"><Character type="load-balancer" size={240} /></div>
      <div className="rival right"><Character type="cache" size={240} /></div>
      <h1>{APP_NAME}</h1>
    </div>
  )
}

const CLOUD = 'M18 56 Q2 56 4 42 Q6 30 20 31 Q22 12 42 12 Q56 12 61 23 Q68 17 78 21 Q90 25 89 37 Q104 36 105 47 Q105 57 92 56Z'

/** The land around the yard, from far to near. */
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
          <linearGradient id="hill-front" x2="0" y2="1"><stop stopColor="#7ED64C" /><stop offset="1" stopColor="#5CBF45" /></linearGradient>
        </defs>
        <path d="M0 110 Q200 20 430 90 T860 80 T1280 70 T1600 100 V300 H0Z" fill="url(#hill-back)" />
        <path d="M0 190 Q260 90 560 180 T1120 176 T1600 160 V300 H0Z" fill="url(#hill-front)" />
      </svg>
      <div className="grass" />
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
