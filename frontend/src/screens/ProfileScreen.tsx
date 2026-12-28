import { useEffect, useState } from 'react'
import { addFriend, changeProfile, type Friends, getPlayer, getProfile, type Profile, removeFriend, SignInNeeded } from '../api.ts'
import { Character } from '../board/characters.tsx'
import { BADGES, MODES } from '../names.ts'
import { Locked } from './Locked.tsx'

/** Someone else's profile, or without a name the player's own. */
export function ProfileScreen({ name }: { name?: string }) {
  const [profile, setProfile] = useState<Profile>()
  const [error, setError] = useState('')
  const [locked, setLocked] = useState(false)
  const load = () => (name ? getPlayer(name) : getProfile()).then(setProfile)

  useEffect(() => {
    load().catch((e: Error) => (e instanceof SignInNeeded ? setLocked(true) : setError(e.message)))
  }, [])

  if (locked) return <Locked to={`players/${name}`} />
  return (
    <main>
      <header className="hud">
        <a className="back" href="#/">‹ {name ? 'Home' : 'Levels'}</a>
        <h1>Profile</h1>
      </header>
      <div className="profile">
        {error && <><p className="card error" role="alert">{error}</p>{!name && <a className="button main" href="#/sign-in">Sign in</a>}</>}
        {profile?.progress && <Details {...profile} progress={profile.progress} />}
        {profile && !profile.progress && <section className="card"><h2>{profile.name}</h2><p>This profile is private. Only friends can see it.</p></section>}
        {profile && profile.relation !== 'YOU' && <Friendship profile={profile} reload={load} />}
        {profile?.settings && <Settings hidden={profile.hidden} settings={profile.settings} onChange={setProfile} />}
      </div>
    </main>
  )
}

/** Asking, answering and ending. */
function Friendship({ profile: { name, relation }, reload }: { profile: Profile; reload: () => Promise<void> }) {
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState('')

  function change(what: (name: string) => Promise<Friends>) {
    setBusy(true)
    setError('')
    what(name).then(reload).catch((e: Error) => setError(e.message)).finally(() => setBusy(false))
  }
  const add = (text: string) => <button type="button" className="main" disabled={busy} onClick={() => change(addFriend)}>{text}</button>
  const remove = (text: string) => <button type="button" disabled={busy} onClick={() => change(removeFriend)}>{text}</button>

  return (
    <div className="friendship">
      {error && <p className="card error" role="alert">{error}</p>}
      {relation === 'NONE' && add('Add friend')}
      {relation === 'SENT' && <><p>You asked {name} to be your friend.</p>{remove('Take back')}</>}
      {relation === 'RECEIVED' && <><p>{name} wants to be your friend.</p>{add('Accept')}{remove('No')}</>}
      {relation === 'FRIENDS' && <><p>You are friends.</p>{remove('Remove friend')}</>}
    </div>
  )
}

interface SettingsProps {
  hidden: boolean
  settings: NonNullable<Profile['settings']>
  onChange: (profile: Profile) => void
}

/** Every change is saved at once. */
function Settings({ hidden, settings, onChange }: SettingsProps) {
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState('')

  function change(nowHidden: boolean, college: string | null) {
    setBusy(true)
    setError('')
    changeProfile(nowHidden, college).then(onChange, (e: Error) => setError(e.message)).finally(() => setBusy(false))
  }

  return (
    <section className="card settings">
      <h2>Settings</h2>
      <label className="check">
        <input type="checkbox" checked={hidden} disabled={busy} onChange={(e) => change(e.target.checked, settings.college)} />
        <span><strong>Private profile</strong> Only friends can open it, and you are only on their leaderboards.</span>
      </label>
      <label>
        <strong>College</strong>
        <select value={settings.college ?? ''} disabled={busy} onChange={(e) => change(hidden, e.target.value || null)}>
          <option value="">None</option>
          {settings.colleges.map(({ id, name }) => <option key={id} value={id}>{name}</option>)}
        </select>
      </label>
      {error && <p className="bad" role="alert">{error}</p>}
    </section>
  )
}

function Recent({ recent }: { recent: Profile['recent'] }) {
  return (
    <section className="card">
      <h2>Recent matches</h2>
      {recent.length === 0 && <p>None yet.</p>}
      <ul className="people">
        {recent.map((match, i) => {
          const what = `${{ WIN: 'Won against', LOSS: 'Lost to', DRAW: 'Draw with' }[match.outcome]} ${match.opponent}`
          const mode = match.mode === 'RANKED' ? 'ranked' : 'casual'
          return (
            <li key={match.id ?? i}>
              {match.id ? <a href={`#/${mode}/${match.id}`}>{what}</a> : <strong>{what}</strong>}
              <span>
                {match.score ?? 'None'} to {match.opponentScore}
                <small>{MODES[mode]}{match.mode === 'RANKED' && `, ${match.ratingChange < 0 ? `−${-match.ratingChange}` : `+${match.ratingChange}`}`}</small>
              </span>
            </li>
          )
        })}
      </ul>
    </section>
  )
}

function Details({ name, relation, college, ranked, recent, progress }: Profile & { progress: NonNullable<Profile['progress']> }) {
  const { xp, level, levelXp, xpPerLevel, xpPerStar } = progress
  return (
    <>
      <section className="card">
        <div className="player-top">
          <b className="number" aria-hidden="true">{level}</b>
          <div>
            <h2>{name}</h2>
            <p>Player level {level}{college && `, ${college}`}</p>
          </div>
        </div>
        <div className="xp" role="progressbar" aria-label={`XP towards player level ${level + 1}`} aria-valuemin={0} aria-valuemax={xpPerLevel} aria-valuenow={levelXp}>
          <i style={{ width: `${(100 * levelXp) / xpPerLevel}%` }} />
        </div>
        <p className="how">{xpPerLevel - levelXp} XP to player level {level + 1}</p>
        <dl>
          <div><dt>Rating{ranked && <small> Arena {ranked.arena}</small>}</dt><dd>{ranked?.rating ?? 'None yet'}</dd></div>
          <div><dt>XP</dt><dd>{xp}</dd></div>
          <div><dt>Solo levels cleared</dt><dd>{progress.cleared} of {progress.levels}</dd></div>
          <div><dt>Stars</dt><dd>{progress.stars} of {progress.mostStars}</dd></div>
        </dl>
        {relation === 'YOU' && <p className="how">Every star on a Solo level is worth {xpPerStar} XP. Playing a level again adds XP only if you get a new star.</p>}
      </section>
      <Recent recent={recent} />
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
