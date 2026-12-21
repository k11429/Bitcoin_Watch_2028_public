import type { TimingFeed } from './timing'

/** Request activity and source collection are different; short weekly history is neither. */
export function ruleRefreshState(feed: TimingFeed | null, busy: boolean, error: string) {
  const collecting = !error && !!feed?.source?.refreshing
  const active = !error && (busy || collecting)
  const blocking = active && (!feed || collecting && ['LOADING', 'STALE', 'SOURCE_UNAVAILABLE', 'BUSY'].includes(feed.source!.status))
  return { active, blocking, collecting }
}
