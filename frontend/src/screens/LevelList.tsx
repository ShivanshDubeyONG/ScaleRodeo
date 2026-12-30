import { useEffect, useState } from 'react'
import { getLevels, type LevelSummary } from '../api.ts'
import { CHAPTERS } from '../names.ts'
import { Lock, Star } from './icons.tsx'
import { Host, Place } from './Place.tsx'
import { Stars } from './Stars.tsx'

export function LevelList() {
  const [levels, setLevels] = useState<LevelSummary[]>()
  const [error, setError] = useState('')
  useEffect(() => {
    getLevels().then(setLevels, (e: Error) => setError(e.message))
  }, [])

  /** Where the player stands: the first level without a star. */
  const next = levels?.find((level) => level.bestStars === 0)

  return (
    <Place title="Solo" layout="solo" right={levels && <span className="chip"><Star />{levels.reduce((sum, each) => sum + each.bestStars, 0)}/{levels.length * 3}</span>}>
      {error && <><Host type="app-server" state="DOWN" /><p className="card error" role="alert">{error}</p></>}
      {levels && [...new Set(levels.map((level) => level.chapter))].map((chapter) => (
        <section key={chapter} className="lake trim chapter">
          <h2>Chapter {chapter}: {CHAPTERS[chapter]}</h2>
          <div>
            {levels.filter((level) => level.chapter === chapter).map((level) => (
              <a key={level.id} className={level.locked ? 'level locked' : level === next ? 'level next' : 'level'} href={`#/${level.id}`}>
                <b className="number">{level.number}</b>
                <strong>{level.title}</strong>
                {level.locked
                  ? <span><Lock /> Locked</span>
                  : level.bestScore === null
                    ? <span>{level === next ? 'Play' : 'New'}</span>
                    : <span><Stars count={level.bestStars} /> Best {level.bestScore}</span>}
              </a>
            ))}
          </div>
        </section>
      ))}
    </Place>
  )
}
