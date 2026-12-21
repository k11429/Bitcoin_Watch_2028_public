import test from 'node:test'
import assert from 'node:assert/strict'
import { readFile } from 'node:fs/promises'
import { createServer } from 'vite'
import { createSSRApp } from 'vue'
import { renderToString } from 'vue/server-renderer'
import { collectionIds, legacyCollectionIds, parseCollectionQuality, qualityOutcome, qualityGap, qualityGapHelp, createCollectionQualityLoader } from '../src/collectionQuality.ts'
const asOf = '2026-09-10T00:00:00Z'
function fixture() {
  return { version: 'collection-quality-v2', from: '2026-09-09T00:00:00Z', asOf, windowHours: 24,
    rows: collectionIds.map(collector => ({ collector, label: collector, recordedRuns: 3, successes: 1, sourceFailures: 1, storageFailures: 1,
      firstAttemptAt: '2026-09-09T12:00:00Z', lastAttemptAt: '2026-09-09T23:00:00Z', lastSuccessAt: '2026-09-09T12:00:01Z', lastRecordedStatus: 'STORAGE_ERROR',
      longestGap: { from: '2026-09-09T12:00:00Z', to: '2026-09-09T23:00:00Z', seconds: 39600 }, runtimeStorageError: false })),
    notes: ['저장된 기록이며 전체 가동률이 아니에요.'] }
}
function sevenDayFixture() {
  const value = fixture(); value.version = 'collection-quality-v4'; value.windowHours = 168; value.from = '2026-09-03T00:00:00Z'
  value.rows.forEach(row => { row.failureDetails = { total: 2, limit: 5, omitted: 0, items: [
    { id: '00000000-0000-0000-0000-000000000002', attemptedAt: '2026-09-09T23:00:00Z', completedAt: '2026-09-09T23:00:01Z', status: 'STORAGE_ERROR', followingSuccess: null },
    { id: '00000000-0000-0000-0000-000000000001', attemptedAt: '2026-09-09T22:00:00Z', completedAt: '2026-09-09T22:00:01Z', status: 'SOURCE_ERROR', followingSuccess: null },
  ] } })
  return value
}
const ok = data => ({ ok: true, status: 200, json: async () => data })
const deferred = () => { let resolve; const promise = new Promise(r => { resolve = r }); return { resolve, promise } }

test('집계 분모·시간 범위·중복 공급자·간격의 정합성을 검증한다', () => {
  assert.equal(parseCollectionQuality(fixture()).rows.length, 8)
  for (const change of [f => f.rows.pop(), f => f.rows[1] = f.rows[0], f => f.windowHours = 72, f => f.from = '2026-09-01T00:00:00Z',
    f => f.rows[0].successes = 10, f => f.rows[0].recordedRuns = NaN, f => f.rows[0].longestGap.seconds = 20,
    f => f.rows[0].lastAttemptAt = '2099-01-01T00:00:00Z', f => f.rows[0].runtimeStorageError = undefined,
    f => f.rows[0].longestGap = null, f => f.rows[0].lastRecordedStatus = 'UNKNOWN']) {
    const f = fixture(); change(f); assert.throws(() => parseCollectionQuality(f))
  }
})

test('v4는 24시간과 정확한 7일 범위만 허용한다', () => {
  const report = parseCollectionQuality(sevenDayFixture())
  assert.equal(report.windowHours, 168); assert.equal(report.rows.length, 8)
  const wrongVersion = sevenDayFixture(); wrongVersion.version = 'collection-quality-v3'; assert.throws(() => parseCollectionQuality(wrongVersion))
  const wrongFrom = sevenDayFixture(); wrongFrom.from = '2026-09-03T00:00:01Z'; assert.throws(() => parseCollectionQuality(wrongFrom))
})

test('구형 6개 응답은 유지하고 신형 예상치 누락·정산 항목 혼합은 거부한다', () => {
  const old = fixture(); old.version = 'collection-quality-v1'; old.rows = old.rows.slice(0, 6)
  assert.equal(parseCollectionQuality(old).rows.length, legacyCollectionIds.length)
  for (const change of [f => f.rows[7].collector = 'BYBIT', f => f.rows = f.rows.slice(0, 6),
    f => f.version = 'collection-quality-v1', f => f.version = 'collection-quality-v3']) {
    const f = fixture(); change(f); assert.throws(() => parseCollectionQuality(f))
  }
  old.rows[5].collector = 'BYBIT_FUNDING_QUOTE'; assert.throws(() => parseCollectionQuality(old))
})

