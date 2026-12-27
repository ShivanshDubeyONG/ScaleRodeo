import type { Rules } from '../api.ts'
import { whole } from '../names.ts'

/** What a request costs, in words. Empty when there is nothing special about it. */
export function workload(rules: Rules): string {
  return [
    rules.queriesPerRead > 1 && `Every read takes ${rules.queriesPerRead} database queries.`,
    rules.queriesPerWrite > 1 && `Every write takes ${rules.queriesPerWrite} database queries.`,
    rules.uniqueIds && 'Every write makes a record that needs its own number.',
    rules.busiest && `${Math.round(rules.busiest.share * 100)}% of reads are for one and the same thing${rules.busiest.leavesEvery ? `, which leaves the cache every ${rules.busiest.leavesEvery} seconds` : ''}.`,
    rules.move && `Together the databases hold ${whole(rules.move.records)} records. A new one copies its share, ${whole(rules.move.copyPerSecond)} a second.`,
    rules.distanceMs > 0 && `Files from your servers take ${rules.distanceMs} ms longer to arrive than files from a CDN.`,
  ].filter(Boolean).join(' ')
}
