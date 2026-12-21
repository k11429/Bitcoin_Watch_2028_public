import test from 'node:test'
import assert from 'node:assert/strict'
import { readFileSync } from 'node:fs'
import { requestMarketRefresh, marketRefreshMessage } from '../src/marketRefresh.ts'
const response = (status, body = {}) => ({ status, ok: status >= 200 && status < 300, json: async () => body })

test('시장 수동 갱신은 CSRF 확인 후 한 번 POST하고 접수를 수집 성공으로 표시하지 않는다', async () => {
  const calls = []
  const result = await requestMarketRefresh(async (url, init) => {
    calls.push({ url, init })
    return calls.length === 1 ? response(200, { headerName: 'X-CSRF-TOKEN', token: 'fixture-token' }) : response(202)
  })
  assert.equal(result, 'QUEUED'); assert.equal(calls.length, 2)
  assert.equal(calls[0].url, '/api/v1/auth/csrf')
  assert.equal(calls[1].url, '/api/v1/market/environment/refresh-market')
  assert.equal(calls[1].init.method, 'POST')
  assert.equal(calls[1].init.credentials, 'same-origin')
  assert.deepEqual(calls[1].init.headers, { 'X-CSRF-TOKEN': 'fixture-token' })
  assert.match(marketRefreshMessage(result), /수집 성공을 뜻하지는 않/)
})

test('CSRF 실패·로그인 만료·잘못된 응답에는 수집을 요청하지 않는다', async () => {
  for (const [status, body, expected] of [[401, {}, 'AUTH'], [403, {}, 'FORBIDDEN'], [500, {}, 'ERROR'],
    [200, {}, 'ERROR'], [200, { headerName: 'X Bad', token: 'a' }, 'ERROR'],
    [200, { headerName: 'X-CSRF-TOKEN', token: 'a\nb' }, 'ERROR']]) {
    let calls = 0
    assert.equal(await requestMarketRefresh(async () => { calls++; return response(status, body) }), expected)
    assert.equal(calls, 1)
  }
})

test('갱신 응답은 시간 제한·비활성·인증·권한·실패를 구분한다', async () => {
  for (const [status, expected] of [[429, 'LIMITED'], [401, 'AUTH'], [403, 'FORBIDDEN'], [500, 'ERROR'], [200, 'ERROR']]) {
    assert.equal(await requestMarketRefresh(async url => url.endsWith('/csrf')
      ? response(200, { headerName: 'X-CSRF-TOKEN', token: 'a' }) : response(status)), expected)
  }
  assert.match(marketRefreshMessage('LIMITED'), /15분.*수집이 꺼진/)
})

test('해제·네트워크 실패를 성공으로 처리하지 않는다', async () => {
  assert.equal(await requestMarketRefresh(async () => { throw Error('fixture') }), 'ERROR')
  const controller = new AbortController()
  let calls = 0
  assert.equal(await requestMarketRefresh(async () => {
    calls++; controller.abort(); return response(200, { headerName: 'X-CSRF-TOKEN', token: 'a' })
  }, controller.signal), 'ERROR')
  assert.equal(calls, 1)
})

test('수동 버튼은 자동 수집하지 않고 중복 클릭·컴포넌트 해제를 방어한다', () => {
  const component = readFileSync(new URL('../src/components/MarketRefreshControl.vue', import.meta.url), 'utf8')
  assert.doesNotMatch(component, /onMounted|setInterval|setTimeout/)
  assert.match(component, /if \(pending\.value\) return/)
  assert.match(component, /controller\?\.abort\(\)/)
  assert.match(component, /현재값을 새로 받아도 7일·30일 비교 이력이 바로 생기지는 않/)
})
