import type { Design } from '../api.ts'

/** Groups node ids by how many steps they are from Users, so the board reads top to bottom. */
export function rows(design: Design): string[][] {
  const depth = new Map(design.nodes.map((node) => [node.id, 0]))
  for (let pass = 0; pass < design.nodes.length; pass++) {
    for (const { from, to } of design.links) {
      if (from !== 'users') depth.set(to, Math.max(depth.get(to) ?? 0, (depth.get(from) ?? 0) + 1))
    }
  }
  const result: string[][] = []
  for (const node of design.nodes) (result[depth.get(node.id) ?? 0] ??= []).push(node.id)
  return result.filter(Boolean)
}
