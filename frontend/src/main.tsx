import { useEffect, useState } from 'react'
import { createRoot } from 'react-dom/client'
import { AccountScreen } from './screens/AccountScreen.tsx'
import { ChallengeScreen } from './screens/ChallengeScreen.tsx'
import { DailyScreen } from './screens/DailyScreen.tsx'
import { FriendsScreen } from './screens/FriendsScreen.tsx'
import { LeaderboardScreen } from './screens/LeaderboardScreen.tsx'
import { Home } from './screens/Home.tsx'
import { LevelList } from './screens/LevelList.tsx'
import { LevelScreen } from './screens/LevelScreen.tsx'
import { LobbyScreen } from './screens/LobbyScreen.tsx'
import { MatchScreen } from './screens/MatchScreen.tsx'
import { ProfileScreen } from './screens/ProfileScreen.tsx'
import { SimulationScreen } from './screens/SimulationScreen.tsx'
import { StoriesScreen } from './screens/StoriesScreen.tsx'
import './theme.css'
import './styles.css'

/** The address is "#/" for the home page, "#/solo" for the Solo levels and "#/simulate" for Simulation, "#/casual" and "#/ranked" for the two kinds of match and "#/casual/<match id>" for one of them, "#/daily" for Daily Bug, "#/sign-up", "#/sign-in" and "#/profile" for accounts, "#/friends", "#/players/<name>" and "#/leaderboard/<which>" for other players, "#/challenge/<match id>" for a challenge, "#/stories" for the stories and "#/<level id>" for a level, so a reload stays where it was. Signing in can say where to go next, as in "#/sign-in?next=solo-7". */
function App() {
  const [hash, setHash] = useState(location.hash)
  useEffect(() => {
    const update = () => setHash(location.hash)
    addEventListener('hashchange', update)
    return () => removeEventListener('hashchange', update)
  }, [])
  const [id, query] = hash.replace(/^#\/?/, '').split('?')
  const next = new URLSearchParams(query).get('next')?.match(/^[\w/-]+$/)?.[0] ?? ''

  if (!id) return <Home />
  if (id === 'solo') return <LevelList />
  if (id === 'simulate') return <SimulationScreen />
  const [mode, match] = id.split('/')
  if (mode === 'casual' || mode === 'ranked') return match ? <MatchScreen key={id} mode={mode} id={match} /> : <LobbyScreen key={id} mode={mode} />
  if (mode === 'challenge' && match) return <ChallengeScreen key={id} id={match} />
  if (mode === 'players' && match) return <ProfileScreen key={id} name={match} />
  if (mode === 'leaderboard') return <LeaderboardScreen board={match === 'friends' || match === 'college' ? match : 'global'} />
  if (id === 'friends') return <FriendsScreen />
  if (id === 'daily') return <DailyScreen />
  if (id === 'stories') return <StoriesScreen />
  if (id === 'profile') return <ProfileScreen key={id} />
  if (id === 'sign-up' || id === 'sign-in') return <AccountScreen key={id} creating={id === 'sign-up'} next={next} />
  return <LevelScreen key={id} id={id} />
}

createRoot(document.getElementById('root')!).render(<App />)
