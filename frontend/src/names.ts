import type { Design, State } from './api.ts'

export const APP_NAME = 'Scale Rodeo'

const COMPONENTS: Record<string, string> = {
  users: 'Users',
  'app-server': 'App server',
  database: 'Database',
  'load-balancer': 'Load balancer',
}

export const STATES: Record<State, string> = {
  IDLE: 'Idle',
  BUSY: 'Busy',
  STRUGGLING: 'Struggling',
  DOWN: 'Down',
}

export function componentName(type: string): string {
  return COMPONENTS[type] ?? type
}

/** "App server", or "App server 2" when the design has more than one. */
export function nodeName(design: Design, id: string): string {
  const node = design.nodes.find((n) => n.id === id)
  if (!node) return componentName(id)
  const same = design.nodes.filter((n) => n.type === node.type)
  return same.length === 1 ? componentName(node.type) : `${componentName(node.type)} ${same.indexOf(node) + 1}`
}
