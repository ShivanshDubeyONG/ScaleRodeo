import type { Attack, BoardName, ComponentSecond, Design, Ids, Kind, Mode, Part, Reason, Rules, Shard, State } from './api.ts'

export const APP_NAME = 'Scale Rodeo'

const COMPONENTS: Record<string, string> = {
  users: 'Users',
  'app-server': 'App server',
  database: 'Database',
  'nosql-database': 'NoSQL database',
  'load-balancer': 'Load balancer',
  cache: 'Cache',
  'big-cache': 'Big Cache',
  cdn: 'CDN',
  'object-storage': 'Object storage',
  'read-replica': 'Read replica',
  queue: 'Queue',
  worker: 'Worker',
  'event-stream': 'Event stream',
  'rate-limiter': 'Rate limiter',
  'api-gateway': 'API gateway',
  // Two ways to run a checkout queue, only for the levels about checkout. The ids are older than the names.
  'waiting-room': 'Lottery queue',
  'fair-queue': 'Ordered queue',
  'lease-cache': 'Lease cache',
  sharding: 'Sharding',
  'data-service': 'Data service',
  'early-switch': 'Early switch',
  'checked-switch': 'Checked switch',
  'id-generator': 'ID generator',
  'circuit-breaker': 'Circuit breaker',
  'health-check': 'Health check',
  'search-index': 'Search index',
  autoscaler: 'Autoscaler',
  'global-router': 'Global router',
  'second-region': 'Second region',
  'standby-database': 'Standby database',
  'geo-index': 'Geo index',
  'stream-processor': 'Stream processor',
  // Only in the Solo level that is about them.
  backoff: 'Backoff',
  'jitter-backoff': 'Backoff with jitter',
  'key-cache': 'Key cache',
  'key-store': 'Key store',
  'load-shedder': 'Load shedder',
  'confirmed-standby': 'Confirmed standby',
  'settings-copy': 'Settings copy',
  'second-storage': 'Second storage',
  'cpu-autoscaler': 'CPU autoscaler',
  'feed-builder': 'Feed builder',
  'mixed-feed-builder': 'Mixed feed builder',
  'scheduled-scaler': 'Scheduled scaler',
  'cold-region': 'Cold region',
}

/** What it does, in a few words. */
const ROLES: Record<string, string> = {
  'app-server': 'Does the actual work',
  database: 'Remembers everything',
  'nosql-database': 'Add more of them and they share the work. Each read counts as two',
  'load-balancer': 'Sends requests to a free server',
  cache: 'Tiny and quick, remembers what is popular',
  'big-cache': 'A cache with room for far more',
  cdn: 'Keeps copies of files close to the users',
  'object-storage': 'Holds big files for little money',
  'read-replica': 'A copy of the database, only for reading',
  queue: 'Makes everyone wait their turn',
  worker: 'Does the slow jobs from the queue',
  'event-stream': 'A queue on disk, with room for far more',
  'rate-limiter': 'Throws out extra requests',
  'api-gateway': 'Throws out extra requests and sends the rest to a server that is up',
  'waiting-room': 'Checkout queue for this level. Everyone waiting has the same chance',
  'fair-queue': 'Checkout queue for this level. People get in by order of arrival',
  'lease-cache': 'A cache that lets one request fetch what is missing while the others wait',
  sharding: 'Sends each record to the database that has it',
  'data-service': 'Sharding that asks once for everyone who wants the same thing',
  'early-switch': 'Sharding that moves to new databases on a fixed second, ready or not',
  'checked-switch': 'Sharding that moves to new databases once they have every record',
  'id-generator': 'Gives every record a number nobody else has',
  'circuit-breaker': 'Stops asking a database that answers badly, so the servers stay free',
  'health-check': 'Tells the load balancer within a second when a server is down',
  'search-index': 'A copy of the records, sorted by the words in them. A little behind',
  autoscaler: 'Adds servers when all of them are busy, and takes them away again',
  'global-router': 'Sends people to a region that is up',
  'second-region': 'Servers and a copy of the data, far away. Shares the reads',
  'standby-database': 'Copies the database and takes over when it is out of reach',
  'geo-index': 'A copy of the records, sorted by place. Knows what is near',
  'stream-processor': 'Does slow jobs from an event stream in big batches',
  backoff: 'Makes apps wait longer before each new try',
  'jitter-backoff': 'The same, but every app waits a different time',
  'key-cache': 'Knows which writes were done already, until it restarts',
  'key-store': 'Knows which writes were done already, even after a restart',
  'load-shedder': 'Turns away what can wait when there is too much',
  'confirmed-standby': 'A standby that must have every write before it counts',
  'settings-copy': 'Keeps the settings of the servers close to them',
  'second-storage': 'The same files again, for when object storage is down',
  'cpu-autoscaler': 'Adds servers when their processors are busy',
  'feed-builder': 'Puts every new post into the feeds of all followers',
  'mixed-feed-builder': 'The same, but posts of the biggest accounts are looked up later',
  'scheduled-scaler': 'Has more servers ready from the start',
  'cold-region': 'Like a second region, but it only starts when the first is gone',
}

