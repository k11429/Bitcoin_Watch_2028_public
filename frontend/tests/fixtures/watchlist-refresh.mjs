import { rangeFixture } from './range-rebound.mjs'
import { holdRuleFixture, ethMarket, shibMarket } from './alt-rule-feed.mjs'
export { ethMarket, shibMarket }
export function batchList(markets = [ethMarket], at = new Date().toISOString()) {
 const comparison = days => ({ days, status: 'WAITING_FOR_SOURCE', from: null, through: null, assetReturnPercent: null, btcReturnPercent: null, relativePercent: null })
 return { accountId: 12, limit: 10, catalog: [], items: markets.map(market => ({ market, status: 'LOADING', refreshing: false, retryAt: at, listingCheckedAt: null, historyFetchedAt: null, quote: null, sevenDays: comparison(7), thirtyDays: comparison(30) })) }
}
export function batchRules(market = ethMarket, at = new Date().toISOString(), status = 'READY', refreshing = false) {
 const f = rangeFixture(market, at)
 if (status !== 'READY') {
  holdRuleFixture(f, status)
  for (const p of f.rangePeriods) Object.assign(p, { quality: 'HELD', state: 'HELD', metrics: null, checks: [], blockers: ['자료 대기'] })
 }
 if (f.source) f.source.refreshing = refreshing
 return f
}
export function batchSignal(market = ethMarket, at = new Date().toISOString(), state = 'WATCH', refreshing = false) {
 return { accountId: 12, analysis: { market, status: 'READY', refreshing, fetchedAt: at, retryAt: at, candleCount: 200,
 result: { ruleVersion: 'spot-signal-preview-v0.2', mode: 'RESEARCH_PREVIEW', market: `${market.provider}:${market.symbol}`, timeframe: '4h', asOf: at,
 inputHash: 'fixture', regimeSnapshotId: 'fixture', state, score: state === 'HELD' ? null : 50, technicalSubtotal: 50, quality: state === 'HELD' ? 'INSUFFICIENT_DATA' : 'READY', regimeCoveragePercent: 70, regimeRisk: 'PARTIAL_UNKNOWN', candleThrough: at, candleCount: 200, evidence: [], limitations: state === 'HELD' ? ['필수 시장환경 근거 부족'] : [], notes: ['가상 검수'] } } }
}
