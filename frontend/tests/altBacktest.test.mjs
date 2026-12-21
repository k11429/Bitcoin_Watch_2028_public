import test from 'node:test'
import assert from 'node:assert/strict'
import { readFile } from 'node:fs/promises'
import { runInNewContext } from 'node:vm'
import ts from 'typescript'
import { computed, ref, nextTick, createSSRApp } from 'vue'
import { createServer } from 'vite'
import vue from '@vitejs/plugin-vue'
import { renderToString } from 'vue/server-renderer'
import * as backtest from '../src/backtest.ts'
import { solUpbit, solBinance, btcUpbit, fixtureRequest, historyFixture, jobFixture } from './fixtures/alt-backtest.mjs'

test('알트 수집 작업은 요청 종목·거래소·계정과 정확히 일치해야 한다', () => {
  for (const market of [solUpbit, solBinance]) {
    const request = fixtureRequest(market), job = jobFixture(request)
    assert.equal(backtest.parseBacktestJob(job, request, 12).status, 'COLLECTING')
    for (const account of [undefined, 0, 13, 12.5]) assert.throws(() => backtest.parseBacktestJob(job, request, account))
    for (const field of ['provider', 'symbol', 'timeframe', 'from', 'through', 'feePercent', 'slippagePercent']) {
      const wrong = { ...request, [field]: typeof request[field] === 'number' ? request[field] + 0.01 : 'wrong' }
      assert.throws(() => backtest.parseBacktestJob(job, wrong, 12), field)
    }
    for (const account of [null, undefined, 13, -1]) assert.throws(() => backtest.parseBacktestJob({ ...job, accountId: account }, request, 12))
  }
})

test('허위 수집 상태·범위·커서·수량·계정은 파서가 거절한다', () => {
  const request = fixtureRequest()
  const changes = [
    job => { job.status = 'QUEUED' }, job => { job.accountId = 13 },
    job => { job.history.status = 'COMPLETE' }, job => { job.history.totalRanges = 3 },
    job => { job.history.completedRanges = 3 }, job => { job.history.completedRanges = -1 },
    job => { job.history.fetchedPages = 81 }, job => { job.history.fetchedPages = 0.5 },
    job => { job.history.storedCandles = 24001 }, job => { job.history.notes = [12] },
    job => { job.history.ranges[1].timeframe = '1d' }, job => { job.history.ranges[0].timeframe = '1h' },
    job => { job.history.ranges[0].status = 'INVENTED' }, job => { job.history.ranges[0].candles = -1 },
    job => { job.history.ranges[0].expectedIntervals = 12001 },
    job => { job.history.ranges[0].candles = job.history.ranges[0].expectedIntervals + 1 },
    job => { job.history.ranges[0].cursorBefore = '1990-01-01T00:00:00Z' },
    job => { job.history.ranges[0].from = job.history.ranges[0].through },
    job => { job.history.ranges[0].through = 'not-a-time' },
  ]
  for (const change of changes) {
    const job = jobFixture(request)
    change(job)
    assert.throws(() => backtest.parseBacktestJob(job, request, 12), change.toString())
  }
})

test('선택 봉과 상위 봉 수집 범위, 중단 상태 및 BTC 이전 응답을 수용한다', () => {
  for (const timeframe of ['4h', '1d', '1w']) {
    const request = { ...fixtureRequest(), timeframe }
    const history = historyFixture(request, 2)
    assert.equal(history.totalRanges, timeframe === '1w' ? 1 : 2)
    assert.equal(backtest.parseBacktestJob({ ...jobFixture(request, 'RUNNING'), history }, request, 12).history.status, 'READY')
  }
  const request = fixtureRequest()
  assert.equal(backtest.parseBacktestJob(jobFixture(request, 'FAILED'), request, 12).history.status, 'PAUSED')
  assert.equal(backtest.historyStatusLabel('PENDING'), '수집 대기')
  assert.match(backtest.historyStatusLabel('READY'), /완료/)
  const btc = fixtureRequest(btcUpbit)
  for (const status of ['RUNNING', 'COMPLETED', 'FAILED']) assert.equal(backtest.parseBacktestJob(jobFixture(btc, status), btc).status, status)
  assert.throws(() => backtest.parseBacktestJob(jobFixture(btc), btc))
})

const source = await readFile(new URL('../src/components/InvestmentBacktest.vue', import.meta.url), 'utf8')
const script = source.match(/<script setup lang="ts">([\s\S]*?)<\/script>/)[1].replace(/^import .*$/gm, '')
const compiled = ts.transpileModule(script, { compilerOptions: { target: ts.ScriptTarget.ES2022, module: ts.ModuleKind.ESNext } }).outputText
async function flush() { await nextTick(); await new Promise(setImmediate); await nextTick() }

