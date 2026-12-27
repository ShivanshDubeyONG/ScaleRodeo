import { useEffect, useState } from 'react'
import { getProfile, type Profile } from '../api.ts'
import { Character } from '../board/characters.tsx'
import { BADGES } from '../names.ts'

/** Only ever the profile of whoever is signed in. */
export function ProfileScreen() {
  const [profile, setProfile] = useState<Profile>()
  const [error, setError] = useState('')

  useEffect(() => {
    getProfile().then(setProfile, (e: Error) => setError(e.message))
  }, [])

  return (
    <main>
      <header className="hud">
        <a className="back" href="#/">‹ Levels</a>
        <h1>Profile</h1>
      </header>
      <div className="profile">
        {error && <><p className="card error" role="alert">{error}</p><a className="button main" href="#/sign-in">Sign in</a></>}
        {profile && <Details {...profile} />}
      </div>
    </main>
  )
}

function Details({ name, progress }: Profile) {
  const { xp, level, levelXp, xpPerLevel, xpPerStar } = progress
  return (
    <>
      <section className="card">
        <div className="player-top">
          <b className="number" aria-hidden="true">{level}</b>
          <div>
            <h2>{name}</h2>
            <p>Player level {level}</p>
          </div>
        </div>
        <div className="xp" role="progressbar" aria-label={`XP towards player level ${level + 1}`} aria-valuemin={0} aria-valuemax={xpPerLevel} aria-valuenow={levelXp}>
          <i style={{ width: `${(100 * levelXp) / xpPerLevel}%` }} />
        </div>
        <p className="how">{xpPerLevel - levelXp} XP to player level {level + 1}</p>
        <dl>
          <div><dt>XP</dt><dd>{xp}</dd></div>
          <div><dt>Solo levels cleared</dt><dd>{progress.cleared} of {progress.levels}</dd></div>
          <div><dt>Stars</dt><dd>{progress.stars} of {progress.mostStars}</dd></div>
        </dl>
        <p className="how">Every star on a Solo level is worth {xpPerStar} XP. Playing a level again adds XP only if you get a new star.</p>
      </section>
      <section>
        <h2 className="on-sky">Badges</h2>
        <ul className="badges">
          {progress.badges.map(({ id, earned }) => {
            const badge = BADGES[id] ?? { name: id, meaning: '', character: 'app-server' }
            return (
              <li key={id} className={earned ? 'card badge earned' : 'card badge'}>
                <span className="art"><Character type={badge.character} size={72} /></span>
                <div>
                  <span className="tag">{earned ? 'Earned' : 'Not yet'}</span>
                  <h3>{badge.name}</h3>
                  <p>{badge.meaning}</p>
                </div>
              </li>
            )
          })}
        </ul>
      </section>
    </>
  )
}
