import test from 'node:test'
import assert from 'node:assert/strict'
import { readFile } from 'node:fs/promises'
import { runInNewContext } from 'node:vm'
import ts from 'typescript'
import { computed, effectScope, nextTick, reactive, ref, watch, createSSRApp } from 'vue'
import { renderToString } from 'vue/server-renderer'
import { createServer } from 'vite'
import vue from '@vitejs/plugin-vue'
import { ruleRefreshState } from '../src/ruleRefresh.ts'
import { parseTimingFeed } from '../src/timing.ts'
import { explanationId } from '../src/assistant.ts'
import { isAltRuleMarket } from '../src/ruleMarkets.ts'
import { ethMarket, ruleFixture, holdRuleFixture } from './fixtures/alt-rule-feed.mjs'

function state(status = 'READY', refreshing = false, weekly = 118) {
  return { source: { status, refreshing, candleCounts: { '4h': 250, '1d': 250, '1w': weekly } } }
}
const idle = { active: false, blocking: false, collecting: false }

test('최초 요청만 자동 안내 대상이며 짧은 주간 이력은 수집 대기가 아니다', () => {
  assert.deepEqual(ruleRefreshState(null, false, ''), idle)
  assert.deepEqual(ruleRefreshState(null, true, ''), { active: true, blocking: true, collecting: false })
  assert.deepEqual(ruleRefreshState(state('READY', false, 118), false, ''), idle)
  assert.deepEqual(ruleRefreshState(state('READY', false, 118), true, ''), { active: true, blocking: false, collecting: false })
  assert.deepEqual(ruleRefreshState(state('READY', true, 118), false, ''), { active: true, blocking: false, collecting: true })
})

test('자료 대기 상태에서 실제 수집 중일 때만 자동 안내한다', () => {
  for (const status of ['LOADING', 'STALE', 'SOURCE_UNAVAILABLE', 'BUSY']) {
    assert.deepEqual(ruleRefreshState(state(status, true), false, ''), { active: true, blocking: true, collecting: true }, status)
    assert.deepEqual(ruleRefreshState(state(status, false), false, ''), idle, status)
    assert.equal(ruleRefreshState(state(status, false), true, '').blocking, false, '일반 재조회가 수집 시작을 뜻하지 않는다')
  }
})

test('거래 유의·지원 제한·비활성 상태는 수동 진행 보기만 가능하다', () => {
  for (const status of ['CAUTION', 'NOT_LISTED', 'DISABLED']) {
    assert.deepEqual(ruleRefreshState(state(status, true), false, ''), { active: true, blocking: false, collecting: true }, status)
  }
})

test('오류는 남은 수집 플래그나 요청 상태보다 우선한다', () => {
  assert.deepEqual(ruleRefreshState(state('LOADING', true), true, '조회 오류'), idle)
  assert.deepEqual(ruleRefreshState(null, true, '조회 오류'), idle)
})

const overviewSource = await readFile(new URL('../src/components/InvestmentMarketOverview.vue', import.meta.url), 'utf8')
const dialogSource = await readFile(new URL('../src/components/RuleRefreshDialog.vue', import.meta.url), 'utf8')
function compileSetup(source) {
  const script = source.match(/<script setup lang="ts">([\s\S]*?)<\/script>/)[1].replace(/^import .*$/gm, '')
  return ts.transpileModule(script, { compilerOptions: { target: ts.ScriptTarget.ES2022, module: ts.ModuleKind.ESNext } }).outputText
}
const overviewCode = compileSetup(overviewSource), dialogCode = compileSetup(dialogSource)
async function flush() { await nextTick(); await new Promise(setImmediate); await nextTick() }

function feed(status = 'READY', refreshing = false) {
  const value = ruleFixture(ethMarket, new Date().toISOString(), 12)
  value.source.candleCounts['1w'] = 118
  const held = holdRuleFixture(ruleFixture(ethMarket, value.asOf, 12))
  value.periods[2] = held.periods[2]
  value.trendState.timeframes[2] = held.trendState.timeframes[2]
  value.trendState.timeframes[2].candleCount = 118
  if (status !== 'READY') holdRuleFixture(value, status)
  value.source.refreshing = refreshing
  return value
}

