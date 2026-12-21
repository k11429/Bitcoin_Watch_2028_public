import test from 'node:test'
import assert from 'node:assert/strict'
import { collectionView, collectionTime, readCollectionPayload, RECOVERY_STALE_MS } from '../src/candleCollection.ts'
import { fixture, loaded, NOW, iso } from './fixtures/candleCollection.mjs'
const view = (payload, now = NOW, browser = 'live') => collectionView(loaded(payload), 'BINANCE_SPOT', 'BTCUSDT', browser, now)

test('시세·브라우저·설정된 캔들 주기가 모두 유효할 때만 선택 시장 정상이다', () => {
  const result = view(fixture())
  assert.equal(result.summary.label, '시세·캔들 수집 정상')
  assert.equal(result.summary.tone, 'healthy'); assert.equal(result.rows.length, 2)
  assert.match(result.live.note, /Funding·환경/)
  assert.equal(result.rows[0].unresolved, 0)
})
test('한 주기라도 복구 중이면 연결 정상만으로 전체 정상을 표시하지 않는다', () => {
  const f = fixture(); f.recovery.states[0].status = 'RECOVERING'; f.recovery.states[0].cursor = '2026-09-04T00:00:00Z'
  const result = view(f)
  assert.equal(result.live.tone, 'healthy'); assert.equal(result.summary.label, '과거 데이터 복구 중')
})
test('다른 거래소의 복구 상태를 선택한 거래소로 섞지 않는다', () => {
  const f = fixture(); f.recovery.states[2].status = 'RETRY_WAIT'
  assert.equal(view(f).summary.tone, 'healthy')
  const upbit = collectionView(loaded(f), 'UPBIT', 'KRW-BTC', 'live', NOW)
  assert.equal(upbit.summary.label, '자동 재시도 대기'); assert.ok(upbit.rows.every(r => r.key.startsWith('UPBIT/')))
})
test('미확보 장부가 남으면 CAUGHT_UP 문자열만으로 완료라 하지 않는다', () => {
  const f = fixture(); f.recovery.states[0].unresolvedWindows = 2
  assert.equal(view(f).summary.label, '미확보 구간 있음')
  assert.equal(view(f).rows[0].unresolved, 2)
})
test('재시도·부분 확보·미지 상태를 정상과 구분한다', () => {
  for (const [status, expected] of [['RETRY_WAIT', '자동 재시도 대기'], ['PARTIAL', '미확보 구간 있음'], ['NEW_STATUS', '상태 미확인']]) {
    const f = fixture(); f.recovery.states[0].status = status
    assert.equal(view(f).summary.label, expected)
  }
})
test('상태 행 누락·빈 설정·중복 설정·중복 상태는 정상 근거가 아니다', () => {
  let f = fixture(); f.recovery.states.shift(); assert.equal(view(f).summary.label, '첫 점검 대기')
  f = fixture(); f.recovery.configuredSeries = []; assert.equal(view(f).summary.label, '상태 미확인')
  f = fixture(); f.recovery.configuredSeries.push(f.recovery.configuredSeries[0]); assert.equal(view(f).summary.label, '상태 미확인')
  f = fixture(); f.recovery.states.push(f.recovery.states[0]); assert.equal(view(f).summary.label, '상태 미확인')
})
test('꺼짐·작업 중지·저장소 오류는 이전 정상 행보다 우선한다', () => {
  let f = fixture(); f.recovery.enabled = false
  assert.equal(view(f).summary.label, '자동 복구 꺼짐'); assert.ok(view(f).rows.every(r => r.tone !== 'healthy'))
  f = fixture(); f.recovery.running = false; assert.equal(view(f).summary.label, '복구 작업 중지')
  f = fixture(); f.recovery.storageUnavailable = true
  assert.equal(view(f).summary.label, '저장소 연결 확인 필요'); assert.ok(view(f).rows.every(r => r.tone === 'error'))
})
test('오래된 점검을 새 HTTP 응답으로 감싸도 정상으로 되살리지 않는다', () => {
  const f = fixture(); f.recovery.states[0].updatedAt = iso(NOW - RECOVERY_STALE_MS - 1)
  assert.equal(view(f).summary.label, '복구 점검 지연')
})
test('긴 요청 제한 대기는 예정 시각 전까지 점검 지연과 구별한다', () => {
  const f = fixture(); const row = f.recovery.states[0]
  row.updatedAt = iso(NOW - 600000); row.nextAttempt = iso(NOW + 600000); row.status = 'RETRY_WAIT'
  assert.equal(view(f).rows[0].label, '자동 재시도 대기')
  row.nextAttempt = iso(NOW - 1000); assert.equal(view(f).rows[0].label, '복구 점검 지연')
})
test('새 점검 시각이어도 과거 목표에 묶여 있으면 최신 완료로 보지 않는다', () => {
  const f = fixture(); f.recovery.states[0].cursor = f.recovery.states[0].target = '2026-09-08T10:10:00Z'
  assert.equal(view(f).summary.label, '최근 마감 확인 대기')
})
test('시간 순서 오류·미래 점검·숫자 누락은 미확인으로 처리한다', () => {
  for (const change of [r => { r.cursor = '2026-09-10T00:00:00Z' }, r => { r.updatedAt = iso(NOW + 6000) },
    r => { r.unresolvedWindows = -1 }, r => { delete r.unresolvedWindows }, r => { r.from = null }]) {
    const f = fixture(); change(f.recovery.states[0]); assert.equal(view(f).rows[0].label, '상태 미확인')
  }
})
test('미해결 창 목록과 요약 개수가 다르면 완료를 숨긴다', () => {
  const f = fixture(); f.recovery.gaps.push({ key: f.recovery.states[0].key })
  assert.equal(view(f).summary.label, '미확보 기록 확인 필요'); assert.equal(view(f).rows[0].unresolved, null)
})
test('시세의 오래된 수신·상태와 비활성·연결중·중복을 분리한다', () => {
  let f = fixture(); f.overview.providers[0].lastReceivedAt = iso(NOW - 15001); assert.equal(view(f).summary.label, '시세 수신 지연')
  f = fixture(); f.overview.generatedAt = iso(NOW - 30001); assert.equal(view(f).summary.label, '시세 상태 갱신 지연')
  f = fixture(); f.overview.providers[0].enabled = false; assert.equal(view(f).summary.label, '시세 수집 꺼짐')
  f = fixture(); f.overview.providers[0].state = 'CONNECTING'; assert.equal(view(f).summary.label, '거래소 연결 중')
  f = fixture(); f.overview.providers.push(f.overview.providers[0]); assert.equal(view(f).summary.label, '상태 미확인')
})
test('기존 LIVE 입력도 시간이 흐르면 지연 상태로 바뀐다', () => {
  assert.equal(view(fixture(), NOW + 15000).summary.label, '시세 수신 지연')
  const stale = view(fixture(), NOW + 30001)
  assert.equal(stale.summary.label, '상태 갱신 지연'); assert.ok(stale.rows.every(r => r.tone !== 'healthy'))
})
test('조회 실패 시 이전 시각은 참고로 남기되 정상 배지는 남기지 않는다', () => {
  const state = { ...loaded(), error: 'HTTP' }
  const result = collectionView(state, 'BINANCE_SPOT', 'BTCUSDT', 'live', NOW)
  assert.equal(result.summary.label, '수집 상태 조회 실패'); assert.equal(result.previous, true)
  assert.equal(result.live.tone, 'warning'); assert.ok(result.rows.every(r => r.tone === 'warning'))
})
test('초기 조회·초기 실패·세션 만료를 데이터 없음의 0으로 바꾸지 않는다', () => {
  const state = { payload: null, receivedAt: null, loading: true, error: null }
  assert.equal(collectionView(state, 'UPBIT', 'KRW-BTC', 'connecting', NOW).summary.label, '수집 상태 확인 중')
  state.error = 'HTTP'; assert.equal(collectionView(state, 'UPBIT', 'KRW-BTC', 'connecting', NOW).summary.tone, 'error')
  state.error = 'AUTH'; assert.equal(collectionView(state, 'UPBIT', 'KRW-BTC', 'connecting', NOW).summary.label, '로그인 필요')
})
test('브라우저 재연결·예비 조회는 서버 복구와 별도로 표시한다', () => {
  assert.equal(view(fixture(), NOW, 'reconnecting').summary.label, '브라우저 재연결 중')
  assert.equal(view(fixture(), NOW, 'offline').summary.label, '브라우저 예비 연결')
})
test('구버전 응답·잘못된 JSON 구조는 정상으로 추측하지 않는다', () => {
  const f = fixture(); assert.ok(readCollectionPayload(f.recovery, f.overview))
  for (const value of [null, {}, { ...f.recovery, enabled: undefined }, { ...f.recovery, states: null },
    { ...f.recovery, tickerStaleAfterMillis: 0 }, { ...f.recovery, generatedAt: 'bad time' },
    { ...f.recovery, configuredSeries: [{ provider: 'UPBIT' }] }]) assert.equal(readCollectionPayload(value, f.overview), null)
})
test('시각은 KST이며 미제공 시각을 현재나 0시로 만들지 않는다', () => {
  assert.match(collectionTime('2026-09-09T10:10:00Z'), /19:10:00/)
  for (const value of [null, undefined, '', 'invalid']) assert.equal(collectionTime(value), '미확인')
})
test('월·주 주기의 이전 경계는 달력 기준으로 확인한다', () => {
  const f = fixture(); const now = Date.parse('2026-09-09T10:10:10Z')
  for (const [tf, boundary] of [['MONTH_1', '2026-09-01T00:00:00Z'], ['WEEK_1', '2026-09-07T00:00:00Z']]) {
    f.recovery.configuredSeries[0].timeframe = tf; f.recovery.states[0].key.timeframe = tf
    f.recovery.states[0].from = '2026-01-01T00:00:00Z'; f.recovery.states[0].cursor = boundary; f.recovery.states[0].target = boundary
    assert.equal(view(f, now).rows.find(r => r.key.endsWith(tf)).tone, 'healthy')
  }
})
test('상태 계산은 입력을 수정하지 않는다', () => {
  const f = fixture(); const before = JSON.stringify(f); view(f); assert.equal(JSON.stringify(f), before)
})
