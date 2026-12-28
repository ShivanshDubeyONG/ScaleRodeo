import { useLayoutEffect, useRef, useState, type ReactNode } from 'react'
import type { Account, LevelSummary, Mode, State } from '../api.ts'
import { Character } from '../board/characters.tsx'
import { Hills, Tree } from '../board/Scenery.tsx'
import { APP_NAME, CHAPTERS, MODES } from '../names.ts'
import { Lock } from './Locked.tsx'
import { Stars } from './Stars.tsx'

const INK = '#10264A'
const LAND = {
  casual: { grass: '#7FD648', sand: '#F7E2AE', edge: '#E2BF78', lines: '#EBCF92' },
  ranked: { grass: '#FFB347', sand: '#FFE6C4', edge: '#F0BC80', lines: '#F7D3A6' },
}

interface Props {
  levels?: LevelSummary[]
  account?: Account
  /** Requests and challenges from friends that wait for an answer. */
  waiting: number
  error: string
  leave: () => void
}

/** The homepage where there is room for it: two islands to play a match on, then Solo with the rest next to it. */
export function WideHome({ levels, account, waiting, error, leave }: Props) {
  const guest = !!account && !account.name
  const next = levels?.find((level) => level.bestStars === 0)
  const chapters = [...new Set(levels?.map((level) => level.chapter))]

  return (
    <main className="wide-home">
      <Hills />
      <header>
        <h1>{APP_NAME}</h1>
        <nav aria-label="Account">
          {account && (account.name
            ? <><a className="button who" href="#/profile"><span>{account.name}</span><b>Profile</b></a><button type="button" onClick={leave}>Sign out</button></>
            : <a className="button" href="#/sign-in">Sign in</a>)}
        </nav>
      </header>
      <div className="places">
        <Place mode="casual" rivals={['load-balancer', 'cache']} open action="Play 1v1" />
        <Place mode="ranked" rivals={['cdn', 'rate-limiter']} open={!guest} action={guest ? 'Sign in to play' : 'Play for rating'} />
      </div>
      <div className="below">
        <section className="solo-panel">
          <h2>Solo</h2>
          {next && (
            <a className="button up-next" href={`#/${next.id}`}>
              <b>{next.number}</b>
              <span><small>{next.locked ? <><Lock /> Sign in for the next level</> : 'Next level'}</small>{next.title}</span>
              <i aria-hidden="true">›</i>
            </a>
          )}
          {error && <p className="card error" role="alert">{error}</p>}
          <div className="tracks">
            {chapters.map((chapter) => {
              const own = levels!.filter((level) => level.chapter === chapter)
              return (
                <section key={chapter}>
                  <h3>{CHAPTERS[chapter]} <small>{own.reduce((sum, level) => sum + level.bestStars, 0)}/{own.length * 3} stars</small></h3>
                  <div className="steps">{own.map((level) => <Step key={level.id} level={level} next={level === next} />)}</div>
                </section>
              )
            })}
          </div>
        </section>
        <nav className="tiles" aria-label="More to play">
          <Tile to="daily" name="Daily Bug" type="app-server" state="DOWN" family="compute" locked={guest}>One try</Tile>
          <Tile to="simulate" name="Simulation" type="database" state="STRUGGLING" family="protection" locked={guest}>No budget</Tile>
          <Tile to="friends" name="Friends" type="read-replica" family="storage" locked={guest}>{waiting > 0 ? <b className="tag new">{waiting} new</b> : 'Add one'}</Tile>
          <Tile to="leaderboard" name="Leaderboard" type="object-storage" family="messaging" locked={guest}>Best ratings</Tile>
        </nav>
      </div>
    </main>
  )
}

