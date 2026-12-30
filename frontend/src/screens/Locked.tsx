import { Host, Place } from './Place.tsx'

/** Shown instead of what a guest may not open. Signing in leads back to it. */
export function Locked({ to }: { to: string }) {
  return (
    <Place title="Members" layout="hosted">
      <Host type="rate-limiter">Sorry, members only.</Host>
      <div className="cards-column">
        <section className="card large locked-out">
          <h2>You need an account</h2>
          <p>Chapter 1 is open to everyone. The later chapters, Ranked, Daily Bug, Simulation, friends and leaderboards need an account.</p>
          <p>It is free, and the stars you earned in this browser come with you when you sign up.</p>
          <div className="buttons">
            <a className="button" href={`#/sign-in?next=${to}`}>Sign in</a>
            <a className="button main" href={`#/sign-up?next=${to}`}>Sign up</a>
          </div>
        </section>
      </div>
    </Place>
  )
}
