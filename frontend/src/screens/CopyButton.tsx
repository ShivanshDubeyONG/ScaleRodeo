import { useState } from 'react'

/** Copies this text, or shows it to copy by hand. */
export function CopyButton({ label, text }: { label: string; text: string }) {
  const [state, setState] = useState<'ready' | 'copied' | 'by hand'>('ready')

  function copy() {
    // Browsers only allow this on https and on this computer itself.
    if (!navigator.clipboard) return setState('by hand')
    navigator.clipboard.writeText(text).then(() => setState('copied'), () => setState('by hand'))
  }

  return (
    <>
      <button type="button" className="main" aria-live="polite" onClick={copy}>{state === 'copied' ? 'Copied' : label}</button>
      {state === 'by hand' && (
        <label className="by-hand">
          Your browser did not allow it. Copy it from here:
          <textarea readOnly rows={4} value={text} autoFocus onFocus={(event) => event.target.select()} />
        </label>
      )}
    </>
  )
}
