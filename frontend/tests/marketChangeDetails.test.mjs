import test from 'node:test'
import assert from 'node:assert/strict'
import { createServer } from 'vite'
import { createSSRApp } from 'vue'
import { renderToString } from 'vue/server-renderer'
import { createMarketUpdates, marketChangeTitle, marketChangeTimes } from '../src/marketUpdates.ts'

const row = (overrides = {}) => ({ id: 'change', kind: 'ZONE_STATE', key: 'zone.BINANCE_SPOT/BTCUSDT/1h.event.one',
  title: 'BINANCE_SPOT/BTCUSDT/1h 지지 이탈 과거 기록 상태 변경', before: 'BREAK · READY', after: 'CONFIRMED · READY',
  publicationId: 'next', evaluatedAt: '2026-09-09T15:02:33Z', occurredAt: '2026-09-09T15:00:00Z', historical: true,
  zone: { type: 'SUPPORT', lower: 79371.53784, upper: 79769.39016, quoteUnit: 'USDT', firstOccurredAt: '2026-09-09T14:00:00Z',
    confirmedAt: '2026-09-09T15:00:00Z', invalidatedAt: null, expiredAt: null }, ...overrides })

test('제목은 각 Zone 가격대를 소수 두 자리·쉼표·정확한 통화로 구분한다', () => {
  assert.match(marketChangeTitle(row()), /79,371.54 ~ 79,769.39 USDT/)
  assert.match(marketChangeTitle(row({ zone: { ...row().zone, lower: 79059.35625, upper: 79455.64375 } })), /79,059.36 ~ 79,455.64 USDT/)
  assert.match(marketChangeTitle(row({ zone: { ...row().zone, lower: 105000000.1, upper: 106000000.2, quoteUnit: 'KRW' } })), /105,000,000.10 ~ 106,000,000.20 KRW/)
  assert.doesNotMatch(marketChangeTitle(row({ zone: { ...row().zone, lower: .00002, upper: .00003 } })), /0\.00 ~ 0\.00/)
})

test('최초 이탈·돌파와 추가 확인 및 복귀 시각을 평가 시각으로 대체하지 않는다', () => {
  const times = marketChangeTimes(row())
  assert.deepEqual(times.map(t => t.label), ['최초 이탈 시각', '추가 확인 시각'])
  assert.match(times[0].value, /23:00:00 KST/); assert.match(times[1].value, /00:00:00 KST/)
  const resistance = row({ zone: { ...row().zone, type: 'RESISTANCE', confirmedAt: null, invalidatedAt: '2026-09-09T15:01:00Z' } })
  assert.deepEqual(marketChangeTimes(resistance).map(t => t.label), ['최초 돌파 시각', '추가 확인 시각', '경계 안쪽 복귀 시각'])
  assert.equal(marketChangeTimes(resistance)[1].value, '미기록')
  assert.match(marketChangeTimes(resistance)[2].value, /00:01:00 KST/)
})

test('이전 응답·가격대 누락은 현재 Zone이나 전환 시각으로 최초 발생을 추측하지 않는다', () => {
  const legacy = row({ zone: undefined })
  assert.equal(marketChangeTitle(legacy), legacy.title)
  assert.deepEqual(marketChangeTimes(legacy).map(t => t.label), ['변경 시각'])
  assert.match(marketChangeTitle(row({ zone: { ...row().zone, lower: null, upper: null } })), /가격대 미기록/)
  assert.deepEqual(marketChangeTimes(row({ kind: 'QUALITY', zone: null, occurredAt: null })), [])
})

test('추가 정보는 이전 응답과 호환되며 잘못된 가격·시각은 정상 표시하지 않는다', async () => {
  const summary = id => ({ id, evaluatedAt: row().evaluatedAt, publishedAt: row().evaluatedAt, summary: '', quality: 'READY', ruleVersion: 'v1', market: 'BTCUSDT', schemaVersion: 'analysis-publication-v1' })
  let change = row()
  const updates = createMarketUpdates(1, async () => ({ ok: true, status: 200, json: async () => ({ schemaVersion: 'market-updates-v1', status: 'READY', market: 'BTCUSDT',
    baseline: summary('base'), latest: summary('next'), through: summary('next'), comparedPublications: 1, hasMore: false, changes: [change], notes: [] }) }), () => {})
  for (const zone of [undefined, null, row().zone, { ...row().zone, lower: null, upper: null }]) {
    change = row({ zone }); await updates.load(); assert.equal(updates.state().error, null)
  }
  for (const bad of [{ lower: NaN }, { lower: -1 }, { upper: 1 }, { upper: null }, { firstOccurredAt: 'bad' },
    { confirmedAt: '2099-01-01T00:00:00Z' }, { confirmedAt: '2020-01-01T00:00:00Z' }]) {
    change = row({ zone: { ...row().zone, ...bad } }); await updates.load(); assert.equal(updates.state().error, 'ERROR')
  }
  updates.dispose()
})

test('Vue 항목에 가격대·서로 다른 세 시각과 과거 사건 주의 문구를 렌더링한다', async () => {
  const server = await createServer({ server: { middlewareMode: true, hmr: false }, appType: 'custom', logLevel: 'error' })
  try {
    const { default: Component } = await server.ssrLoadModule('/src/components/MarketChangeItem.vue')
    const html = await renderToString(createSSRApp(Component, { change: row() }))
    for (const text of ['79,371.54 ~ 79,769.39 USDT', '최초 이탈 시각', '추가 확인 시각', '기록 평가 시각', '23:00:00 KST', '00:00:00 KST', '00:02:33 KST', '지금 새로 발생한 실시간 알림은 아니에요']) assert.ok(html.includes(text), text)
    assert.match(html, /<h4[^>]*>.*79,371.54/); assert.match(html, /<dt[^>]*>최초 이탈 시각<\/dt>/)
    assert.doesNotMatch(html, /NaN|undefined| · 사건 /)
    const legacy = await renderToString(createSSRApp(Component, { change: row({ zone: undefined }) }))
    assert.match(legacy, /변경 시각/); assert.doesNotMatch(legacy, /최초 이탈 시각/)
  } finally { await server.close() }
})