test('예상치 실행은 기존 정산 성공과 별개이고 미기록 기간을 정상으로 만들지 않는다', () => {
  const f = fixture()
  Object.assign(f.rows[5], { recordedRuns: 3, successes: 3, sourceFailures: 0, storageFailures: 0, lastRecordedStatus: 'SUCCESS' })
  Object.assign(f.rows[7], { recordedRuns: 0, successes: 0, sourceFailures: 0, storageFailures: 0,
    firstAttemptAt: null, lastAttemptAt: null, lastSuccessAt: null, longestGap: null, lastRecordedStatus: 'NO_RECORDS' })
  const parsed = parseCollectionQuality(f)
  assert.match(qualityOutcome(parsed.rows[5]), /저장 성공/)
  assert.match(qualityOutcome(parsed.rows[7]), /실행 기록 없음/)
  assert.match(qualityOutcome({ ...parsed.rows[7], runtimeStorageError: true }), /저장 오류 미해결/)
  assert.equal(parsed.rows[7].storageFailures, 0)
})
test('무기록·단일 시각·현재 미저장 오류는 정상 성공으로 표현하지 않는다', () => {
  const f = fixture(); Object.assign(f.rows[0], { recordedRuns: 0, successes: 0, sourceFailures: 0, storageFailures: 0,
    firstAttemptAt: null, lastAttemptAt: null, lastSuccessAt: null, longestGap: null, lastRecordedStatus: 'NO_RECORDS' })
  assert.equal(parseCollectionQuality(f).rows[0].recordedRuns, 0)
  assert.match(qualityOutcome(f.rows[0]), /실행 기록 없음/); assert.match(qualityGap(f.rows[0]), /시각 부족/)
  assert.match(qualityOutcome({ ...f.rows[0], runtimeStorageError: true }), /저장 오류 미해결/)
  assert.equal(qualityGap(f.rows[1]), '11시간 0분'); assert.match(qualityGapHelp(f.rows[1]), /서버 중단 시간이나 누락 횟수가 아니에요/)
})
test('조회는 GET만 수행하고 오류 때 이전 성공 결과를 유지하지 않는다', async () => {
  let response = ok(fixture()), expired = 0; const states = [], calls = []
  const loader = createCollectionQualityLoader(async (url, init) => { calls.push({ url, init }); return response }, s => states.push(s), () => expired++)
  await loader.load(); assert.ok(states.at(-1).data)
  for (const [status, error] of [[403, 'FORBIDDEN'], [503, 'UNAVAILABLE'], [401, 'AUTH']]) {
    response = { ok: false, status }; await loader.load(); assert.equal(states.at(-1).error, error); assert.equal(states.at(-1).data, null)
  }
  assert.equal(expired, 1); assert.ok(calls.every(c => c.url.endsWith('/collection-quality') && (!c.init.method || c.init.method === 'GET') && !c.init.body))
  loader.dispose()
})
test('7일 선택은 제한된 hours 매개변수만 보내고 응답 기간을 검증한다', async () => {
  const calls = [], states = []
  const loader = createCollectionQualityLoader(async (url, init) => { calls.push({ url, init }); return ok(sevenDayFixture()) }, state => states.push(state))
  await loader.load(168)
  assert.equal(calls[0].url, '/api/v1/market/history/collection-quality?hours=168')
  assert.equal(states.at(-1).data.windowHours, 168); assert.equal(states.at(-1).error, null)
  loader.dispose()
})
test('이전 응답과 해제된 계정의 늦은 401은 현재 화면을 덮어쓰지 않는다', async () => {
  const pending = [], states = []; let expired = 0
  const loader = createCollectionQualityLoader(() => { const task = deferred(); pending.push(task); return task.promise }, s => states.push(s), () => expired++)
  const old = loader.load(), newer = loader.load(); pending[1].resolve(ok(fixture())); await newer
  pending[0].resolve({ ok: false, status: 401 }); await old
  assert.ok(states.at(-1).data); assert.equal(expired, 0)
  const last = loader.load(); loader.dispose(); const length = states.length
  pending[2].resolve({ ok: false, status: 401 }); await last
  assert.equal(states.length, length); assert.equal(expired, 0)
})
test('본문까지 시간 제한을 적용하고 잘못된 형식과 타임아웃을 구분한다', async () => {
  const states = []
  const broken = createCollectionQualityLoader(async () => ok({}), s => states.push(s))
  await broken.load(); assert.equal(states.at(-1).error, 'FORMAT'); broken.dispose()
  for (const fetcher of [() => new Promise(() => {}), async () => ({ ok: true, status: 200, json: () => new Promise(() => {}) })]) {
    const loader = createCollectionQualityLoader(fetcher, s => states.push(s), () => {}, 5)
    await loader.load(); assert.equal(states.at(-1).error, 'TIMEOUT'); assert.equal(states.at(-1).data, null); loader.dispose()
  }
})
test('Vue는 시각·분리된 실패 횟수·집계 한계를 렌더링하고 접힐 때 조회하지 않는다', async () => {
  const server = await createServer({ server: { middlewareMode: true, hmr: false }, appType: 'custom', logLevel: 'error' })
  try {
    const { default: Component } = await server.ssrLoadModule('/src/components/IndicatorCollectionQuality.vue')
    const html = await renderToString(createSSRApp(Component, { initialState: { data: fixture(), loading: false, error: null } }))
    for (const text of ['실행 기록 3회', '저장 성공 1회', '원천 실패 1회', '저장 실패 1회', '11시간 0분', 'KST', '자동 갱신하지 않아요', '전체 가동률이 아니에요']) assert.ok(html.includes(text), text)
    assert.doesNotMatch(html, /NaN|undefined|100%|class="healthy"/)
    const failed = await renderToString(createSSRApp(Component, { initialState: { data: null, loading: false, error: 'UNAVAILABLE' } }))
    assert.match(failed, /집계하지 못했어요/); assert.doesNotMatch(failed, /저장 성공 1회/)
    const parent = await readFile(new URL('../src/components/CandleCollectionStatus.vue', import.meta.url), 'utf8')
    const component = await readFile(new URL('../src/components/IndicatorCollectionQuality.vue', import.meta.url), 'utf8')
    assert.match(parent, /지표 수집 이력 · 24시간\/7일/)
    assert.match(parent, /<IndicatorCollectionQuality v-if="indicatorHistoryOpen"/)
    assert.match(component, /loader.dispose\(\)/); assert.doesNotMatch(component, /setInterval/)
  } finally { await server.close() }
})

