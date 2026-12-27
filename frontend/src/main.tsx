import { useEffect, useState } from 'react'
import { createRoot } from 'react-dom/client'
import { AccountScreen } from './screens/AccountScreen.tsx'
import { LevelList } from './screens/LevelList.tsx'
import { LevelScreen } from './screens/LevelScreen.tsx'
import { ProfileScreen } from './screens/ProfileScreen.tsx'
import { SimulationScreen } from './screens/SimulationScreen.tsx'
import './styles.css'

/** The address is "#/" for the list and "#/simulate" for Simulation, "#/sign-up", "#/sign-in" and "#/profile" for accounts and "#/<level id>" for a level, so a reload stays where it was. */
function App() {
  const [hash, setHash] = useState(location.hash)
  useEffect(() => {
    const update = () => setHash(location.hash)
    addEventListener('hashchange', update)
    return () => removeEventListener('hashchange', update)
  }, [])
  const id = hash.replace(/^#\/?/, '')

  if (!id) return <LevelList />
  if (id === 'simulate') return <SimulationScreen />
  if (id === 'profile') return <ProfileScreen />
  if (id === 'sign-up' || id === 'sign-in') return <AccountScreen key={id} creating={id === 'sign-up'} />
  return <LevelScreen key={id} id={id} />
}

createRoot(document.getElementById('root')!).render(<App />)
