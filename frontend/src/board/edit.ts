import type { Design, Rules } from '../api.ts'
import { componentName, nodeName } from '../names.ts'
import { nodeNumber, USERS } from './layout.ts'

/** What an edit did, and the words to tell the player. Nothing here decides whether a design may run: the server does. */
export interface Edit {
  design: Design
  message: string
  failed?: boolean
}

const typeOf = (design: Design, id: string) => (id === USERS ? USERS : design.nodes.find((n) => n.id === id)?.type ?? '')

function allowed(rules: Rules, type: string): string[] {
  const all = type === USERS ? rules.entryPoints : rules.offered.find((c) => c.type === type)?.connectsTo ?? []
  return all.filter((to) => rules.offered.some((c) => c.type === to))
}

const names = (types: string[]) => types.map(componentName).join(' or ')

export const cost = (rules: Rules, design: Design) =>
  design.nodes.reduce((sum, node) => sum + (rules.offered.find((c) => c.type === node.type)?.cost ?? 0), 0)

export const atLimit = (rules: Rules, design: Design, type: string) =>
  design.nodes.filter((n) => n.type === type).length >= (rules.limits[type] ?? Infinity)

/** Everything that can be tapped next to finish a connection from this component. */
export function targets(rules: Rules, design: Design, from: string): string[] {
  const types = allowed(rules, typeOf(design, from))
  return design.nodes
    .filter((n) => types.includes(n.type) && !design.links.some((l) => l.from === from && l.to === n.id))
    .map((n) => n.id)
}

export function add(design: Design, type: string): Edit {
  const taken = design.nodes.filter((n) => n.type === type).map((n) => nodeNumber(n.id))
  let number = 1
  while (taken.includes(number)) number++
  const id = `${type}-${number}`
  const next = { ...design, nodes: [...design.nodes, { id, type }] }
  return { design: next, message: `${nodeName(next, id)} added. To connect: tap where traffic comes from, then where it goes.` }
}

export function connect(rules: Rules, design: Design, from: string, to: string): Edit {
  const [fromName, toName] = [nodeName(design, from), nodeName(design, to)]
  const [fromType, toType] = [typeOf(design, from), typeOf(design, to)]
  if (design.links.some((l) => l.from === from && l.to === to)) {
    return { design, failed: true, message: `${fromName} already connects to ${toName}. To remove that, tap the line.` }
  }
  if (!allowed(rules, fromType).includes(toType)) {
    const options = allowed(rules, fromType)
    const reverse = allowed(rules, toType).includes(fromType)
    const help = reverse
      ? `Traffic flows the other way: tap ${toName} first.`
      : options.length
        ? `${componentName(fromType)} can connect to: ${names(options)}.`
        : `Traffic ends at ${fromName}.`
    return { design, failed: true, message: `${fromName} cannot connect to ${toName}. ${help}` }
  }
  // Users have one entry point, so a new choice replaces the old one.
  const old = from === USERS ? design.links.find((l) => l.from === USERS) : undefined
  return {
    design: { ...design, links: [...design.links.filter((l) => l !== old), { from, to }] },
    message: `${fromName} now ${from === USERS ? 'connect' : 'connects'} to ${toName}${old ? `, not ${nodeName(design, old.to)}` : ''}.`,
  }
}

export function removeNode(design: Design, id: string): Edit {
  return {
    design: {
      nodes: design.nodes.filter((n) => n.id !== id),
      links: design.links.filter((l) => l.from !== id && l.to !== id),
    },
    message: `${nodeName(design, id)} removed.`,
  }
}

export function removeLink(design: Design, from: string, to: string): Edit {
  return {
    design: { ...design, links: design.links.filter((l) => l.from !== from || l.to !== to) },
    message: `Connection from ${nodeName(design, from)} to ${nodeName(design, to)} removed.`,
  }
}
