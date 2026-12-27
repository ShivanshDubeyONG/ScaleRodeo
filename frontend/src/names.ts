import type { Design, Kind, State } from './api.ts'

export const APP_NAME = 'Scale Rodeo'

const COMPONENTS: Record<string, string> = {
  users: 'Users',
  'app-server': 'App server',
  database: 'Database',
  'load-balancer': 'Load balancer',
  cache: 'Cache',
  cdn: 'CDN',
  'object-storage': 'Object storage',
  'read-replica': 'Read replica',
  queue: 'Queue',
  worker: 'Worker',
}

/** What it does, in a few words. */
const ROLES: Record<string, string> = {
  'app-server': 'Does the actual work',
  database: 'Remembers everything',
  'load-balancer': 'Sends requests to a free server',
  cache: 'Tiny and quick, remembers what is popular',
  cdn: 'Keeps copies of files close to the users',
  'object-storage': 'Holds big files for little money',
  'read-replica': 'A copy of the database, only for reading',
  queue: 'Makes everyone wait their turn',
  worker: 'Does the slow jobs from the queue',
}

/** What each badge is called, what it is for, and who is on it. */
export const BADGES: Record<string, { name: string; meaning: string; character: string }> = {
  'first-clear': { name: 'First clear', meaning: 'Clear any Solo level. One star is enough.', character: 'app-server' },
  'three-stars': { name: 'Three stars', meaning: 'Get all 3 stars on any Solo level.', character: 'cache' },
  'chapter-1': { name: 'Chapter 1 clear', meaning: 'Clear Solo levels 1 to 5.', character: 'database' },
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

/** A read can take many queries, so a database has its own unit. */
export const unitOf = (type: string) =>
  type === 'database' || type === 'read-replica' ? 'queries' : type === 'queue' || type === 'worker' ? 'tasks' : 'requests'

export const whole = (n: number) => Math.round(n).toLocaleString('en')

/** "App server", or "App server 2" when the design has more than one. The number comes from the id, so it never changes. */
export function nodeName(design: Design, id: string): string {
  const node = design.nodes.find((n) => n.id === id)
  if (!node) return componentName(id)
  const alone = design.nodes.filter((n) => n.type === node.type).length === 1
  return alone ? componentName(node.type) : `${componentName(node.type)} ${id.match(/\d+$/)?.[0] ?? ''}`.trim()
}

/** The server only knows ids and types, so its messages get their display names here. */
export function inPlainNames(design: Design, message: string): string {
  let text = message
  for (const node of design.nodes) text = text.replaceAll(new RegExp(`\\b${node.id}\\b`, 'g'), nodeName(design, node.id))
  for (const type of Object.keys(COMPONENTS)) text = text.replaceAll(new RegExp(`\\b${type}\\b`, 'g'), componentName(type))
  return text
}
