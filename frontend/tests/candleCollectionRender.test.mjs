import test from 'node:test'
import assert from 'node:assert/strict'
import { readFile } from 'node:fs/promises'
import { createServer } from 'vite'
import { createSSRApp } from 'vue'
import { renderToString } from 'vue/server-renderer'
import { fixture, loaded, NOW } from './fixtures/candleCollection.mjs'

test('실제 Vue 컴포넌트가 상태·시각·주기별 상세와 접근성 요소를 렌더링한다', async () => {
  const server = await createServer({ server: { middlewareMode: true, hmr: false }, appType: 'custom', logLevel: 'error' })
  try {
    const { default: Component } = await server.ssrLoadModule('/src/components/CandleCollectionStatus.vue')
    const props = { provider: 'BINANCE_SPOT', symbol: 'BTCUSDT', browserState: 'live', clock: () => NOW }
    const html = await renderToString(createSSRApp(Component, { ...props, initialState: loaded() }))
    for (const text of ['수집·복구 상태', '시세·캔들 수집 정상', '마지막 시세 수신', '마지막 복구 점검', '검사한 위치', 'KST', '미해결 창']) assert.ok(html.includes(text), text)
    assert.match(html, /<details/); assert.match(html, /<summary/); assert.match(html, /aria-live="polite"/)
    assert.match(html, /<summary[^>]*>캔들 주기별 복구 상태 보기<\/summary>/)
    assert.doesNotMatch(html, /주기별 검사 위치·미확보 구간 확인|\d+개 주기/)
    assert.match(html, /type="button"/); assert.doesNotMatch(html, /<progress|복구 완료율|자동 매매/)
    const f = fixture(); f.recovery.states[0].unresolvedWindows = 2
    const partial = await renderToString(createSSRApp(Component, { ...props, initialState: loaded(f) }))
    assert.match(partial, /미확보 구간 있음/); assert.doesNotMatch(partial, /시세·캔들 수집 정상/)
    assert.match(partial, /<summary[^>]*>캔들 주기별 복구 상태 보기<\/summary>/)
    assert.doesNotMatch(partial, /\d+개 주기/)
    const failed = await renderToString(createSSRApp(Component, { ...props, initialState: { ...loaded(), error: 'HTTP' } }))
    assert.match(failed, /수집 상태 조회 실패/); assert.match(failed, /이전 조회 기록/); assert.doesNotMatch(failed, /class="healthy"[^>]*>검사 범위 완료/)
  } finally { await server.close() }
})
test('계정 수명·타이머 정리·재연결 재조회·모바일 레이아웃이 연결돼 있다', async () => {
  const component = await readFile(new URL('../src/components/CandleCollectionStatus.vue', import.meta.url), 'utf8')
  const app = await readFile(new URL('../src/App.vue', import.meta.url), 'utf8')
  assert.match(app, /<CandleCollectionStatus v-if="user" :key="user.id"/)
  assert.match(component, /loader.dispose\(\)/); assert.match(component, /clearInterval\(poll\)/); assert.match(component, /clearInterval\(age\)/)
  assert.match(component, /removeEventListener\('online'/); assert.match(component, /value === 'live'/)
  assert.match(component, /@media \(max-width: 700px\)/)
  // A wide desktop viewport still places this panel inside a narrow grid column.
  assert.match(component, /repeat\(auto-fit, minmax\(min\(100%, 180px\), 1fr\)\)/)
  assert.match(component, /repeat\(auto-fit, minmax\(min\(100%, 260px\), 1fr\)\)/)
  assert.match(component, /summary:focus-visible/); assert.match(component, /overflow-wrap: anywhere/)
  assert.doesNotMatch(app, /totalMissingCandles === 0/)
})
