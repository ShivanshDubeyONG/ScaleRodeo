import { type ReactNode, useEffect, useRef, useState } from 'react'
import type { Design, Rules, Second } from '../api.ts'
import { Board } from '../board/Board.tsx'
import { explain } from './explain.ts'

const MS_PER_SECOND = 350
const CHART = { width: 360, height: 72 }

const PART_NAMES = { good: 'Good', late: 'Late', old: 'Out of date', failed: 'Failed' }

const whole = (n: number) => Math.round(n).toLocaleString('en')

interface Props {
  title: string
  design: Design
  rules: Rules
  timeline: Second[]
  /** Start here and wait, instead of playing from the beginning. */
  from?: number
  /** Lets the player pick a component and do something to it at the second on screen. */
  act?: { onPick: () => void; controls: (second: number, picked?: string) => ReactNode }
}

/** Plays back what the server worked out. Nothing here is calculated beyond layout. */
export function Replay({ title, design, rules, timeline, from, act }: Props) {
  const [at, setAt] = useState(from ?? 0)
  const [playing, setPlaying] = useState(from === undefined)
  const [picked, setPicked] = useState<string>()
  const last = timeline.length - 1
  const section = useRef<HTMLElement>(null)

  useEffect(() => {
    section.current?.scrollIntoView({ block: 'start' })
  }, [])

  useEffect(() => {
    if (!playing) return
    const timer = setInterval(() => setAt((now) => Math.min(now + 1, last)), MS_PER_SECOND)
    return () => clearInterval(timer)
  }, [playing, last])

  useEffect(() => {
    if (at === last) setPlaying(false)
  }, [at, last])

  const moment = timeline[at]
  const parts = (['good', 'late', 'old', 'failed'] as const).filter((part) => part !== 'old' || timeline.some((s) => s.old > 0))
  const jump = (second: number) => {
    setPlaying(false)
    setAt(second)
  }

  return (
    <section className="replay" ref={section}>
      <div className="explain"><h2>{title}</h2>{explain(design, moment, rules)}</div>
      <Board
        design={design}
        offered={rules.offered}
        moment={moment}
        editing={act && {
          selection: picked ? { node: picked } : null,
          targets: [],
          onNode: (id) => {
            setPlaying(false) // so the second stays put while the player decides
            setPicked(id === picked ? undefined : id)
            act.onPick()
          },
          onEmpty: () => setPicked(undefined),
        }}
      />

      <div className="card">
        <div className="legend">
          {parts.map((part) => <span key={part}><i className={part} /> {PART_NAMES[part]} {whole(moment[part])}</span>)}
          <span className="clock">Second {at + 1} of {timeline.length}</span>
        </div>
        <Chart timeline={timeline} at={at} onPick={jump} />
        <div className="controls">
          <button
            type="button"
            onClick={() => {
              if (at === last) setAt(0)
              setPlaying(!playing)
            }}
          >
            {playing ? 'Pause' : at === last ? 'Replay' : 'Play'}
          </button>
          <input
            type="range"
            min={0}
            max={last}
            value={at}
            aria-label="Second"
            aria-valuetext={`Second ${at + 1}. ${explain(design, moment, rules)}`}
            onChange={(event) => jump(Number(event.target.value))}
          />
        </div>
      </div>
      {act?.controls(at, picked)}
    </section>
  )
}

/** One bar per second, split into good, late, out of date and failed. Tap one to jump there. */
function Chart({ timeline, at, onPick }: { timeline: Second[]; at: number; onPick: (second: number) => void }) {
  const tallest = Math.max(...timeline.map((s) => s.good + s.late + s.old + s.failed))
  const step = CHART.width / timeline.length
  const scale = (CHART.height - 4) / tallest

  return (
    <svg className="chart" viewBox={`0 0 ${CHART.width} ${CHART.height}`} role="img" aria-label="Requests each second">
      <rect className="cursor" x={at * step} width={step} height={CHART.height} />
      {timeline.map((s, i) => {
        let top = CHART.height
        return (
          <g key={s.second} onClick={() => onPick(i)}>
            <rect className="hit" x={i * step} width={step} height={CHART.height}>
              <title>{`Second ${i + 1}: ${whole(s.good)} good, ${whole(s.late)} late, ${whole(s.old)} out of date, ${whole(s.failed)} failed`}</title>
            </rect>
            {(['good', 'late', 'old', 'failed'] as const).map((part) => {
              const height = s[part] * scale
              top -= height
              return <rect key={part} className={part} x={i * step + 0.5} y={top} width={step - 1} height={height} />
            })}
          </g>
        )
      })}
    </svg>
  )
}
