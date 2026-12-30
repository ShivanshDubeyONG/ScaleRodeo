import { useEffect, useState } from 'react'
import { addFriend, changeProfile, type Friends, getPlayer, getProfile, type Profile, removeFriend, SignInNeeded } from '../api.ts'
import { Character } from '../board/characters.tsx'
import { BADGES, MODES, mistakeName } from '../names.ts'
import { Stand } from './ArenaScene.tsx'
import { Locked } from './Locked.tsx'
import { Host, Place } from './Place.tsx'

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
  const progress = profile?.progress
  return (
    <Place title="Profile" layout={progress ? 'split' : 'hosted'}>
      {!progress && (error || profile) && <Host type="load-balancer" state={error ? 'DOWN' : undefined} />}
      <div className="cards-column">
        {error && <><p className="card error" role="alert">{error}</p>{!name && <a className="button main" href="#/sign-in">Sign in</a>}</>}
        {profile && (progress ? <Player {...profile} progress={progress} /> : <section className="card large"><h2>{profile.name}</h2><p>This profile is private. Only friends can see it.</p></section>)}
        {profile && profile.relation !== 'YOU' && <Friendship profile={profile} reload={load} />}
        {profile?.mistakes && <Mistakes {...profile.mistakes} />}
        {profile?.settings && <Settings hidden={profile.hidden} settings={profile.settings} onChange={setProfile} />}
      </div>
      {profile && progress && (
        <div className="cards-column">
          <Recent recent={profile.recent} />
          <Badges badges={progress.badges} />
        </div>
      )}
    </Place>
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
    <div className="card friendship">
      {error && <p className="bad" role="alert">{error}</p>}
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
                {match.score ?? 'None'} to {match.opponentScore ?? 'None'}
                <small>{MODES[mode]}{match.mode === 'RANKED' && `, ${match.ratingChange < 0 ? `−${-match.ratingChange}` : `+${match.ratingChange}`}`}</small>
              </span>
            </li>
          )
        })}
      </ul>
    </section>
  )
}

function Mistakes({ matches, fewest, most }: NonNullable<Profile['mistakes']>) {
  return (
    <section className="card">
      <h2>Mistake patterns</h2>
      {most
        ? <p><strong>{mistakeName(most.reason, most.type)}</strong> showed up in {most.times} of your last {matches} matches with review data.</p>
        : matches < fewest
          ? <p>This needs {fewest} Casual or Ranked matches that both players finished. You have {matches || 'none'} so far.</p>
          : <p>Nothing went wrong twice in your last {matches} matches with review data.</p>}
      <p className="how">Only you can see this.</p>
    </section>
  )
}

type Progress = NonNullable<Profile['progress']>

function Player({ name, relation, college, ranked, progress }: Profile & { progress: Progress }) {
  const { xp, level, levelXp, xpPerLevel, xpPerStar } = progress
  return (
    <section className="card player-card">
      <div className="player-top">
        <Stand type="load-balancer" />
        <div>
          <h2>{name}</h2>
          <p>Player level {level}{college && `, ${college}`}</p>
          <div className="xp" role="progressbar" aria-label={`XP towards player level ${level + 1}`} aria-valuemin={0} aria-valuemax={xpPerLevel} aria-valuenow={levelXp}>
            <i style={{ width: `${(100 * levelXp) / xpPerLevel}%` }} />
          </div>
          <p className="how">{xpPerLevel - levelXp} XP to player level {level + 1}</p>
        </div>
      </div>
      <dl>
        <div><dt>Rating{ranked && <small> Arena {ranked.arena}</small>}</dt><dd>{ranked?.rating ?? 'None yet'}</dd></div>
        <div><dt>XP</dt><dd>{xp}</dd></div>
        <div><dt>Solo levels cleared</dt><dd>{progress.cleared} of {progress.levels}</dd></div>
        <div><dt>Stars</dt><dd>{progress.stars} of {progress.mostStars}</dd></div>
      </dl>
      {relation === 'YOU' && <p className="how">Every star on a Solo level is worth {xpPerStar} XP. Playing a level again adds XP only if you get a new star.</p>}
    </section>
  )
}

function Badges({ badges }: { badges: Progress['badges'] }) {
  return (
    <section className="card">
      <h2>Badges</h2>
      <ul className="badges">
        {badges.map(({ id, earned }) => {
          const badge = BADGES[id] ?? { name: id, meaning: '', character: 'app-server' }
          return (
            <li key={id} className={earned ? 'badge earned' : 'badge'}>
              <span className="art"><Character type={badge.character} size={64} /></span>
              <div>
                <h3>{badge.name}</h3>
                <p>{badge.meaning}</p>
                <span className="tag">{earned ? 'Earned' : 'Not yet'}</span>
              </div>
            </li>
          )
        })}
      </ul>
    </section>
  )
}