test('Vue는 24시간·7일 선택을 분리하고 선택한 범위를 표시한다', async () => {
  const server = await createServer({ server: { middlewareMode: true, hmr: false }, appType: 'custom', logLevel: 'error' })
  try {
    const { default: Component } = await server.ssrLoadModule('/src/components/IndicatorCollectionQuality.vue')
    const html = await renderToString(createSSRApp(Component, { initialState: { data: parseCollectionQuality(sevenDayFixture()), loading: false, error: null } }))
    for (const text of ['수집 이력 집계 기간', '24시간', '7일', '최근 7일 지표 수집 실행 이력']) assert.ok(html.includes(text), text)
    assert.match(html, />7일<\/button>/); assert.match(html, /aria-pressed="true"[^>]*>7일/)
    assert.doesNotMatch(html, /NaN|undefined|100%/)
  } finally { await server.close() }
})

test('Vue는 정산 전 예상치 두 항목과 기록 시작 한계를 구분해 보여준다', async () => {
  const server = await createServer({ server: { middlewareMode: true, hmr: false }, appType: 'custom', logLevel: 'error' })
  try {
    const { default: Component } = await server.ssrLoadModule('/src/components/IndicatorCollectionQuality.vue')
    const f = fixture()
    f.rows[4].label = 'Binance 정산 Funding·OI'; f.rows[5].label = 'Bybit 정산 Funding·OI'
    f.rows[6].label = 'Binance 정산 전 Funding 예상치'; f.rows[7].label = 'Bybit 정산 전 Funding 예상치'
    f.notes.push('예상치 실행 이력은 이 기능 적용 후부터 기록하며 이전 시도는 복원하지 않아요.')
    Object.assign(f.rows[7], { recordedRuns: 0, successes: 0, sourceFailures: 0, storageFailures: 0,
      firstAttemptAt: null, lastAttemptAt: null, lastSuccessAt: null, longestGap: null, lastRecordedStatus: 'NO_RECORDS' })
    const html = await renderToString(createSSRApp(Component, { initialState: { data: parseCollectionQuality(f), loading: false, error: null } }))
    for (const label of ['Binance 정산 Funding·OI', 'Bybit 정산 Funding·OI', 'Binance 정산 전 Funding 예상치', 'Bybit 정산 전 Funding 예상치', '적용 후부터 기록', '집계 구간의 실행 기록 없음']) assert.ok(html.includes(label), label)
    assert.equal((html.match(/<h4\b[^>]*>/g) ?? []).length, 8)
    assert.doesNotMatch(html, /NaN|undefined|100%/)
  } finally { await server.close() }
})
