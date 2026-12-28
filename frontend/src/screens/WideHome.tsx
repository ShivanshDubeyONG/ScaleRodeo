import type { ReactNode } from 'react'
import type { Account, LevelSummary, Mode, State } from '../api.ts'
import { Character } from '../board/characters.tsx'
import { Hills, Tree } from '../board/Scenery.tsx'
import { APP_NAME, CHAPTERS, MODES } from '../names.ts'
import { Lock } from './Locked.tsx'
import { Stars } from './Stars.tsx'

const INK = '#10264A'
interface Props {
  levels?: LevelSummary[]
  account?: Account
  /** Requests and challenges from friends that wait for an answer. */
  waiting: number
  error: string
  leave: () => void
}

/** The homepage where there is room for it: 1v1 next to Solo, and the other modes in a row below. */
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
      <div className="home-panels">
        <section className="versus-panel">
          <div className="panel-head"><h2>1v1</h2></div>
          <Arena />
          <div className="ways">
            <Way mode="casual" action="Play 1v1" />
            <Way mode="ranked" action="Play for rating" locked={guest} />
          </div>
        </section>
        <section className="solo-panel">
          <div className="panel-head">
            <h2>Solo</h2>
            {next && (
              <a className="button up-next" href={`#/${next.id}`}>
                <b>{next.number}</b>
                <span><small>{next.locked ? <><Lock /> Sign in for the next level</> : 'Next level'}</small>{next.title}</span>
                <i aria-hidden="true">›</i>
              </a>
            )}
          </div>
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

/** Two rivals on one board, with the same traffic running into both, as in the match itself. */
function Arena() {
  const pipe = 'M220 9 V50 M124 150 V64 Q124 50 138 50 H302 Q316 50 316 64 V150'
  return (
    <svg className="arena" viewBox="0 0 440 236" aria-hidden="true">
      <rect x={2} y={8} width={436} height={226} rx={30} fill="#B8733A" stroke={INK} strokeWidth={3} />
      <rect x={2} y={2} width={436} height={226} rx={30} fill="#7FD648" stroke={INK} strokeWidth={3} />
      <rect x={14} y={14} width={412} height={202} rx={20} fill="#F7E2AE" />
      <path d="M72 14 V216 M146 14 V216 M220 14 V216 M294 14 V216 M368 14 V216 M14 41 H426 M14 115 H426 M14 189 H426" stroke="#EBCF92" strokeWidth={2} />
      <path className="pipe-edge" d={pipe} strokeWidth={22} />
      <path className="pipe open" d={pipe} strokeWidth={16} />
      <path className="dots" d="M220 9 V50 H138 Q124 50 124 64 V150 M220 50 H302 Q316 50 316 64 V150" strokeWidth={7} />
      <Tree x={36} y={42} size={0.9} />
      <Tree x={404} y={42} size={0.9} />
      <g className="cast">
        {['load-balancer', 'cache'].map((type, i) => (
          <g key={type} transform={`translate(${i ? 316 : 124} 184)`}>
            <ellipse className="base" cy={7} rx={54} ry={18} />
            <ellipse className="stand" rx={54} ry={18} />
            <Character type={type} size={134} x={-67} y={-121} />
          </g>
        ))}
      </g>
      <circle cx={226} cy={132} r={21} fill="#fff" stroke={INK} strokeWidth={3} />
      <text x={226} y={138} fontSize={16}>VS</text>
    </svg>
  )
}

/** One kind of match, with its name above the button that starts it. */
function Way({ mode, action, locked }: { mode: Mode; action: string; locked?: boolean }) {
  const label = locked ? 'Sign in to play' : action
  return (
    <div>
      <h3>{MODES[mode]}</h3>
      <a className={mode === 'casual' ? 'button main' : 'button'} href={`#/${mode}`} aria-label={`${MODES[mode]}. ${label}`}>{locked && <Lock />}{label}</a>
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
