import { useEffect, useState } from 'react'
import { getLevels, type LevelSummary } from '../api.ts'
import { CHAPTERS } from '../names.ts'
import { Lock } from './Locked.tsx'
import { Stars } from './Stars.tsx'

export function LevelList() {
  const [levels, setLevels] = useState<LevelSummary[]>()
  const [error, setError] = useState('')
  useEffect(() => {
    getLevels().then(setLevels, (e: Error) => setError(e.message))
  }, [])

  return (
    <main className="home">
      <header className="hud">
        <a className="back" href="#/">‹ Home</a>
        <h1>Solo</h1>
      </header>
      <div className="lists">
        {error && <p className="card error" role="alert">{error}</p>}
        {levels && [...new Set(levels.map((level) => level.chapter))].map((chapter) => {
          const own = levels.filter((level) => level.chapter === chapter)
          return (
            <div key={chapter} className="chapter">
              <h3 className="on-sky">Chapter {chapter}: {CHAPTERS[chapter]}</h3>
              {own.map((level) => (
                <a key={level.id} className={level.locked ? 'card level locked' : 'card level'} href={`#/${level.id}`}>
                  <b className="number">{level.number}</b>
                  <strong>{level.title}</strong>
                  {level.locked
                    ? <span><Lock /> Locked</span>
                    : level.bestScore === null
                      ? <span>New</span>
                      : <span><Stars count={level.bestStars} /> Best {level.bestScore}</span>}
                </a>
              ))}
            </div>
          )
        })}
      </div>
    </main>
  )
}