function component(t, { market = solUpbit, accountId = 12, token = { headerName: 'X-CSRF-TOKEN', token: 'fixture-only' },
  post, csrf, steps = ['RUNNING', 'COMPLETED'] } = {}) {
  const calls = [], events = [], timers = new Map(), unmount = []
  let nextTimer = 0, submitted, disposed = false
  const fetcher = async (url, options = {}) => {
    calls.push({ url, options })
    if (url === '/api/v1/auth/csrf') return csrf ? csrf() : Response.json(token)
    if (url === '/api/v1/market/backtests' && options.method === 'POST') {
      submitted = JSON.parse(options.body)
      return post ? post(submitted) : Response.json(jobFixture(submitted, market.asset === 'BTC' ? 'RUNNING' : 'COLLECTING'))
    }
    assert.ok(url.startsWith('/api/v1/market/backtests/'), 'only local fixture URLs are permitted')
    const step = steps.shift()
    if (step instanceof Error) throw step
    if (typeof step === 'function') return step(submitted)
    assert.ok(step, 'unexpected extra status poll')
    return Response.json(jobFixture(submitted, step))
  }
  const bindings = { ...backtest, computed, ref, Error, Headers, AbortController,
    defineProps: () => ({ provider: market.provider, market, accountId }), defineEmits: () => event => events.push(event),
    onBeforeUnmount: callback => unmount.push(callback), fetch: fetcher,
    setTimeout: (callback, delay) => { const id = ++nextTimer; timers.set(id, { callback, delay }); return id },
    clearTimeout: id => timers.delete(id),
  }
  const app = runInNewContext(`(() => { ${compiled}\nreturn { run, resume, job, busy, error, result, history, phase, from, through, timeframe, fee, slippage }; })()`, bindings)
  const request = fixtureRequest(market)
  app.from.value = request.from
  app.through.value = request.through
  const dispose = () => { if (!disposed) { disposed = true; for (const callback of unmount) callback() } }
  t.after(dispose)
  return { ...app, calls, events, dispose, request,
    posts: () => calls.filter(call => call.options.method === 'POST'),
    polls: () => calls.filter(call => call.url.startsWith('/api/v1/market/backtests/')),
    poll: async () => { for (const [id, timer] of [...timers]) if (timer.delay === 2000) { timers.delete(id); timer.callback() } await flush() },
  }
}

test('실제 알트 실행은 정확한 계정 헤더·종목·CSRF를 한 번 POST하고 단계별 GET 결과를 표시한다', async t => {
  for (const market of [solUpbit, solBinance]) {
    const app = component(t, { market, steps: ['COLLECTING', 'RUNNING', 'COMPLETED'] })
    await app.run()
    assert.equal(app.posts().length, 1)
    assert.deepEqual(JSON.parse(app.posts()[0].options.body), app.request)
    for (const call of app.calls) assert.equal(call.options.headers.get('X-Watchlist-Account'), '12')
    assert.equal(app.posts()[0].options.headers.get('X-CSRF-TOKEN'), 'fixture-only')
    assert.equal(app.job.value.status, 'COLLECTING')
    assert.equal(app.result.value, null)
    assert.equal(app.phase.value, '장기 이력 수집 중')
    await app.run()
    assert.equal(app.posts().length, 1, '중복 클릭은 새로운 작업을 만들지 않는다')
    await app.poll()
    assert.equal(app.job.value.status, 'COLLECTING')
    await app.poll()
    assert.equal(app.job.value.status, 'RUNNING')
    assert.equal(app.history.value.status, 'READY')
    await app.poll()
    assert.equal(app.job.value.status, 'COMPLETED')
    assert.equal(app.busy.value, false)
    assert.equal(app.result.value.request.symbol, market.symbol)
    assert.equal(app.result.value.strategies.length, 3)
    for (const call of app.polls()) {
      assert.equal(call.options.headers.get('X-Watchlist-Account'), '12')
      assert.equal(call.options.method ?? 'GET', 'GET')
      assert.equal(call.url, '/api/v1/market/backtests/' + app.job.value.id)
    }
  }
})

test('연결 오류는 수집 진행을 보존하고 진행 다시 확인은 같은 작업 GET만 실행한다', async t => {
  const app = component(t, { steps: [new TypeError('검수용 연결 오류'), 'RUNNING', 'COMPLETED'] })
  await app.run()
  const id = app.job.value.id, stored = app.history.value.storedCandles
  await app.poll()
  assert.equal(app.busy.value, false)
  assert.match(app.error.value, /연결 오류/)
  assert.equal(app.history.value.storedCandles, stored)
  assert.equal(app.job.value.id, id)
  await app.resume()
  assert.equal(app.posts().length, 1)
  assert.equal(app.calls.filter(call => call.url === '/api/v1/auth/csrf').length, 1)
  assert.equal(app.job.value.status, 'RUNNING')
  assert.equal(app.error.value, '')
  await app.poll()
  assert.equal(app.job.value.status, 'COMPLETED')
})

test('수집 작업 실패도 보관 자료 진행을 남기며 계산 결과를 만들지 않는다', async t => {
  const app = component(t, { steps: ['FAILED'] })
  await app.run()
  await app.poll()
  assert.equal(app.job.value.status, 'FAILED')
  assert.equal(app.history.value.status, 'PAUSED')
  assert.ok(app.history.value.storedCandles > 0)
  assert.equal(app.result.value, null)
  assert.equal(app.busy.value, false)
  assert.match(app.error.value, /보관 자료는 유지/)
})

