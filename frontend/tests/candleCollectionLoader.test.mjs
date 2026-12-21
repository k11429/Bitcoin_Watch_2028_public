import test from 'node:test'
import assert from 'node:assert/strict'
import { createCollectionLoader } from '../src/candleCollection.ts'
import { fixture, NOW, iso } from './fixtures/candleCollection.mjs'
const deferred = () => { let resolve, reject; const promise = new Promise((yes, no) => { resolve = yes; reject = no }); return { promise, resolve, reject } }
const response = (body, status = 200) => ({ status, ok: status >= 200 && status < 300, json: async () => body })
const factory = (fetcher, timeout = 12000) => {
  const events = []; let expired = 0
  const loader = createCollectionLoader(fetcher, s => events.push(s), () => { expired++ }, () => NOW, timeout)
  return { loader, events, expired: () => expired }
}
test('로그인 세션의 읽기 전용 두 경로만 조회하고 성공 시 함께 교체한다', async () => {
  const f = fixture(), calls = []
  const t = factory(async (url, init) => { calls.push({ url, init }); return response(url.endsWith('recovery') ? f.recovery : f.overview) })
  await t.loader.load()
  assert.equal(t.events.at(-1).error, null); assert.equal(t.events.at(-1).receivedAt, NOW)
  assert.deepEqual(calls.map(c => c.url), ['/api/v1/market/candles/recovery', '/api/v1/market/overview'])
  for (const { init } of calls) { assert.equal(init.credentials, 'same-origin'); assert.equal(init.cache, 'no-store'); assert.equal(init.method, undefined) }
  t.loader.dispose()
})
test('진행 중 중복 새로고침은 추가 요청을 만들지 않는다', async () => {
  const gate = deferred(); let count = 0; const f = fixture()
  const t = factory(async url => { count++; await gate.promise; return response(url.endsWith('recovery') ? f.recovery : f.overview) })
  const first = t.loader.load(); await t.loader.load(); assert.equal(count, 2)
  gate.resolve(); await first; t.loader.dispose()
})
test('로그아웃·해제 뒤 늦게 온 성공 응답은 화면에 반영하지 않는다', async () => {
  const gate = deferred(), f = fixture()
  const t = factory(async url => { await gate.promise; return response(url.endsWith('recovery') ? f.recovery : f.overview) })
  const work = t.loader.load(); const before = t.events.length; t.loader.dispose(); gate.resolve(); await work
  assert.equal(t.events.length, before)
})
test('로그아웃 뒤 늦은 401은 새 로그인 세션을 만료시키지 않는다', async () => {
  const gate = deferred()
  const t = factory(async () => { await gate.promise; return response(null, 401) })
  const work = t.loader.load(); t.loader.dispose(); gate.resolve(); await work
  assert.equal(t.expired(), 0)
})
test('401은 이전 결과를 지우고 한 번만 만료 알림을 보내며 폴링을 잠근다', async () => {
  const f = fixture(); let auth = true, count = 0
  const t = factory(async url => { count++; return auth ? response(url.endsWith('recovery') ? f.recovery : f.overview) : response(null, 401) })
  await t.loader.load(); auth = false; await t.loader.load(); await t.loader.load()
  assert.equal(t.events.at(-1).error, 'AUTH'); assert.equal(t.events.at(-1).payload, null)
  assert.equal(t.expired(), 1); assert.equal(count, 4); t.loader.dispose()
})
test('실패 뒤 이전 성공 자료는 참고로 남고 재조회 성공하면 오류가 해소된다', async () => {
  const f = fixture(); let fail = false
  const t = factory(async url => fail ? response({}, 503) : response(url.endsWith('recovery') ? f.recovery : f.overview))
  await t.loader.load(); fail = true; await t.loader.load()
  assert.equal(t.events.at(-1).error, 'HTTP'); assert.equal(t.events.at(-1).payload.recovery, f.recovery)
  fail = false; await t.loader.load(); assert.equal(t.events.at(-1).error, null); t.loader.dispose()
})
test('잘못된 JSON·구버전 응답·시간 역행은 FORMAT으로 구별한다', async () => {
  let f = fixture()
  const t = factory(async url => response(url.endsWith('recovery') ? f.recovery : f.overview))
  await t.loader.load(); f = fixture(); f.recovery.generatedAt = iso(NOW - 1000); await t.loader.load()
  assert.equal(t.events.at(-1).error, 'FORMAT'); t.loader.dispose()
  const invalid = factory(async () => ({ ok: true, status: 200, json: async () => { throw new SyntaxError() } }))
  await invalid.loader.load(); assert.equal(invalid.events.at(-1).error, 'FORMAT'); invalid.loader.dispose()
})
test('느린 요청은 제한 시간 뒤 중단하고 다음 조회를 허용한다', async () => {
  let slow = true; const f = fixture()
  const t = factory((url, init) => slow ? new Promise((_, reject) => init.signal.addEventListener('abort', () => reject(new Error('aborted'))))
    : Promise.resolve(response(url.endsWith('recovery') ? f.recovery : f.overview)), 10)
  await t.loader.load(); assert.equal(t.events.at(-1).error, 'TIMEOUT'); assert.equal(t.events.at(-1).loading, false)
  slow = false; await t.loader.load(); assert.equal(t.events.at(-1).error, null); t.loader.dispose()
})
test('이전 계정 컴포넌트의 느린 요청이 새 계정 컴포넌트를 덮어쓰지 않는다', async () => {
  const gate = deferred(), f = fixture()
  const old = factory(async () => { await gate.promise; return response(null, 401) })
  const work = old.loader.load(); old.loader.dispose()
  const current = factory(async url => response(url.endsWith('recovery') ? f.recovery : f.overview))
  await current.loader.load(); gate.resolve(); await work
  assert.equal(current.events.at(-1).error, null); assert.equal(old.expired(), 0); current.loader.dispose()
})
test('응답 본문 처리가 멈춰도 전체 조회 제한 시간이 적용된다', async () => {
  const gate = deferred()
  const t = factory(async () => ({ ok: true, status: 200, json: () => gate.promise }), 10)
  await t.loader.load(); assert.equal(t.events.at(-1).error, 'TIMEOUT')
  const count = t.events.length; t.loader.dispose(); gate.resolve({})
  await Promise.resolve(); assert.equal(t.events.length, count)
})
