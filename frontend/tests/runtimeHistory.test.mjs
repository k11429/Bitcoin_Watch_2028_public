import test from 'node:test'
import assert from 'node:assert/strict'
import { readFile } from 'node:fs/promises'
import { createServer } from 'vite'
import { createSSRApp } from 'vue'
import { renderToString } from 'vue/server-renderer'
import { createRuntimeHistoryLoader, parseRuntimeHistory, runtimeDuration, runtimeGapHelp, runtimeGapLabel, runtimeStateLabel } from '../src/runtimeHistory.ts'

const first = '00000000-0000-0000-0000-000000000001', second = '00000000-0000-0000-0000-000000000002'
function fixture(windowHours = 24) {
  return { version: 'runtime-history-v1', from: windowHours === 24 ? '2026-09-10T00:00:00Z' : '2026-09-04T00:00:00Z', asOf: '2026-09-11T00:00:00Z', windowHours,
    heartbeatSeconds: 60, runtimeStorageError: false,
    sessions: [
      { id: second, startedAt: '2026-09-10T12:00:00Z', readyAt: '2026-09-10T12:00:02Z', lastHeartbeatAt: '2026-09-10T23:59:30Z', stoppedAt: null, interruptionDetectedAt: null, state: 'READY', current: true },
      { id: first, startedAt: '2026-09-10T01:00:00Z', readyAt: '2026-09-10T01:00:02Z', lastHeartbeatAt: '2026-09-10T10:00:00Z', stoppedAt: null, interruptionDetectedAt: '2026-09-10T12:00:00Z', state: 'INTERRUPTION_UNCONFIRMED', current: false },
    ], gaps: [{ kind: 'UNCONFIRMED_INTERRUPTION', from: '2026-09-10T10:00:00Z', to: '2026-09-10T12:00:00Z', seconds: 7200, previousSessionId: first, nextSessionId: second }],
    notes: ['이전 중단은 소급 생성하지 않아요.'] }
}
const ok = data => ({ ok: true, status: 200, json: async () => data })

test('실행·생존·중단 근거와 시간 관계를 검증한다', () => {
  const parsed = parseRuntimeHistory(fixture())
  assert.equal(parsed.sessions.length, 2); assert.equal(runtimeStateLabel(parsed.sessions[0]), '현재 서버 실행 중')
  assert.equal(runtimeGapLabel(parsed.gaps[0]), '연속 확인이 끊긴 구간'); assert.equal(runtimeDuration(7200), '2시간 0분')
  assert.match(runtimeGapHelp(parsed.gaps[0]), /정확한 장애 시간이나 원인/)
  const withoutCurrent = fixture(); withoutCurrent.sessions[0].current = false; assert.doesNotThrow(() => parseRuntimeHistory(withoutCurrent))
  for (const change of [f => f.sessions[1].lastHeartbeatAt = '2026-09-10T00:00:00Z',
    f => f.sessions[1].stoppedAt = '2026-09-10T11:00:00Z', f => f.gaps[0].seconds = 1,
    f => f.gaps[0].nextSessionId = first, f => f.heartbeatSeconds = 30, f => f.from = '2026-09-10T00:00:01Z']) {
    const value = fixture(); change(value); assert.throws(() => parseRuntimeHistory(value))
  }
})

test('24시간과 7일만 조회하고 이전 성공 화면을 오류 상태에 남기지 않는다', async () => {
  const calls = [], states = []; let response = ok(fixture(168)), expired = 0
  const loader = createRuntimeHistoryLoader(async (url, init) => { calls.push({ url, init }); return response }, state => states.push(state), () => expired++)
  await loader.load(168); assert.equal(calls[0].url, '/api/v1/system/runtime-history?hours=168'); assert.equal(states.at(-1).data.windowHours, 168)
  response = { ok: false, status: 503 }; await loader.load(24); assert.equal(states.at(-1).data, null); assert.equal(states.at(-1).error, 'UNAVAILABLE')
  response = { ok: false, status: 401 }; await loader.load(); assert.equal(expired, 1); assert.equal(states.at(-1).error, 'AUTH')
  assert.ok(calls.every(call => !call.init.body && (!call.init.method || call.init.method === 'GET'))); loader.dispose()
})

test('서버 실행 기록 화면은 현재 상태·공백의 불확실성·적용 이후 한계를 보여준다', async () => {
  const server = await createServer({ server: { middlewareMode: true, hmr: false }, appType: 'custom', logLevel: 'error' })
  try {
    const { default: Component } = await server.ssrLoadModule('/src/components/RuntimeHistory.vue')
    const html = await renderToString(createSSRApp(Component, { initialState: { data: parseRuntimeHistory(fixture()), loading: false, error: null } }))
    for (const text of ['최근 24시간 서버 실행 기록', '현재 서버 실행 중', '원인 미확인 중단', '연속 확인이 끊긴 구간 · 2시간 0분', '이전 중단은 소급 생성하지 않아요', '1분 간격 생존 기록']) assert.ok(html.includes(text), text)
    assert.doesNotMatch(html, /가동률|100%|NaN|undefined/)
    const parent = await readFile(new URL('../src/components/CandleCollectionStatus.vue', import.meta.url), 'utf8')
    assert.match(parent, /서버 실행 기록 · 24시간\/7일/); assert.match(parent, /<RuntimeHistory v-if="runtimeHistoryOpen"/)
  } finally { await server.close() }
})
