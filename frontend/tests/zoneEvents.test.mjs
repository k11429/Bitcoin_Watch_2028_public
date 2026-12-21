import test from 'node:test'
import assert from 'node:assert/strict'
import { visibleZoneEvents, zoneEventLabel, zoneEventQualityLabel, zoneEventExplanation } from '../src/zoneEvents.ts'

const event = { id: 'support-crossing', type: 'SUPPORT', state: 'CONFIRMED', quality: 'READY', occurredAt: '2026-09-09T00:00:00Z' }
test('지지 이탈과 저항 돌파를 가까운 후보와 별개 기록으로 설명한다', () => {
  assert.equal(zoneEventLabel(event), '지지 이탈 · 2개 캔들 연속 확인')
  assert.equal(zoneEventLabel({ ...event, type: 'RESISTANCE', state: 'BREAK' }), '저항 돌파 · 첫 마감 확인')
  assert.equal(zoneEventLabel({ ...event, state: 'BREAK' }), '지지 이탈 · 첫 마감 확인')
  assert.equal(zoneEventLabel({ ...event, type: 'RESISTANCE' }), '저항 돌파 · 2개 캔들 연속 확인')
  assert.match(zoneEventLabel({ ...event, quality: 'MISSING_CANDLES' }), /봉 누락 확인 필요/)
  assert.match(zoneEventLabel({ ...event, quality: 'REVISED_CANDLE' }), /근거 정정 확인 필요/)
})
test('복귀와 추적 범위 종료는 새로운 매매 신호처럼 표시하지 않는다', () => {
  assert.match(zoneEventLabel({ ...event, state: 'INVALIDATED' }), /경계 안쪽 복귀/)
  assert.match(zoneEventLabel({ ...event, state: 'EXPIRED' }), /추적 범위 종료/)
  assert.match(zoneEventQualityLabel('ERROR'), /실패/)
  assert.match(zoneEventQualityLabel('INSUFFICIENT_DATA'), /자료 부족/)
})
test('과거 종료 사건이 진행 중인 경고를 화면에서 밀어내지 않는다', () => {
  const recentEnded = { ...event, id: 'ended', state: 'INVALIDATED', occurredAt: '2026-09-09T03:00:00Z' }
  const active = { ...event, id: 'active' }
  const original = [recentEnded, active]
  assert.equal(visibleZoneEvents(original, 1)[0].id, 'active')
  assert.equal(original[0].id, 'ended')
})

test('정상 제목은 최근 지지 이탈·저항 돌파로 표시한다', () => {
  assert.equal(zoneEventQualityLabel('READY'), '최근 지지 이탈·저항 돌파')
})

test('오류·자료 부족·미지원·부분·대기 제목은 기록 상태를 구분한다', () => {
  for (const [quality, title] of [
    ['ERROR', '지지·저항 기록 확인 실패'],
    ['INSUFFICIENT_DATA', '지지·저항 기록 · 분석 자료 부족'],
    ['UNSUPPORTED', '지지·저항 기록 · 미지원'],
    ['PARTIAL', '지지·저항 기록 · 일부 근거 확인 필요'],
    ['NOT_EVALUATED', '지지·저항 기록 · 분석 대기'],
  ]) {
    assert.equal(zoneEventQualityLabel(quality), title)
    assert.doesNotMatch(zoneEventQualityLabel(quality), /확정봉|사건/)
  }
})

test('미지 품질을 정상 제목으로 대체하지 않는다', () => {
  for (const quality of ['', 'FUTURE_QUALITY', 'toString', '__proto__']) {
    assert.equal(zoneEventQualityLabel(quality), '지지·저항 기록 · 상태 확인 필요')
    assert.notEqual(zoneEventQualityLabel(quality), zoneEventQualityLabel('READY'))
  }
})

test('화면 설명만 자연스럽게 바꾸고 저장 원문·숫자·줄바꿈은 보존한다', () => {
  const original = Object.freeze({ ...event, explanation:
    '2026-09-09 09:00 확정봉 종가 68,123.45가 경계를 이탈한 사건입니다.\n2개 확정봉을 확인했습니다.' })
  const before = JSON.stringify(original)
  assert.equal(zoneEventExplanation(original.explanation),
    '2026-09-09 09:00 마감된 캔들 종가 68,123.45가 경계를 이탈한 사건입니다.\n2개 마감된 캔들을 확인했습니다.')
  assert.equal(JSON.stringify(original), before)
  assert.match(original.explanation, /확정봉/)
})

test('이미 자연스러운 설명·빈 문자열·사건 표현은 그대로 유지한다', () => {
  for (const text of ['', '마감된 캔들을 확인했습니다.', '사건 기록은 당시 판단입니다.', '가격 68,123.45 · 2개 봉', 'Pivot 확정 · 이탈 확정 · CONFIRMED']) {
    assert.equal(zoneEventExplanation(text), text)
  }
  assert.equal(zoneEventExplanation('미확정봉 제외 · 미확정 봉 제외 · 확정 봉 2개 · 확정 캔들 2개 · 마감된 봉 2개'),
    '진행 중인 캔들 제외 · 진행 중인 캔들 제외 · 마감된 캔들 2개 · 마감된 캔들 2개 · 마감된 캔들 2개')
})

test('표시 용어 개선은 진행 상태·시각·동률 ID 정렬과 원본 배열을 바꾸지 않는다', () => {
  const original = Object.freeze([
    Object.freeze({ ...event, id: 'latest-ended', state: 'EXPIRED', occurredAt: '2026-09-09T03:00:00Z', crossingClose: 68123.45 }),
    Object.freeze({ ...event, id: 'b', occurredAt: '2026-09-09T01:00:00Z', crossingClose: 69123.45 }),
    Object.freeze({ ...event, id: 'older', state: 'BREAK', occurredAt: '2026-09-09T00:00:00Z', crossingClose: 67123.45 }),
    Object.freeze({ ...event, id: 'a', occurredAt: '2026-09-09T01:00:00Z', crossingClose: 70123.45 }),
  ])
  const before = JSON.stringify(original)
  const visible = visibleZoneEvents(original)
  assert.deepEqual(visible.map(item => item.id), ['a', 'b', 'older'])
  assert.equal(visible[0], original[3])
  assert.equal(visible[0].crossingClose, 70123.45)
  assert.equal(JSON.stringify(original), before)
})
