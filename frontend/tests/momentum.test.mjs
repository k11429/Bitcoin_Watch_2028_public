import test from 'node:test'
import assert from 'node:assert/strict'
import { describeMomentum, momentumPeriod } from '../src/momentum.ts'

test('월봉과 분봉의 대소문자 및 8개 주기를 구분한다', () => {
  assert.deepEqual(momentumPeriod('1M'), { label: '월봉', fast: '12개월', slow: '26개월', signal: '9개월', rsi: '14개월' })
  for (const [frame, fast] of Object.entries({ '1m': '12분', '5m': '60분', '15m': '180분', '1h': '12시간', '4h': '48시간', '1d': '12일', '1w': '12주' })) {
    assert.equal(momentumPeriod(frame).fast, fast)
  }
})
test('RSI 경계는 MACD보다 우선하며 반등이나 하락을 확정하지 않는다', () => {
  assert.equal(describeMomentum({ rsi14: 70, macdHistogram: -1 }).label, 'RSI 과열 구간')
  assert.equal(describeMomentum({ rsi14: 30, macdHistogram: 1 }).label, 'RSI 과매도 구간')
  assert.match(describeMomentum({ rsi14: 30, macdHistogram: null }).reason, /보장하지/)
})
test('히스토그램 부호와 설명을 동일한 규칙으로 만든다', () => {
  assert.equal(describeMomentum({ rsi14: 50, macdHistogram: -0.000000001 }).label, '하락 모멘텀')
  assert.match(describeMomentum({ rsi14: 50, macdHistogram: -1 }).reason, /신호선 아래/)
  assert.equal(describeMomentum({ rsi14: null, macdHistogram: 1 }).label, '상승 모멘텀')
  assert.equal(describeMomentum({ rsi14: 50, macdHistogram: 0 }).label, '중립 모멘텀')
})
test('누락된 지표는 중립으로 표시하지 않는다', () => {
  assert.equal(describeMomentum(null).label, '계산 대기')
  assert.equal(describeMomentum({ rsi14: 50, macdHistogram: null }).label, '데이터 부족')
  assert.equal(describeMomentum({ rsi14: null, macdHistogram: null }).label, '데이터 부족')
})
