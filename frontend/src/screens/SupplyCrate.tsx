import { useEffect, useState } from 'react'
import { getAccount, type Mode, openCrate, type Variant } from '../api.ts'
import { Character } from '../board/characters.tsx'
import { componentName, whole } from '../names.ts'

interface Props {
  mode: Mode
  id: string
  /** What was in it, missing while it is closed. */
  variant: Variant | null
  onOpen: (variant: Variant | null) => void
}

/** The one crate a player earns, and what comes out of it. */
export function SupplyCrate({ mode, id, variant, onOpen }: Props) {
  const [guest, setGuest] = useState(false)
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState('')
  useEffect(() => {
    getAccount().then((account) => setGuest(!account.name), () => undefined)
  }, [])

  function open() {
    setBusy(true)
    setError('')
    openCrate(mode, id)
      .then((match) => onOpen(match.result?.crate?.variant ?? null), (e: Error) => setError(e.message))
      .finally(() => setBusy(false))
  }

  return (
    <section className="crate" aria-label="Supply Crate">
      <span className="art">{variant ? <Character type={variant.part.type} size={84} /> : <Crate />}</span>
      {variant ? (
        <div role="status">
          <p><span className="tag">Unlocked</span></p>
          <h3>{componentName(variant.part.type)}</h3>
          <p>Room for {whole(variant.part.holds)} items, for ${variant.part.cost}. It holds more than a {componentName(variant.insteadOf)} and costs more.</p>
          <p>You can choose it when you pick {componentName(variant.insteadOf)} in Ranked, from Arena 3.</p>
          {guest && <a href="#/sign-up">Sign up to keep it and play Ranked</a>}
        </div>
      ) : (
        <div>
          <h3>Supply Crate</h3>
          <p>You earned it with your first win.</p>
          {error && <p className="bad" role="alert">{error}</p>}
          <button type="button" className="main" disabled={busy} onClick={open}>Open it</button>
        </div>
      )}
    </section>
  )
}

function Crate() {
  return (
    <svg width={84} height={84} viewBox="0 0 240 240" aria-hidden="true">
      <ellipse cx={120} cy={218} rx={92} ry={10} fill="#0B3A66" fillOpacity={0.28} />
      <g stroke="#10264A" strokeWidth={8} strokeLinejoin="round" strokeLinecap="round">
        <rect x={34} y={92} width={172} height={118} rx={10} fill="#C98A4B" />
        <path d="M38 132 H202 M38 171 H202" fill="none" strokeWidth={5} />
        <rect x={24} y={52} width={192} height={46} rx={10} fill="#E0A866" />
        <rect x={52} y={52} width={26} height={158} fill="#2f7bff" />
        <rect x={162} y={52} width={26} height={158} fill="#2f7bff" />
        <rect x={98} y={78} width={44} height={50} rx={9} fill="#ffd02e" />
        <path d="M120 98 V110" fill="none" />
      </g>
    </svg>
  )
}
