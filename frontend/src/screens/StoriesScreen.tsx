import { STORIES } from '../stories.ts'
import { Host, Place } from './Place.tsx'

/** Real engineering stories to read. Nothing is asked of the server, so this is the same for everyone. */
export function StoriesScreen() {
  return (
    <Place title="Stories" layout="hosted">
      <Host type="event-stream">This really happened. Every story links to the people who told it.</Host>
      <div className="cards-column">
        {STORIES.map(({ title, source, text, url }) => (
          <article key={url} className="card story">
            <h2>{title}</h2>
            <p className="how">{source}</p>
            <p>{text}</p>
            <a className="source" href={url} target="_blank" rel="noreferrer" aria-label={`Read the original: ${title}`}>Read the original</a>
          </article>
        ))}
      </div>
    </Place>
  )
}
