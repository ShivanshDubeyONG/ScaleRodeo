import { useEffect, useState } from 'react'
import { createRoot } from 'react-dom/client'
import { AccountScreen } from './screens/AccountScreen.tsx'
import { CasualScreen } from './screens/CasualScreen.tsx'
import { DailyScreen } from './screens/DailyScreen.tsx'
import { LevelList } from './screens/LevelList.tsx'
import { LevelScreen } from './screens/LevelScreen.tsx'
import { MatchScreen } from './screens/MatchScreen.tsx'
import { ProfileScreen } from './screens/ProfileScreen.tsx'
import { SimulationScreen } from './screens/SimulationScreen.tsx'
import './styles.css'

/** The address is "#/" for the list and "#/simulate" for Simulation, "#/casual" for Casual and "#/casual/<match id>" for one match, "#/daily" for Daily Bug, "#/sign-up", "#/sign-in" and "#/profile" for accounts and "#/<level id>" for a level, so a reload stays where it was. Signing in can say where to go next, as in "#/sign-in?next=solo-7". */
function App() {
  const [hash, setHash] = useState(location.hash)
  useEffect(() => {
    const update = () => setHash(location.hash)
    addEventListener('hashchange', update)
    return () => removeEventListener('hashchange', update)
  }, [])
  const [id, query] = hash.replace(/^#\/?/, '').split('?')
  const next = new URLSearchParams(query).get('next')?.match(/^[a-z0-9-]+$/)?.[0] ?? ''

  if (!id) return <LevelList />
  if (id === 'simulate') return <SimulationScreen />
  if (id === 'casual') return <CasualScreen />
  if (id.startsWith('casual/')) return <MatchScreen key={id} id={id.slice('casual/'.length)} />
  if (id === 'daily') return <DailyScreen />
  if (id === 'profile') return <ProfileScreen />
  if (id === 'sign-up' || id === 'sign-in') return <AccountScreen key={id} creating={id === 'sign-up'} next={next} />
  return <LevelScreen key={id} id={id} />
}

createRoot(document.getElementById('root')!).render(<App />)
