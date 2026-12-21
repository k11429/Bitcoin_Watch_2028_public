import test from 'node:test'
import assert from 'node:assert/strict'
import { createWindowsLoader, parseWindowsReport, changeText, signedValue, windowKeys, windowHelp } from '../src/derivativesWindows.ts'
import { readFile } from 'node:fs/promises'
import { createServer } from 'vite'
import { createSSRApp } from 'vue'
import { renderToString } from 'vue/server-renderer'

const asOf = new Date().toISOString(), baselineAt = new Date(Date.now() - 300000).toISOString()
function fixture() {
  return { version: 'derivatives-windows-v1', asOf, appliedToRegime: false, providers: ['BINANCE_FUTURES', 'BYBIT'].map(provider => ({
    provider, symbol: 'BTCUSDT', source: 'https://example.test',
    oi: { status: 'READY', currentAt: asOf, quantityBtc: 12345.67, notionalUsdt: 1234567000, basis: 'single-side', windows: windowKeys.map(window => ({ window, status: 'READY', change: 1.25, unit: '%', currentAt: asOf, baselineAt })) },
    live: { status: 'READY', currentAt: asOf, ratePercent: 0.02, nextFundingAt: asOf, intervalMinutes: 480, source: 'https://example.test/ticker', windows: windowKeys.map(window => ({ window, status: 'INSUFFICIENT_HISTORY', change: null, unit: '%p', currentAt: asOf, baselineAt: null })) },
    settled: { status: 'READY', intervalQuality: 'UNVERIFIED_INTERVAL', previousChangePp: null, truncated: false, observed24h: 1, history7d: [{ at: baselineAt, ratePercent: -0.01 }] },
  })) }
}
const response = data => ({ ok: true, status: 200, json: async () => data })
test('validates providers, six windows, units, finite values and nulls', () => {
  assert.equal(parseWindowsReport(fixture()).providers.length, 2)
  for (const mutate of [v => v.providers.pop(), v => v.providers[1] = v.providers[0], v => v.providers[0].oi.windows.pop(),
    v => v.providers[0].live.windows[0].unit = '%', v => v.providers[0].oi.quantityBtc = NaN,
    v => v.providers[0].live.windows[0].change = 0, v => v.appliedToRegime = true]) {
    const data = fixture(); mutate(data); assert.throws(() => parseWindowsReport(data))
  }
})
test('percentage point units, zeros, tiny movements and unavailable values are distinct', () => {
  assert.equal(signedValue(0.01, '%p'), '+0.0100%p'); assert.equal(signedValue(-0.01, '%p'), '-0.0100%p')
  assert.equal(signedValue(0, '%p'), '0.0000%p'); assert.equal(signedValue(null, '%'), '—')
  assert.equal(signedValue(0.0000001, '%p'), '+0.0001%p 미만')
  const row = fixture().providers[0].live.windows[0]
  assert.equal(changeText(row), '—'); assert.match(windowHelp(row), /실제 지급한 Funding/)
  assert.equal(changeText({ ...row, status: 'UNKNOWN', change: 10 }), '—')
})
test('loader handles auth, malformed responses, failure and disposal without stale account data', async () => {
  for (const [reply, expected] of [[{ ok: false, status: 401 }, 'AUTH'], [{ ok: false, status: 500 }, 'ERROR'], [response({}), 'ERROR']]) {
    const states = []; const loader = createWindowsLoader(async () => reply, s => states.push(s))
    await loader.load(); assert.equal(states.at(-1).error, expected); assert.equal(states.at(-1).data, null); loader.dispose()
  }
  let resolve
  const states = [], loader = createWindowsLoader(() => new Promise(r => { resolve = r }), s => states.push(s))
  const pending = loader.load(); loader.dispose(); resolve(response(fixture())); await pending
  assert.equal(states.length, 1)
})
test('older in-flight responses cannot overwrite a newer request', async () => {
  const pending = [], states = []
  const loader = createWindowsLoader(() => new Promise(resolve => pending.push(resolve)), s => states.push(s))
  const a = loader.load(), b = loader.load()
  pending[1](response(fixture())); await b
  pending[0]({ ok: false, status: 401 }); await a
  assert.equal(states.at(-1).error, null); assert.equal(states.at(-1).data.version, 'derivatives-windows-v1'); loader.dispose()
})
test('Vue renders compact six-row table, sources, settled separation and accessible controls', async () => {
  const server = await createServer({ server: { middlewareMode: true, hmr: false }, appType: 'custom', logLevel: 'error' })
  try {
    const { default: Component } = await server.ssrLoadModule('/src/components/DerivativesWindows.vue')
    const html = await renderToString(createSSRApp(Component, { initialState: { data: fixture(), loading: false, error: null } }))
    for (const text of ['12,345.67', '1,234,567,000', '+1.25%', '7d', '정산 전 Funding', '정산 완료 Funding', '비교 이력 부족', '0% 변화가 아니에요', 'KST']) assert.ok(html.includes(text), text)
    assert.match(html, /scope="col"/); assert.match(html, /scope="row"/); assert.match(html, /aria-pressed="true"/); assert.match(html, /<details/)
    assert.doesNotMatch(html, /NaN|undefined/)
    const file = await readFile(new URL('../src/components/DerivativesWindows.vue', import.meta.url), 'utf8')
    assert.match(file, /clearInterval\(poll\)/); assert.match(file, /loader.dispose\(\)/); assert.match(file, /@media \(max-width: 700px\)/)
    const app = await readFile(new URL('../src/App.vue', import.meta.url), 'utf8')
    assert.match(app, /<DerivativesWindows v-if="user" :key="user.id" @expired="expireMarketSession"/)
  } finally { await server.close() }
})