export const MODES: Record<Mode, string> = { casual: 'Casual', ranked: 'Ranked' }

export const BOARDS: Record<BoardName, string> = { global: 'Everyone', friends: 'Friends', college: 'College' }

/** Solo chapters, by number. */
export const CHAPTERS: Record<number, string> = { 1: 'First users', 2: 'Traffic spikes', 3: 'Growing data', 4: 'Things break', 5: 'Full systems' }

/** What each badge is called, what it is for, and who is on it. */
export const BADGES: Record<string, { name: string; meaning: string; character: string }> = {
  'first-clear': { name: 'First clear', meaning: 'Clear any Solo level. One star is enough.', character: 'app-server' },
  'three-stars': { name: 'Three stars', meaning: 'Get all 3 stars on any Solo level.', character: 'cache' },
  'chapter-1': { name: 'Chapter 1 clear', meaning: 'Clear Solo levels 1 to 5.', character: 'database' },
  'first-casual-win': { name: 'First Casual win', meaning: 'Win a Casual match. Challenges do not count.', character: 'load-balancer' },
}

export const STATES: Record<State, string> = {
  IDLE: 'Idle',
  BUSY: 'Busy',
  STRUGGLING: 'Struggling',
  DOWN: 'Down',
}

export const KINDS: Record<Kind, string> = {
  READ: 'Reads',
  WRITE: 'Writes',
  STATIC: 'Files',
  TASK: 'Slow tasks',
}

export function componentName(type: string): string {
  return COMPONENTS[type] ?? type
}

/** "read replica", but still "CDN" and "ID generator". */
export const inSentence = (type: string) => componentName(type).replace(/^[A-Z](?=[a-z])/, (first) => first.toLowerCase())

export const one = (name: string) => `${/^[aeiou]/i.test(name) ? 'an' : 'a'} ${name}`

export const roleOf = (type: string) => ROLES[type] ?? ''

/** What went wrong in a match, short enough to say that it did so again: "Database overload". */
export function mistakeName(reason: Reason, type: string | null): string {
  const name = type ? inSentence(type) : ''
  return {
    DOWN: `${componentName(type ?? '')} going down`,
    OVERLOADED: `${componentName(type ?? '')} overload`,
    SLOW: `Slow answers from the ${name}`,
    BEHIND: `Old data from the ${name}`,
    FAR: 'Files that travel too far',
    WAITED: `Waiting too long in the ${name}`,
    UNFAIR: 'People let in out of turn',
    MISSING: 'Records left behind in a move',
    ASTRAY: 'Records in another database',
    TAKEN: 'Records with the same number',
    TWICE: 'Writes done twice',
    SPLIT: 'Databases with different data',
    OUTAGE: 'Losing a whole region',
  }[reason]
}

export const holdsTasks = (type: string) => type === 'queue' || type === 'event-stream'
export const holdsPeople = (type: string) => type === 'waiting-room' || type === 'fair-queue'

export const limitsCallers = (type: string) => type === 'rate-limiter' || type === 'api-gateway'
/** Not the lease cache, which only the levels about it have. */
export const isCache = (type: string) => type === 'cache' || type === 'big-cache'
export const isDatabase = (type: string) => type === 'database' || type === 'nosql-database'
export const isWorker = (type: string) => type === 'worker' || type === 'stream-processor'
export const isRegion = (type: string) => type === 'second-region' || type === 'cold-region'
export const isStandby = (type: string) => type === 'standby-database' || type === 'confirmed-standby'
/** Answers one kind of question from a copy of the database. */
export const isIndex = (type: string) => ['search-index', 'geo-index', 'feed-builder', 'mixed-feed-builder'].includes(type)
export const isPacer = (type: string) => type === 'backoff' || type === 'jitter-backoff'
/** Gets no requests of its own. */
export const isHelper = (type: string) => ['health-check', 'autoscaler', 'cpu-autoscaler', 'scheduled-scaler', 'settings-copy'].includes(type)

