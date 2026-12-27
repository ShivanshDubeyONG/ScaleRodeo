import type { Rules } from '../api.ts'

/** What a request costs, in words. Empty when there is nothing special about it. */
export function workload(rules: Rules): string {
  return [
    rules.queriesPerRead > 1 && `Every read takes ${rules.queriesPerRead} database queries.`,
    rules.queriesPerWrite > 1 && `Every write takes ${rules.queriesPerWrite} database queries.`,
    rules.distanceMs > 0 && `Files from your servers take ${rules.distanceMs} ms longer to arrive than files from a CDN.`,
  ].filter(Boolean).join(' ')
}