function overview(t) {
  const requests = [], jobs = new Map(), intervals = new Map(), unmount = []
  let sequence = 0, clock = 0, mounted
  const scope = effectScope()
  const bindings = {
    computed, ref, watch, ruleRefreshState, parseTimingFeed, explanationId, isAltRuleMarket, Error, AbortController, URLSearchParams,
    document: { visibilityState: 'visible' },
    defineProps: () => ({ provider: ethMarket.provider, market: ethMarket, accountId: 12, mode: 'comparison' }),
    defineEmits: () => () => {}, onMounted: callback => { mounted = callback }, onBeforeUnmount: callback => unmount.push(callback),
    setTimeout: (callback, delay) => { const key = ++sequence; jobs.set(key, { callback, due: clock + delay }); return key },
    clearTimeout: key => jobs.delete(key),
    setInterval: (callback, delay) => { const key = ++sequence; intervals.set(key, { callback, delay }); return key },
    clearInterval: key => intervals.delete(key),
    fetch: (url, options) => new Promise((resolve, reject) => requests.push({ url, options, resolve, reject })),
  }
  const component = scope.run(() => runInNewContext(`(() => { ${overviewCode}\nreturn { load, feed, busy, error, progress, showProgress }; })()`, bindings))
  t.after(() => { for (const callback of unmount) callback(); scope.stop() })
  return { ...component, requests,
    mount: () => mounted(),
    advance: async ms => {
      await flush()
      clock += ms
      for (const [key, job] of [...jobs]) if (job.due <= clock) { jobs.delete(key); job.callback() }
      await flush()
    },
    respond: async (value, status = 200) => { requests.at(-1).resolve(Response.json(value, { status })); await flush() },
    poll: async delay => { for (const job of intervals.values()) if (job.delay === delay) job.callback(); await flush() },
  }
}

test('실제 초기 load는 지연 후 안내를 열고 READY·주봉 118개 응답에서 닫는다', async t => {
  const app = overview(t)
  app.mount()
  assert.equal(app.requests.length, 1)
  await app.advance(349)
  assert.equal(app.showProgress.value, false)
  await app.advance(1)
  assert.equal(app.showProgress.value, true)
  await app.respond(feed())
  assert.equal(app.feed.value.source.candleCounts['1w'], 118)
  assert.equal(app.feed.value.periods[2].quality, 'HELD')
  assert.equal(app.showProgress.value, false)
  assert.equal(app.progress.value.active, false)
})

test('빠른 초기 응답은 안내 예약을 취소하여 팝업을 깜박이지 않는다', async t => {
  const app = overview(t)
  app.mount()
  await app.respond(feed())
  await app.advance(350)
  assert.equal(app.showProgress.value, false)
})

test('안내 해제 뒤 같은 수집의 15초 조회는 계속되고 자동 재등장하지 않는다', async t => {
  const app = overview(t)
  app.mount()
  await app.respond(feed('LOADING', true))
  await app.advance(350)
  assert.equal(app.showProgress.value, true)
  app.showProgress.value = false // Dialog dismiss event's actual parent binding.
  assert.equal(app.requests[0].options.signal.aborted, false)
  await app.poll(15000)
  assert.equal(app.requests.length, 2)
  await app.respond(feed('LOADING', true))
  await app.advance(350)
  assert.equal(app.showProgress.value, false)
  assert.equal(app.progress.value.active, true)
  app.showProgress.value = true // The visible '갱신 진행 보기' button.
  assert.equal(app.showProgress.value, true)
  await app.poll(15000)
  await app.respond(feed())
  assert.equal(app.showProgress.value, false)
  assert.equal(app.progress.value.active, false)
  assert.match(overviewSource, /@dismiss="showProgress=false"/)
  assert.match(overviewSource, /@click="showProgress=true">갱신 진행 보기/)
})

test('READY 백그라운드 수집과 60초 조회는 자동 팝업을 열지 않는다', async t => {
  const app = overview(t)
  app.mount()
  await app.respond(feed())
  await app.poll(60000)
  assert.equal(app.requests.length, 2)
  await app.advance(350)
  assert.equal(app.showProgress.value, false)
  await app.respond(feed('READY', true))
  await app.advance(350)
  assert.equal(app.progress.value.collecting, true)
  assert.equal(app.progress.value.blocking, false)
  assert.equal(app.showProgress.value, false)
  await app.poll(15000)
  await app.respond(feed('READY', true))
  await app.advance(350)
  assert.equal(app.showProgress.value, false)
})

