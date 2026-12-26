import { useEffect, useState } from 'react'
import { createRoot } from 'react-dom/client'
import { APP_NAME } from './names.ts'
import { LevelList } from './screens/LevelList.tsx'
import { LevelScreen } from './screens/LevelScreen.tsx'
import { SimulationScreen } from './screens/SimulationScreen.tsx'
import './styles.css'

/** The address is "#/" for the list and "#/simulate" for Simulation and "#/<level id>" for a level, so a reload stays where it was. */
function App() {
  const [hash, setHash] = useState(location.hash)
  useEffect(() => {
    const update = () => setHash(location.hash)
    addEventListener('hashchange', update)
    return () => removeEventListener('hashchange', update)
  }, [])
  const id = hash.replace(/^#\/?/, '')

  return (
    <>
      <header>
        <a href="#/">{APP_NAME}</a>
        {id && <a href="#/">All levels</a>}
      </header>
      {!id ? <LevelList /> : id === 'simulate' ? <SimulationScreen /> : <LevelScreen key={id} id={id} />}
    </>
  )
}

createRoot(document.getElementById('root')!).render(<App />)
