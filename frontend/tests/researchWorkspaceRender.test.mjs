import test from 'node:test'
import assert from 'node:assert/strict'
import { readFile } from 'node:fs/promises'
import { createServer } from 'vite'
import { createSSRApp } from 'vue'
import { renderToString } from 'vue/server-renderer'

test('새 실제 화면의 제목·입력·범위 고지를 렌더링한다', async () => {
  const server = await createServer({ server: { middlewareMode: true, hmr: false }, appType: 'custom', logLevel: 'error' })
  try {
    const { default: Watchlist } = await server.ssrLoadModule('/src/components/PersonalWatchlist.vue')
    const watch = await renderToString(createSSRApp(Watchlist, { accountId: 12 }))
    for (const word of ['관심종목 · BTC와 비교', '관심 알트 검색 · 추가', '검색', '비교 기간', '거래소']) assert.ok(watch.includes(word), word)
    assert.match(watch, /<label for="market-query"/); assert.match(watch, /aria-live="polite"/)
    const { default: Signal } = await server.ssrLoadModule('/src/components/SignalPanel.vue')
    const signal = await renderToString(createSSRApp(Signal))
    assert.match(signal, /Signal 분석/); assert.match(signal, /검증 전 연구용/); assert.match(signal, /실제 주문은 실행하지 않아요/)
    const alt = await renderToString(createSSRApp(Signal, { accountId: 12, market: { provider: 'UPBIT', symbol: 'KRW-LINK', asset: 'LINK', quote: 'KRW', name: '체인링크' } }))
    assert.match(alt, /LINK Signal 분석/); assert.doesNotMatch(alt, /BTC SIGNAL/)
    const { default: Workspace } = await server.ssrLoadModule('/src/components/SignalWorkspace.vue')
    const workspace = await renderToString(createSSRApp(Workspace, { accountId: 12 }))
    assert.match(workspace, /Signal 분석 종목/); assert.match(workspace, /관심목록에 등록한 종목/)
  } finally { await server.close() }
})
test('사용자 키·화면 전환·차트 복귀와 요청 수명 정리를 연결한다', async () => {
  const app = await readFile(new URL('../src/App.vue', import.meta.url), 'utf8')
  const source = await readFile(new URL('../src/researchWorkspace.ts', import.meta.url), 'utf8')
  assert.match(app, /<PersonalWatchlist[^>]+:key="user.id"/)
  assert.match(app, /<SignalPanel[^>]+:key="user.id"/)
  assert.match(app, /watch\(workspaceTab/)
  assert.match(source, /read\?\.abort\(\)/); assert.match(source, /write\?\.abort\(\)/)
  assert.match(source, /X-Watchlist-Account/); assert.match(source, /clearInterval\(poll\)/)
  const workspace = await readFile(new URL('../src/components/SignalWorkspace.vue', import.meta.url), 'utf8')
  assert.match(workspace, /:key="marketKey\(target\)"/)
  const search = await readFile(new URL('../src/components/MarketSearch.vue', import.meta.url), 'utf8')
  assert.match(search, /id !== sequence/); assert.match(search, /request\?\.abort\(\)/)
})
