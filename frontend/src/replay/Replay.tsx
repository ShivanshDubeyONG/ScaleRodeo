import { type ReactNode, useEffect, useState } from 'react'
import type { Design, Overall, Rules, Second } from '../api.ts'
import { Board } from '../board/Board.tsx'
import { NodeCard } from '../board/PartCard.tsx'
import { badgeOf, whole } from '../names.ts'
import { Side } from '../screens/Frame.tsx'
import { stats } from '../screens/Results.tsx'
import { describe, explain, worstOf } from './explain.ts'

const MS_PER_SECOND = 350
const CHART = { width: 360, height: 40 }

const PART_NAMES = { good: 'Good', late: 'Late', old: 'Old', twice: 'Done twice', unfair: 'Out of turn', failed: 'Failed', limited: 'Turned away' }
const PARTS = Object.keys(PART_NAMES) as (keyof typeof PART_NAMES)[]
const ALWAYS: string[] = ['good', 'late', 'failed']

interface Props {
  design: Design
  rules: Rules
  result: { timeline: Second[]; overall: Overall }
  /** Start here and wait, instead of playing from the beginning. A device that asks for less motion always waits. */
  from?: number
  /** Shown until the player plays on or picks something. */
  news?: { text: string; failed: boolean }
  onPick?: () => void
  /** The top bar, around the clock. */
  hud: (title: ReactNode, label: string) => ReactNode
  /** What the side shows, around the component being looked at. */
  results: (component: ReactNode) => ReactNode
  sideButtons: ReactNode
  /** The buttons in the panel, for the second and the component on screen. */
  buttons: (second: number, picked?: string) => ReactNode
}

/** Plays back what the server worked out. Nothing here is calculated beyond layout. */
export function Replay({ design, rules, result, from, news, onPick, hud, results, sideButtons, buttons }: Props) {
  const { timeline } = result
  const [at, setAt] = useState(from ?? 0)
  const [playing, setPlaying] = useState(() => from === undefined && !matchMedia('(prefers-reduced-motion: reduce)').matches)
  const [picked, setPicked] = useState<string>()
  const last = timeline.length - 1

  useEffect(() => {
    if (!playing) return
    const timer = setInterval(() => setAt((now) => Math.min(now + 1, last)), MS_PER_SECOND)
    return () => clearInterval(timer)
  }, [playing, last])

  useEffect(() => {
    if (at === last) setPlaying(false)
  }, [at, last])

  const moment = timeline[at]
  const parts = PARTS.filter((part) => ALWAYS.includes(part) || timeline.some((s) => s[part] > 0))
  // Where people or tasks wait for their turn, waiting is shown next to being lost, because it is not the same.
  const lines = moment.components.filter((c) => c.line)
  const nameOf = (part: keyof typeof PART_NAMES) => (part === 'failed' && lines.length ? 'Lost' : PART_NAMES[part])
  const looking = moment.components.find((c) => c.id === picked)
  const fresh = news && (news.failed || (!playing && !picked && at === (from ?? 0)))
  const words = fresh ? news.text : looking ? describe(design, looking, rules) : explain(design, moment, rules)
  const shown = looking ?? worstOf(moment)

  return (
    <>
      {hud(`${Math.floor((at + 1) / 60)}:${String((at + 1) % 60).padStart(2, '0')}`, `Second ${at + 1} of ${timeline.length}`)}

      <div className="stage replay">
        <Board
          design={design}
          offered={rules.offered}
          moment={moment}
          badge={(component) => badgeOf(rules, component)}
          editing={{
            selection: picked ? { node: picked } : null,
            targets: [],
            onNode: (id) => {
              setPlaying(false) // so the second stays put while the player looks
              setPicked(id === picked ? undefined : id)
              onPick?.()
            },
            onEmpty: () => setPicked(undefined),
          }}
        />
      </div>

      <Side buttons={sideButtons}>
        {results(<NodeCard design={design} rules={rules} id={shown.id} second={shown} />)}
      </Side>

      <div className="panel watch">
        <p className={news?.failed ? 'explain failed' : 'explain'} role={fresh ? 'status' : undefined}>{words}</p>
        <div className="player">
          <button
            type="button"
            className="play"
            aria-label={playing ? 'Pause' : at === last ? 'Replay' : 'Play'}
            onClick={() => {
              if (at === last) setAt(0)
              setPlaying(!playing)
            }}
          >
            <svg viewBox="0 0 24 24" width="24" height="24" aria-hidden="true">
              <path d={playing ? 'M5 3h5v18H5zM14 3h5v18h-5z' : 'M6 3l15 9-15 9z'} />
            </svg>
          </button>
          <div className="track-box">
            <div className="legend">
              {parts.map((part) => <span key={part}><i className={part} /> {nameOf(part)} {whole(moment[part])}</span>)}
              {lines.length > 0 && <span><i /> Waiting {whole(lines.reduce((sum, c) => sum + c.waiting, 0))}</span>}
            </div>
            <div className="scrub">
              <Chart timeline={timeline} at={at} />
              <input
                type="range"
                min={0}
                max={last}
                value={at}
                aria-label="Second"
                aria-valuetext={`Second ${at + 1}. ${explain(design, moment, rules)}`}
                onChange={(event) => {
                  setPlaying(false)
                  setAt(Number(event.target.value))
                }}
              />
            </div>
          </div>
        </div>
        <dl className="stats">
          {stats(rules, result.overall).slice(0, 3).map(({ name, value, bad }) => (
            <div key={name}><dt>{name}</dt><dd className={bad ? 'bad' : ''}>{value}</dd></div>
          ))}
        </dl>
        <div className="buttons">{buttons(at, picked)}</div>
      </div>
    </>
  )
}

/** One bar per second, split into good, late, out of date and failed. The slider on top of it picks the second. */
function Chart({ timeline, at }: { timeline: Second[]; at: number }) {
  const tallest = Math.max(...timeline.map((s) => PARTS.reduce((sum, part) => sum + s[part], 0)))
  const step = CHART.width / timeline.length
  const scale = (CHART.height - 3) / tallest

  return (
    <svg className="chart" viewBox={`0 0 ${CHART.width} ${CHART.height}`} preserveAspectRatio="none" role="img" aria-label="Requests each second">
      {timeline.map((s, i) => {
        let top = CHART.height
        return PARTS.map((part) => {
          const height = s[part] * scale
          top -= height
          return height > 0 && <rect key={`${s.second} ${part}`} className={part} x={i * step + 0.4} y={top} width={step - 0.8} height={height} />
        })
      })}
      <rect className="cursor" x={at * step + step / 2 - 1.5} width={3} height={CHART.height} />
    </svg>
  )
}
