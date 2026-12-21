import test from 'node:test'
import assert from 'node:assert/strict'
import { parseWatchFeed, parseSignal, parseMarketSearch, parseAltSignal, rowReady, percent } from '../src/researchWorkspace.ts'
const at = '2026-09-09T12:00:00Z'
function feed() {
  const market = { provider: 'BINANCE_SPOT', symbol: 'ETHUSDT', asset: 'ETH', quote: 'USDT', name: '이더리움' }
  const comparison = days => ({ days, status: 'READY', from: '2026-08-10T00:00:00Z', through: '2026-09-09T00:00:00Z', assetReturnPercent: 20, btcReturnPercent: 10, relativePercent: 9.09 })
  return { accountId: 12, limit: 10, catalog: [market], items: [{ market, status: 'READY', refreshing: false, retryAt: at, listingCheckedAt: at, historyFetchedAt: at,
    quote: { price: 123, changePercent: -2, changeBasis: 'ROLLING_24H', eventAt: at, receivedAt: at }, sevenDays: comparison(7), thirtyDays: comparison(30) }] }
}
function signal() {
  return { ruleVersion: 'btc-signal-preview-v0.1', mode: 'RESEARCH_PREVIEW', market: 'BINANCE_SPOT:BTCUSDT', timeframe: '4h', asOf: at,
    inputHash: 'fixture', regimeSnapshotId: 'fixture', state: 'HELD', score: null, technicalSubtotal: 50, quality: 'INSUFFICIENT_DATA',
    regimeCoveragePercent: 70, regimeRisk: 'PARTIAL_UNKNOWN', candleThrough: at, candleCount: 200, evidence: [], limitations: ['보류'], notes: ['연구용'] }
}
test('관심목록의 계정·시장·중복을 검증한다', () => {
  assert.equal(parseWatchFeed(feed(), 12).items.length, 1)
  assert.throws(() => parseWatchFeed(feed(), 13))
  const duplicate = feed(); duplicate.items.push(duplicate.items[0]); assert.throws(() => parseWatchFeed(duplicate, 12))
  const mixed = feed(); mixed.items[0].market.quote = 'KRW'; assert.throws(() => parseWatchFeed(mixed, 12))
})
test('숫자 누락을 정상 비교로 취급하지 않는다', () => {
  const value = feed(); value.items[0].sevenDays.relativePercent = null
  assert.throws(() => parseWatchFeed(value, 12))
  value.items[0].sevenDays.status = 'INSUFFICIENT_HISTORY'
  assert.equal(parseWatchFeed(value, 12).items[0].sevenDays.relativePercent, null)
})
test('시세 수신이 멈추거나 원천이 실패하면 최신 상태가 아니다', () => {
  const row = feed().items[0]
  assert.equal(rowReady(row, Date.parse(at) + 60_000), true)
  assert.equal(rowReady(row, Date.parse(at) + 120_000), false)
  row.status = 'SOURCE_UNAVAILABLE'; assert.equal(rowReady(row, Date.parse(at)), false)
})
test('보류 Signal은 최종 점수가 없으며 규칙 버전과 범위를 검증한다', () => {
  assert.equal(parseSignal(signal()).score, null)
  for (const patch of [{ score: 0 }, { market: 'BINANCE_SPOT:ETHUSDT' }, { ruleVersion: 'unknown' }, { state: 'INTEREST', score: 101 }])
    assert.throws(() => parseSignal({ ...signal(), ...patch }))
})
test('없는 점수나 숫자를 0으로 표시하지 않는다', () => {
  assert.equal(percent(null), '—'); assert.equal(percent(NaN), '—'); assert.equal(percent(0), '0.00%')
})

test('고정 다섯 종목 밖의 알트도 허용하되 시장 형식은 검증한다', () => {
  const value = feed(); value.items[0].market = { provider: 'UPBIT', symbol: 'KRW-LINK', asset: 'LINK', quote: 'KRW', name: '체인링크' }
  assert.equal(parseWatchFeed(value, 12).items[0].market.asset, 'LINK')
  for (const symbol of ['BTC-LINK', 'KRW-LINK/../../', 'KRW-link']) {
    value.items[0].market.symbol = symbol; assert.throws(() => parseWatchFeed(value, 12))
  }
})

test('거래소 검색 응답의 조회 대상·중복·페이지를 검증한다', () => {
  const value = { provider: 'BINANCE_SPOT', query: 'ETH', checkedAt: at, markets: feed().catalog, cautionSymbols: [], total: 1, nextOffset: null }
  assert.equal(parseMarketSearch(value, 'BINANCE_SPOT', 'ETH').markets.length, 1)
  assert.throws(() => parseMarketSearch(value, 'UPBIT', 'ETH'))
  assert.throws(() => parseMarketSearch(value, 'BINANCE_SPOT', 'LINK'))
  assert.throws(() => parseMarketSearch({ ...value, nextOffset: 1 }, 'BINANCE_SPOT', 'ETH'))
  assert.throws(() => parseMarketSearch({ ...value, markets: [...value.markets, ...value.markets] }, 'BINANCE_SPOT', 'ETH'))
})

test('알트 Signal은 계정·선택 종목·버전이 모두 일치해야 표시한다', () => {
  const market = feed().catalog[0]
  const value = { accountId: 12, analysis: { market, status: 'READY', refreshing: false, fetchedAt: at, retryAt: at, candleCount: 200,
    result: { ...signal(), ruleVersion: 'spot-signal-preview-v0.2', market: 'BINANCE_SPOT:ETHUSDT' } } }
  assert.equal(parseAltSignal(value, 12, market).result.state, 'HELD')
  assert.throws(() => parseAltSignal(value, 13, market))
  assert.throws(() => parseAltSignal(value, 12, { ...market, symbol: 'LINKUSDT', asset: 'LINK' }))
  value.analysis.result = signal(); assert.throws(() => parseAltSignal(value, 12, market))
})