test('계정이 없거나 CSRF 토큰이 잘못되면 백테스트 POST를 실행하지 않는다', async t => {
  const absent = component(t, { accountId: null })
  await absent.run()
  assert.equal(absent.calls.length, 0)
  assert.match(absent.error.value, /현재 계정 확인/)
  const invalidToken = component(t, { token: { headerName: 'X-CSRF-TOKEN' } })
  await invalidToken.run()
  assert.equal(invalidToken.posts().length, 0)
  assert.match(invalidToken.error.value, /보안 토큰/)
})

test('서버의 400 기간 한도 설명과 인증 만료를 사용자에게 전달한다', async t => {
  const range = component(t, { post: () => Response.json({ detail: '준비 구간 포함 12,000개 한도예요. 기간을 줄여 주세요.' }, { status: 400 }) })
  await range.run()
  assert.match(range.error.value, /12,000개 한도.*기간을 줄여/)
  assert.equal(range.busy.value, false)
  const expired = component(t, { post: () => Response.json({}, { status: 412 }) })
  await expired.run()
  assert.deepEqual(expired.events, ['expired'])
  assert.match(expired.error.value, /로그인/)
})

test('조회 응답의 계정이나 종목이 바뀌면 기존 진행은 보존하고 결과를 거절한다', async t => {
  for (const alter of [job => { job.accountId = 13 }, job => { job.request.symbol = 'KRW-ETH' }]) {
    const app = component(t, { steps: [request => { const job = jobFixture(request, 'COMPLETED'); alter(job); return Response.json(job) }] })
    await app.run()
    const id = app.job.value.id
    await app.poll()
    assert.equal(app.job.value.id, id)
    assert.equal(app.job.value.status, 'COLLECTING')
    assert.equal(app.result.value, null)
    assert.equal(app.busy.value, false)
    assert.match(app.error.value, /형식/)
  }
})

test('이전 종목의 늦은 응답과 해제 뒤 CSRF 응답은 새 화면 작업에 영향을 주지 않는다', async t => {
  let releasePost, releaseCsrf
  const old = component(t, { post: request => new Promise(resolve => { releasePost = () => resolve(Response.json(jobFixture(request, 'COMPLETED'))) }) })
  const running = old.run()
  await flush()
  old.dispose()
  assert.equal(old.posts()[0].options.signal.aborted, true)
  const current = component(t, { market: btcUpbit, steps: ['COMPLETED'] })
  await current.run()
  releasePost()
  await running
  assert.equal(old.job.value, null)
  assert.equal(old.result.value, null)
  assert.equal(current.job.value.request.symbol, 'KRW-BTC')
  await current.poll()
  assert.equal(current.result.value.request.symbol, 'KRW-BTC')
  const beforePost = component(t, { csrf: () => new Promise(resolve => { releaseCsrf = () => resolve(Response.json({ headerName: 'X-CSRF-TOKEN', token: 'fixture-only' })) }) })
  const preparing = beforePost.run()
  beforePost.dispose()
  releaseCsrf()
  await preparing
  assert.equal(beforePost.posts().length, 0)
})

test('BTC 실행은 기존 요청 형식과 계정 헤더 없는 조회 경로를 유지한다', async t => {
  const app = component(t, { market: btcUpbit, accountId: null, steps: ['COMPLETED'] })
  await app.run()
  assert.equal(app.job.value.status, 'RUNNING')
  await app.poll()
  assert.equal(app.result.value.request.symbol, 'KRW-BTC')
  assert.equal(app.history.value, undefined)
  for (const call of app.calls) assert.equal(call.options.headers.has('X-Watchlist-Account'), false)
})

test('실제 알트 백테스트 화면은 선택 종목과 장기 이력·재사용·수집 한도를 설명한다', async () => {
  const server = await createServer({ configFile: false, plugins: [vue()], server: { middlewareMode: true, hmr: false }, appType: 'custom', logLevel: 'error' })
  try {
    const { default: Panel } = await server.ssrLoadModule('/src/components/InvestmentBacktest.vue')
    const html = await renderToString(createSSRApp(Panel, { provider: 'UPBIT', market: solUpbit, accountId: 12 }))
    for (const word of ['SOL · KRW-SOL', 'SOL 장기 이력으로 비교해요', '장기 이력 수집·백테스트 실행', '보관 자료를 재사용', '12,000개', '상위 주간 200개']) assert.ok(html.includes(word), word)
    assert.doesNotMatch(html, /BTC · KRW-BTC|아직 준비 중이에요/)
    assert.match(source, /진행 다시 확인/)
    assert.match(source, /개수는 완료율이 아니에요/)
    const overview = await readFile(new URL('../src/components/InvestmentMarketOverview.vue', import.meta.url), 'utf8')
    assert.match(overview, /InvestmentBacktest :key="`\$\{accountId\}:\$\{provider\}:\$\{symbol\}`"/)
    assert.match(overview, /:market="market" :account-id="accountId"/)
  } finally { await server.close() }
})
