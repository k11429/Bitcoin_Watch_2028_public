import test from 'node:test'
import assert from 'node:assert/strict'
import { changeLabel, changeSections, historyAvailability } from '../src/indicatorDynamics.ts'
const base = { window: '7일 전 대비', status: 'READY', direction: 'UP', previous: 1.2, current: 2,
  difference: .8, differenceUnit: '배', changePercent: 66.67, from: '2026-09-01T00:00:00Z', to: '2026-09-08T00:00:00Z',
  samples: 8, consecutiveChanges: 7, interpretation: '비율 증가', evidenceIds: [] }
test('변화 단위와 방향을 함께 표시한다', () => {
  assert.match(changeLabel(base), /↑ \+0.8 배/)
  assert.match(changeLabel({ ...base, difference: 30, differenceUnit: 'bp' }), /\+30 bp/)
  assert.match(changeLabel({ ...base, difference: .00001, differenceUnit: '%p' }), /0.00001 %p/)
})
test('이력 부족을 변화 없음이나 정상으로 표시하지 않는다', () => {
  assert.match(changeLabel({ ...base, status: 'INSUFFICIENT_HISTORY' }), /비교 이력 부족/)
  assert.match(changeLabel({ ...base, status: 'STORAGE_ERROR' }), /이력 조회 오류/)
})
test('팝업은 기간·지속성·설명 전용을 문단별로 제공한다', () => {
  const sections = changeSections(base, '2026-09-09T00:00:00Z')
  assert.equal(sections.length, 4)
  assert.match(sections[1].body, /1.2 → 2/)
  assert.match(sections[2].body, /7회/)
  assert.match(sections[3].body, /아직 반영하지 않아요/)
})

test('기간 미확보·특정 시점 누락·중복·현재값 대조 실패를 구별한다', () => {
  for (const [status, label] of Object.entries({ WINDOW_NOT_COVERED: '필요 기간 미확보', BASELINE_NOT_OBSERVED: '해당 시점 관측 없음',
    DUPLICATE_HISTORY: '관측 중복 확인 필요', ANCHOR_UNAVAILABLE: '현재값·이력 대조 대기' })) {
    assert.equal(changeLabel({ ...base, status }), `7일 전 대비 · ${label}`)
    assert.doesNotMatch(changeLabel({ ...base, status }), /변화 없음|0 %p/)
  }
})

test('조회 범위와 실제 개수를 표시하되 연속 수집이나 전체 보유량으로 표현하지 않는다', () => {
  const metric = { history: { from: '2026-09-08T16:19:09Z', to: '2026-09-09T15:29:56Z', loadedObservations: 33, note: '사이에 누락이 있을 수 있어요.' } }
  const result = historyAvailability(metric)
  assert.equal(result.label, '조회 이력 23시간 범위 · 33개')
  assert.match(result.text, /KST/); assert.match(result.text, /누락/); assert.match(result.text, /7일·30일 전 기준값까지 있다는 뜻은 아니에요/)
  assert.equal(historyAvailability({}), null)
  for (const bad of [{ from: 'invalid' }, { to: '2020-01-01' }, { loadedObservations: 0 }, { loadedObservations: NaN }]) {
    assert.equal(historyAvailability({ history: { ...metric.history, ...bad } }), null)
  }
})
