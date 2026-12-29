import { type ReactNode, useRef, useState } from 'react'
import { type Attack, attackInMatch, type Match, type Mode, type Played } from '../api.ts'
import { Board } from '../board/Board.tsx'
import { attackName } from '../names.ts'
import { Hud, Side } from './Frame.tsx'
import { goal, Waiting } from './LevelScreen.tsx'
import { percent } from './Results.tsx'

interface Props {
  mode: Mode
  match: Match
  clock: string
  /** What the opponent is doing. */
  news: ReactNode
  onMatch: (match: Match) => void
  refresh: () => Promise<void>
}

const MEANINGS = {
  SPIKE: 'More of everything at once',
  HOT_KEY: 'Everyone asks for one record',
  KILL: 'It is gone for a while',
  SLOW: 'It answers, but slowly',
}

const same = (one: Attack, other: Attack) => one.effect === other.effect && one.node === other.node

/** Both designs are in, and each player attacks the other's. Every tap is saved, and only being ready is final. */
export function Attacks({ mode, match, clock, news, onMatch, refresh }: Props) {
  const { attack, problem, opponent, design: own } = match
  const [chosen, setChosen] = useState(attack?.chosen ?? [])
  const [node, setNode] = useState<string>()
  const [mine, setMine] = useState(false)
  const [open, setOpen] = useState(false)
  const [error, setError] = useState('')
  /** One after the other, so an older choice cannot arrive last. */
  const saving = useRef<Promise<unknown>>(Promise.resolve())
  if (!attack || !own) return <Waiting error="" />
  const { count, design, options, ready } = attack

  function save(next: Attack[], final = false) {
    setChosen(next)
    setError('')
    saving.current = saving.current.then(() => attackInMatch(mode, match.id, next, final)).then((latest) => {
      if (final) onMatch(latest)
    }).catch((e: Error) => {
      setError(e.message)
      return refresh().catch(() => undefined) // the time may be up
    })
  }
  const isChosen = (each: Attack) => chosen.some((other) => same(each, other))
  const names = chosen.map((each) => attackName(design, each)).join(' and ')
  const offered = options.filter((each) => each.node === null || each.node === node || isChosen(each))

  return (
    <main className={open ? 'frame open' : 'frame'}>
      <Hud
        title={clock}
        label={`${clock} left to choose attacks`}
        right={news}
        goal={goal(problem)}
        detail={mine ? 'Your design' : `${opponent.name}'s design`}
        open={open}
        onToggle={() => setOpen(!open)}
      />
      <div className="stage">
        <Board
          key={String(mine)}
          design={mine ? own : design}
          offered={problem.offered}
          editing={mine || ready ? undefined : {
            selection: node ? { node } : null,
            targets: chosen.flatMap((each) => each.node ?? []),
            onNode: (id) => setNode(id === node || id === 'users' ? undefined : id),
            onEmpty: () => setNode(undefined),
          }}
        />
      </div>
      <Side buttons={<button type="button" className="main" onClick={() => setOpen(false)}>Choose attacks</button>}>
        <section className="card brief">
          <h2>Attack {opponent.name}'s design</h2>
          <p>Both designs are final now. Choose {count} attacks on {opponent.name}'s, while {opponent.name} chooses {count} on yours. Neither of you sees the other's before they run.</p>
          <p>Your design is worth {100 - attack.points} of the 100 points. The other {attack.points} are for the requests it still answers well under attack.</p>
        </section>
      </Side>
      <div className="panel">
        <p className="count" role="status">
          <strong>{chosen.length} of {count} chosen{chosen.length > 0 && ':'}</strong> {names || 'What is missing is drawn for you.'}
        </p>
        {ready ? <p className="note">Your attacks are final. They run when {opponent.name} is ready too, or in {clock}.</p> : (
          <div className="variants attacks" role="group" aria-label="Attacks">
            {offered.map((each) => (
              <button key={`${each.effect} ${each.node}`} type="button" aria-pressed={isChosen(each)} disabled={!isChosen(each) && chosen.length === count} onClick={() => save(isChosen(each) ? chosen.filter((other) => !same(each, other)) : [...chosen, each])}>
                <span>{attackName(design, each)}</span>
                <small>{MEANINGS[each.effect]}</small>
              </button>
            ))}
          </div>
        )}
        {!ready && <p className={error ? 'note failed' : 'note'} role={error ? 'alert' : undefined}>{error || (node
          ? offered.some((each) => each.node === node) ? 'Tap another part to attack that one.' : 'There is only one of these, so nobody can attack it.'
          : `Tap a part of ${opponent.name}'s design to attack it.`)}</p>}
        <div className="buttons">
          <button type="button" onClick={() => { setMine(!mine); setNode(undefined) }}>{mine ? `${opponent.name}'s design` : 'Your design'}</button>
          {!ready && <button type="button" className="main" disabled={chosen.length < count} onClick={() => save(chosen, true)}>Attack</button>}
        </div>
      </div>
    </main>
  )
}

/** What the attacks did to one design, on the result of the match. */
export function AttackReport({ side, title, watching, onWatch }: { side: Played; title: string; watching: boolean; onWatch: () => void }) {
  const { attacked, design } = side
  if (!attacked) return null
  return (
    <details className="challenge">
      <summary>{title}: {Math.round(attacked.points)} of {attacked.most} points</summary>
      <ol className="answers">
        {attacked.hits.map((hit) => (
          <li key={`${hit.effect} ${hit.node}`}>
            <strong>{attackName(design, hit)}</strong> Seconds {hit.from + 1} to {hit.to}.
            <small>{percent(hit.survived)} good answers meanwhile.</small>
          </li>
        ))}
      </ol>
      <button type="button" onClick={onWatch}>{watching ? 'Watch the final test' : 'Watch the attacks'}</button>
    </details>
  )
}
