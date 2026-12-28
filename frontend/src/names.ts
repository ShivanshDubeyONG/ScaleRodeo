import type { BoardName, ComponentSecond, Design, Ids, Kind, Mode, Part, Rules, Shard, State } from './api.ts'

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
}

export const MODES: Record<Mode, string> = { casual: 'Casual', ranked: 'Ranked' }

export const BOARDS: Record<BoardName, string> = { global: 'Everyone', friends: 'Friends', college: 'College' }

/** Solo chapters, by number. */
export const CHAPTERS: Record<number, string> = { 1: 'First users', 2: 'Traffic spikes', 3: 'Growing data' }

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

export const roleOf = (type: string) => ROLES[type] ?? ''

export const holdsTasks = (type: string) => type === 'queue' || type === 'event-stream'
export const holdsPeople = (type: string) => type === 'waiting-room' || type === 'fair-queue'

export const limitsCallers = (type: string) => type === 'rate-limiter' || type === 'api-gateway'
/** Not the lease cache, which only the levels about it have. */
export const isCache = (type: string) => type === 'cache' || type === 'big-cache'
export const isDatabase = (type: string) => type === 'database' || type === 'nosql-database'

/** A read can take many queries, so a database has its own unit. */
export const unitOf = (type: string) =>
  isDatabase(type) || type === 'read-replica' ? 'queries' : holdsTasks(type) || type === 'worker' ? 'tasks' : 'requests'

export const whole = (n: number) => Math.round(n).toLocaleString('en')

/** The number that matters most about a component, such as "8,000 requests/s". */
export function abilityOf(part: Part): string {
  if (holdsTasks(part.type)) return `Room for ${whole(part.holds)} tasks`
  if (holdsPeople(part.type)) return `Lets in ${whole(part.admits)}/s`
  if (limitsCallers(part.type)) return `${whole(part.admits)}/s for each caller`
  const ability = `${whole(part.capacity)} ${unitOf(part.type)}/s`
  return isCache(part.type) ? `${ability}, room for ${whole(part.holds)} items` : ability
}

/** Never rounded up to 100%, because the last records matter too. */
export const copied = (shard: Shard) => `${Math.floor(shard.copied * 100 + 1e-9)}%`

/** Record number r lives on shard r % of, so shard 2 of 3 has records 2, 5, 8 and so on. */
export const recordsOf = ({ number, of }: Shard) => [number, number + of, number + 2 * of].join(', ')

/** The last number it handed out, such as 512, or 2-512 for the second ID generator. */
export const lastId = ({ generator, last }: Ids) => (generator ? `${generator}-${whole(last)}` : whole(last))

/** The one thing about a component worth showing on the board itself, if there is one. */
export function badgeOf(rules: Pick<Rules, 'busiest' | 'move' | 'uniqueIds'>, { shard, ids }: ComponentSecond): { text: string; bad: boolean } | undefined {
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