/** An island for one kind of match, and all of it is the way in. The same traffic runs into two rivals, as in the match itself. */
function Place({ mode, rivals, open, action }: { mode: Mode; rivals: string[]; open: boolean; action: string }) {
  const pipe = 'M300 40 V88 M116 172 V102 Q116 88 130 88 H470 Q484 88 484 102 V172'
  return (
    <a className="place" href={`#/${mode}`} aria-label={`${MODES[mode]}. ${action}`}>
      <Ground {...LAND[mode]} />
      <svg className="duel" viewBox="0 0 600 236" aria-hidden="true">
        <path className="pipe-edge" d={pipe} strokeWidth={22} />
        <path className={open ? 'pipe open' : 'pipe'} d={pipe} strokeWidth={16} />
        {open && <path className="dots" d="M300 40 V88 H130 Q116 88 116 102 V172 M300 88 H470 Q484 88 484 102 V172" strokeWidth={7} />}
        <path d="M212 56 V20 Q300 -4 388 20 V56 h-22 V43 H234 V56Z" fill="#2F8CFF" stroke={INK} strokeWidth={3} strokeLinejoin="round" />
        <text x={300} y={34} fontSize={22}>{MODES[mode]}</text>
        <g className="cast">
          {rivals.map((type, i) => (
            <g key={type} transform={`translate(${i ? 484 : 116} 196)`}>
              <ellipse className="base" cy={7} rx={52} ry={18} />
              <ellipse className="stand" rx={52} ry={18} />
              <Character type={type} size={128} x={-64} y={-116} />
            </g>
          ))}
        </g>
        <circle cx={300} cy={150} r={21} fill="#fff" stroke={INK} strokeWidth={3} />
        <text className="versus-word" x={300} y={156} fontSize={16}>VS</text>
      </svg>
      <span className={mode === 'casual' ? 'button main' : 'button'}>{!open && <Lock />}{action}</span>
    </a>
  )
}

function Ground({ grass, sand, edge, lines }: (typeof LAND)['casual']) {
  const frame = useRef<HTMLDivElement>(null)
  const [{ w, h }, setRoom] = useState({ w: 0, h: 0 })
  useLayoutEffect(() => {
    const element = frame.current!
    const measure = () => setRoom({ w: element.clientWidth, h: element.clientHeight })
    measure()
    const watcher = new ResizeObserver(measure)
    watcher.observe(element)
    return () => watcher.disconnect()
  }, [])
  const across = Math.max(0, Math.floor((w - 60) / 74))
  const down = Math.max(0, Math.floor((h - 110) / 74) + 1)
  return (
    <div className="ground" ref={frame} aria-hidden="true">
      {w > 100 && h > 100 && (
        <svg width={w} height={h}>
          <rect x={2} y={10} width={w - 4} height={h - 12} rx={40} fill="#B8733A" stroke={INK} strokeWidth={3} />
          <rect x={2} y={2} width={w - 4} height={h - 12} rx={40} fill={grass} stroke={INK} strokeWidth={3} />
          <rect x={22} y={26} width={w - 44} height={h - 56} rx={28} fill={edge} />
          <rect x={22} y={22} width={w - 44} height={h - 56} rx={28} fill={sand} />
          <g stroke={lines} strokeWidth={2}>
            {Array.from({ length: across }, (_, i) => <path key={i} d={`M${w / 2 + (i - (across - 1) / 2) * 74} 23 V${h - 35}`} />)}
            {Array.from({ length: down }, (_, i) => <path key={i} d={`M23 ${64 + i * 74} H${w - 23}`} />)}
          </g>
          <Tree x={26} y={h * 0.3} size={0.9} />
          <Tree x={w - 24} y={h * 0.36} size={0.9} />
        </svg>
      )}
    </div>
  )
}

/** A level as a small button. Its title and best score show on hover and focus, and are always in its name. */
function Step({ level, next }: { level: LevelSummary; next: boolean }) {
  const status = level.locked ? 'Sign in to play' : level.bestScore === null ? 'New' : `Best ${level.bestScore}`
  const kind = level.locked ? 'locked' : next ? 'next' : level.bestStars > 0 ? 'won' : ''
  return (
    <a className={`step ${kind}`} href={`#/${level.id}`} aria-label={`Level ${level.number}: ${level.title}. ${level.locked ? 'Locked. ' : ''}${status}${level.bestScore === null ? '' : `, ${level.bestStars} of 3 stars`}`}>
      {level.number}
      {level.locked ? <Lock /> : <Stars count={level.bestStars} size={14} />}
      <span className="tip"><strong>{level.title}</strong>{status}</span>
    </a>
  )
}

function Tile({ to, name, type, state, family, locked, children }: { to: string; name: string; type: string; state?: State; family: string; locked: boolean; children: ReactNode }) {
  return (
    <a className={`tile ${family}`} href={`#/${to}`}>
      <Character type={type} state={state} size={52} />
      <strong>{name}</strong>
      <small>{locked ? <><Lock /> Sign in</> : children}</small>
    </a>
  )
}
