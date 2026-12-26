import { useEffect, useState } from 'react'
import { getLevels, type LevelSummary } from '../api.ts'
import { Stars } from './Stars.tsx'

export function LevelList() {
  const [levels, setLevels] = useState<LevelSummary[]>()
  const [error, setError] = useState('')

  useEffect(() => {
    getLevels().then(setLevels, (e: Error) => setError(e.message))
  }, [])

  return (
    <main>
      <h1>Levels</h1>
      {error && <p className="error" role="alert">{error}</p>}
      {levels?.map((level) => (
        <a key={level.id} className="card level" href={`#/${level.id}`}>
          <strong>{level.number}. {level.title}</strong>
          {level.bestScore === null ? <span>Not played yet</span> : <span><Stars count={level.bestStars} /> Best {level.bestScore}</span>}
        </a>
      ))}
      <h1>Simulation</h1>
      <a className="card level" href="#/simulate">
        <strong>Build anything, then break it</strong>
        <span>No budget</span>
      </a>
    </main>
  )
}