/** A read can take many queries, so a database has its own unit. */
export const unitOf = (type: string) =>
  isDatabase(type) || isStandby(type) || type === 'read-replica' ? 'queries' : holdsTasks(type) || isWorker(type) ? 'tasks' : 'requests'

export const whole = (n: number) => Math.round(n).toLocaleString('en')

export const list = (names: string[]) => (names.length < 2 ? names.join('') : `${names.slice(0, -1).join(', ')} and ${names.at(-1)}`)

const ATTACKS = { SPIKE: 'Traffic spike', HOT_KEY: 'Hot key' }

/** "Kill App server 2", or "Hot key" for one that hits the traffic. */
export const attackName = (design: Design, { effect, node }: Attack) =>
  effect === 'KILL' || effect === 'SLOW' ? `${effect === 'KILL' ? 'Kill' : 'Slow'} ${nodeName(design, node ?? '')}` : ATTACKS[effect]

/** The number that matters most about a component, such as "8,000 requests/s". */
export function abilityOf(part: Part): string {
  if (holdsTasks(part.type)) return `Room for ${whole(part.holds)} tasks`
  if (holdsPeople(part.type)) return `Lets in ${whole(part.admits)}/s`
  if (limitsCallers(part.type)) return `${whole(part.admits)}/s for each caller`
  if (part.type === 'health-check') return 'Looks every second'
  if (part.type === 'settings-copy') return 'For all servers'
  if (part.special?.scaling) return `Up to ${part.special.scaling.most} servers for each one`
  if (part.special?.retryAfter) return `Tries again ${part.special.spread ? 'within' : 'after'} ${list(part.special.retryAfter.map(String))} seconds`
  if (part.type === 'global-router') return `Notices in ${part.healthCheckSeconds} seconds`
  if (isStandby(part.type) || part.type === 'second-storage') return `Takes over in ${part.healthCheckSeconds} seconds`
  if (part.type === 'cold-region') return `Starts in ${part.healthCheckSeconds} seconds`
  const ability = `${whole(part.capacity)} ${unitOf(part.type)}/s`
  return isCache(part.type) ? `${ability}, room for ${whole(part.holds)} items` : ability
}

/** Never rounded up to 100%, because the last records matter too. */
export const copied = (shard: Shard) => `${Math.floor(shard.copied * 100 + 1e-9)}%`

/** Record number r lives on shard r % of, so shard 2 of 3 has records 2, 5, 8 and so on. */
export const recordsOf = ({ number, of }: Shard) => [number, number + of, number + 2 * of].join(', ')

/** How many servers one on the board counts for, such as 2.4. */
export const timesOf = (size: number) => String(Math.round(size * 10) / 10)
export const serversOf = (size: number) => `${timesOf(size)} ${timesOf(size) === '1' ? 'server' : 'servers'}`

/** The last number it handed out, such as 512, or 2-512 for the second ID generator. */
export const lastId = ({ generator, last }: Ids) => (generator ? `${generator}-${whole(last)}` : whole(last))

/** The one thing about a component worth showing on the board itself, if there is one. */
export function badgeOf(rules: Pick<Rules, 'busiest' | 'move' | 'uniqueIds'>, { shard, ids, size }: ComponentSecond): { text: string; bad: boolean } | undefined {
  if (size !== null) return { text: `×${timesOf(size)}`, bad: false }
  if (ids) return { text: `No. ${lastId(ids)}`, bad: ids.taken >= 1 }
  if (!shard || rules.uniqueIds) return undefined
  if (rules.move) return shard.copied < 1 ? { text: `${copied(shard)} copied`, bad: shard.inUse } : undefined
  if (rules.busiest) return shard.busiest > 0 ? { text: 'Busiest', bad: false } : undefined
  return { text: `${recordsOf(shard)}…`, bad: false }
}

/** "App server", or "App server 2" when the design has more than one. The number comes from the id, so it never changes. */
export function nodeName(design: Design, id: string): string {
  const node = design.nodes.find((n) => n.id === id)
  if (!node) return componentName(id)
  const alone = design.nodes.filter((n) => n.type === node.type).length === 1
  return alone ? componentName(node.type) : `${componentName(node.type)} ${id.match(/\d+$/)?.[0] ?? ''}`.trim()
}

/** The server only knows ids and types, so its messages get their display names here. */
export function inPlainNames(design: Design, message: string): string {
  // All in one go and the longest first, because one id can be part of another, like queue and fair-queue.
  const ids = [...design.nodes.map((node) => node.id), ...Object.keys(COMPONENTS)].sort((a, b) => b.length - a.length)
  return message.replaceAll(new RegExp(`\\b(${ids.join('|')})\\b`, 'g'), (id) => nodeName(design, id))
}
