import { Character } from '../board/characters.tsx'

/** Shown instead of what a guest may not open. Signing in leads back to it. */
export function Locked({ to }: { to: string }) {
  return (
    <main className="home waiting">
      <section className="card locked">
        <Character type="rate-limiter" size={150} />
        <h1>You need an account</h1>
        <p>Chapter 1 is open to everyone. The later chapters, Ranked, Daily Bug, Simulation, friends and leaderboards need an account. It is free, and the stars you earned in this browser come with you when you sign up.</p>
        <div className="buttons">
          <a className="button" href={`#/sign-in?next=${to}`}>Sign in</a>
          <a className="button main" href={`#/sign-up?next=${to}`}>Sign up</a>
        </div>
      </section>
      <a className="on-sky" href="#/">‹ Levels</a>
    </main>
  )
}

/** For cards that lead to something locked. */
export function Lock() {
  return (
    <svg className="lock" viewBox="0 0 24 24" width="20" height="20" aria-hidden="true">
      <path d="M7 11 V8 a5 5 0 0 1 10 0 V11" fill="none" />
      <rect x="4" y="11" width="16" height="11" rx="3" />
    </svg>
  )
}