test('수집 중단과 조회 오류는 안내를 닫고 오류 뒤 자동 재등장을 막는다', async t => {
  for (const outcome of ['paused', 'error']) {
    const app = overview(t)
    app.mount()
    await app.respond(feed('LOADING', true))
    await app.advance(350)
    assert.equal(app.showProgress.value, true)
    await app.poll(15000)
    if (outcome === 'error') await app.respond({}, 503)
    else await app.respond(feed('LOADING', false))
    assert.equal(app.showProgress.value, false)
    assert.equal(app.progress.value.active, false)
    await app.advance(350)
    assert.equal(app.showProgress.value, false)
  }
})

test('완료 뒤 별도의 수집이 시작되면 새 episode 안내를 한 번 표시한다', async t => {
  const app = overview(t)
  app.mount()
  await app.respond(feed('LOADING', true))
  await app.advance(350)
  app.showProgress.value = false
  await app.poll(15000)
  await app.respond(feed())
  await app.poll(60000)
  await app.respond(feed('LOADING', true))
  await app.advance(350)
  assert.equal(app.showProgress.value, true)
})

test('실제 dialog watcher가 native modal을 열고 닫으며 다른 modal을 가리지 않는다', async t => {
  const props = reactive({ open: false }), events = [], unmount = [], scope = effectScope()
  let other = null, opened = 0, closed = 0
  class FakeHTMLElement {
    isConnected = true
    focused = 0
    matches() { return false }
    focus() { this.focused++ }
  }
  const previousFocus = new FakeHTMLElement()
  const bindings = { ref, watch, nextTick, useId: () => 'refresh-test', defineProps: () => props,
    defineEmits: () => event => events.push(event), onBeforeUnmount: callback => unmount.push(callback),
    HTMLElement: FakeHTMLElement, document: { querySelector: () => other, activeElement: previousFocus, body: {} } }
  const component = scope.run(() => runInNewContext(`(() => { ${dialogCode}\nreturn { dialog, onClosed }; })()`, bindings))
  component.dialog.value = { open: false, showModal() { this.open = true; opened++ }, close() { this.open = false; closed++ } }
  t.after(() => { for (const callback of unmount) callback(); scope.stop() })
  await flush()
  props.open = true
  await flush()
  assert.equal(opened, 1)
  assert.equal(component.dialog.value.open, true)
  props.open = false
  await flush()
  assert.equal(closed, 1)
  component.onClosed()
  assert.equal(previousFocus.focused, 1)
  other = { open: true }
  props.open = true
  await flush()
  assert.equal(opened, 1)
  assert.deepEqual(events, ['dismiss', 'dismiss'])
  assert.match(dialogSource, /@cancel\.prevent="emit\('dismiss'\)"/)
  assert.match(dialogSource, /aria-label="갱신 안내 닫기"[^>]*@click="emit\('dismiss'\)"/)
})

test('갱신 안내는 현재 개수와 주간 이력 한계를 구분하고 해제 버튼을 렌더링한다', async () => {
  const server = await createServer({ configFile: false, plugins: [vue()], server: { middlewareMode: true, hmr: false }, appType: 'custom', logLevel: 'error' })
  try {
    const { default: Dialog } = await server.ssrLoadModule('/src/components/RuleRefreshDialog.vue')
    const context = {}
    await renderToString(createSSRApp(Dialog, { open: false, asset: 'LINK', symbol: 'LINKUSDT', provider: 'BINANCE_SPOT', collecting: true, source: state().source }), context)
    const html = context.teleports.body
    for (const word of ['LINK 분석 자료 갱신 중', '현재 보관한 마감 봉', '118', '완료율이 아니에요', '주간 분석은 이력 부족', '기다리지 않고 화면 보기', '창을 닫아도']) assert.ok(html.includes(word), word)
    assert.match(html, /aria-labelledby=/)
    assert.match(html, /aria-describedby=/)
  } finally { await server.close() }
})
