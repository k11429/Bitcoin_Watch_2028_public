import test from 'node:test'
import assert from 'node:assert/strict'
import { createServer } from 'vite'
import { createSSRApp, h } from 'vue'
import { renderToString } from 'vue/server-renderer'

test('시장 카드에 다섯 비교 구간·보류 이유·조회 이력을 렌더링한다', async () => {
  const server = await createServer({ server: { middlewareMode: true, hmr: false }, appType: 'custom', logLevel: 'error' })
  let state
  try {
    const { default: Component } = await server.ssrLoadModule('/src/components/IndicatorChanges.vue')
    const { useIndicatorDynamics } = await server.ssrLoadModule('/src/useIndicatorDynamics.ts')
    const fixture = { asOf: '2026-09-10T00:00:00Z', ruleVersion: 'indicator-dynamics-v1.3', appliedToRegime: false, metrics: [{
      id: 'BTC_DOMINANCE', area: 'CRYPTO', provider: 'COINGECKO', label: 'BTC 도미넌스', currentQuality: 'READY',
      history: { from: '2026-09-09T01:00:00Z', to: '2026-09-10T00:00:00Z', loadedObservations: 33, note: '누락 가능' },
      changes: ['1시간', '4시간', '24시간', '7일', '30일'].map((window, i) => ({ window: `${window} 전 대비`, status: i < 2 ? 'READY' : 'WINDOW_NOT_COVERED',
        direction: 'UP', previous: 58, current: 58.1, difference: i < 2 ? .1 : null, differenceUnit: '%p', changePercent: null,
        from: '2026-09-09T23:00:00Z', to: '2026-09-10T00:00:00Z', samples: i < 2 ? 2 : 0, consecutiveChanges: 0, interpretation: '실제 관측 비교', evidenceIds: [] })),
      path: { status: 'HOURLY_HISTORY_INCOMPLETE', explanation: '22개 중 12개 관측을 확보했어요.' },
    }], note: '' }
    const html = await renderToString(createSSRApp({ setup() {
      state = useIndicatorDynamics(); state.report.value = fixture
      return () => h(Component, { metricId: 'BTC_DOMINANCE', compact: true })
    } }))
    for (const text of ['1시간 전 대비', '4시간 전 대비', '24시간 전 대비', '7일 전 대비', '30일 전 대비', '+0.1 %p', '필요 기간 미확보', '조회 이력 23시간 범위 · 33개', '시간별 자료 축적·누락 확인']) assert.ok(html.includes(text), text)
    assert.doesNotMatch(html, /NaN|undefined|불규칙 이력/)
  } finally { if (state) state.report.value = null; await server.close() }
})
