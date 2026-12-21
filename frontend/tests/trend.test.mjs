import test from 'node:test'
import assert from 'node:assert/strict'
import { trendStateLabel, trendScore, trendScoreHelp, movementNumber, movementPeriod, movementRows, movementAtr, movementStatus, movementFormula, movementExplanation, trendContributionMeasurement } from '../src/trend.ts'

const movement = { status: 'READY', lookbackBars: 10, from: '2026-09-01T00:00:00Z', to: '2026-09-11T00:00:00Z', closeChangePercent: 0.00000123, ma120ChangePercent: -0.00000000012, ma120SlopeAtrPerBar: 0.0025, atr14: 100, explanation: '' }

test('기존 상태 코드는 변화폭이 아닌 방향 조건으로 동일하게 표시한다', () => {
  const cases = { STRONG_UPTREND: '상승 조건 우세(높음)', UPTREND: '상승 조건 우세', SIDEWAYS: '중립·조건 혼재', DOWNTREND: '하락 조건 우세', STRONG_DOWNTREND: '하락 조건 우세(높음)', INSUFFICIENT_DATA: '방향 판단 보류' }
  for (const [state, expected] of Object.entries(cases)) assert.equal(trendStateLabel(state), expected)
  assert.equal(trendStateLabel(), '판단 대기')
})

test('0점과 판단 보류를 구분하며 방향 점수를 확률이나 단순 개수 비율로 표현하지 않는다', () => {
  assert.equal(trendScore(0), '0 / 100')
  assert.equal(trendScore(100), '100 / 100')
  for (const value of [null, undefined, NaN, Infinity]) assert.equal(trendScore(value), '판단 보류')
  for (const expected of [/0이면 하락.*50이면 중립.*100이면 상승/, /거래량 보조와 ATR 급증 조정/, /단순히 찬성하는 지표 개수/, /실제 변화 크기·상승 확률이 아니/]) assert.match(trendScoreHelp, expected)
})

test('작은 실제 변화의 부호와 크기를 0.00으로 숨기지 않는다', () => {
  assert.equal(movementNumber(0.00000123), '+0.00000123')
  assert.equal(movementNumber(-0.00000000012), '−1.20e-10')
  assert.equal(movementNumber(0), '0.00')
  assert.equal(movementNumber(-0), '0.00')
  assert.equal(movementNumber(1234.567), '+1,234.57')
  for (const value of [undefined, null, NaN, Infinity]) assert.equal(movementNumber(value), '미제공')
})

test('10봉 전과 최근 마감된 캔들의 비교 기간은 40시간·10일·10주로 각각 표시한다', () => {
  for (const [timeframe, duration] of [['4h', '40시간'], ['1d', '10일'], ['1w', '10주']]) {
    assert.equal(movementPeriod(timeframe, 10), `10봉 전 → 최근 마감된 캔들 · ${duration}`)
  }
  assert.equal(movementPeriod('1d', 5), '5봉 전 → 최근 마감된 캔들 · 5일')
  for (const bars of [null, undefined, 0, -1, 1.5, NaN]) assert.equal(movementPeriod('1d', bars), '비교 기간 미제공')
})

test('ATR가 0이면 남은 변화율은 유지하고 정규화된 기울기만 보류한다', () => {
  const partial = { ...movement, status: 'PARTIAL', atr14: 0, ma120SlopeAtrPerBar: null }
  const rows = movementRows(partial)
  assert.equal(rows[0].text, '+0.00000123 %')
  assert.equal(rows[1].text, '−1.20e-10 %')
  assert.equal(rows[2].text, '계산 보류')
  assert.equal(movementNumber(partial.atr14, false), '0.00')
  assert.equal(movementAtr(partial, 'USDT'), '0.00 USDT')
  assert.equal(movementStatus(partial.status), '일부 계산 보류')
})

test('미제공·과거·지연·누락 응답은 0이나 정상 변화 측정으로 승격하지 않는다', () => {
  for (const input of [undefined, null, ...['LEGACY_UNVERIFIED', 'STALE', 'GAPPED', 'INSUFFICIENT_DATA', 'UNKNOWN'].map(status => ({ ...movement, status }))]) {
    assert.ok(movementRows(input).every(row => row.text === '계산 보류'))
    assert.notEqual(movementStatus(input?.status), '측정 가능')
    assert.equal(movementAtr(input, 'USDT'), '미제공')
  }
  assert.equal(movementStatus('LEGACY_UNVERIFIED'), '이전 응답 · 미제공')
})

test('실제 변화 단위와 공식은 방향 점수·동일 달력 기간 합산과 구분한다', () => {
  const rows = movementRows(movement)
  assert.equal(rows[2].unit, 'ATR/봉')
  assert.equal(rows[2].text, '+0.0025 ATR/봉')
  assert.match(movementFormula(movement), /\(최근 MA120 − 10봉 전 MA120\) ÷ \(10 × 최근 ATR14\)/)
  assert.match(movementFormula(movement), /같은 기간이 아니며 합산하지/)
  assert.match(movementFormula(movement), /새 등급을 만들거나 방향 점수를 바꾸지/)
  assert.match(movementFormula(), /자료가 없는 값은 0으로 표시하지/)
})

const slopePart = { id: 'ma120-slope', label: 'MA120 방향', points: 5, maximumPoints: 5, value: 0, unit: '%', explanation: '' }

test('MA120 점수 구성도 유효한 원정밀도 변화로 극소 상승·하락을 보여준다', () => {
  assert.equal(trendContributionMeasurement(slopePart, { ...movement, ma120ChangePercent: 0.00000000012 }), '+1.20e-10 %')
  assert.equal(trendContributionMeasurement({ ...slopePart, points: -5 }, { ...movement, status: 'PARTIAL', ma120ChangePercent: -0.00000000012 }), '−1.20e-10 %')
  assert.equal(slopePart.value, 0)
  assert.equal(slopePart.points, 5)
})

test('과거의 반올림된 MA120 0과 방향 점수는 원래 변화량을 추정하지 않는다', () => {
  for (const points of [5, -5]) {
    assert.equal(trendContributionMeasurement({ ...slopePart, points }), '표시 정밀도 미만 · 방향만 확인')
    assert.equal(trendContributionMeasurement({ ...slopePart, points }, { ...movement, status: 'LEGACY_UNVERIFIED' }), '표시 정밀도 미만 · 방향만 확인')
  }
  assert.equal(trendContributionMeasurement({ ...slopePart, points: 0 }), '0.00 %')
})

test('미확인 실제 변화는 점수 구성의 기존 유효값을 덮어쓰지 않는다', () => {
  const part = { ...slopePart, value: 0.01 }
  for (const status of ['STALE', 'GAPPED', 'INSUFFICIENT_DATA', 'UNKNOWN', 'LEGACY_UNVERIFIED']) {
    assert.equal(trendContributionMeasurement(part, { ...movement, status }), '0.01 %')
  }
  for (const value of [null, NaN, Infinity]) {
    assert.equal(trendContributionMeasurement(part, { ...movement, ma120ChangePercent: value }), '0.01 %')
  }
})

test('다른 점수 항목의 측정값과 누락은 기존 표시를 유지한다', () => {
  const part = { ...slopePart, id: 'ma20-price', value: 1234.567, unit: '가격' }
  assert.equal(trendContributionMeasurement(part, movement), '1,234.57 가격')
  assert.equal(trendContributionMeasurement({ ...part, value: 0 }, movement), '0.00 가격')
  assert.equal(trendContributionMeasurement({ ...part, value: null }, movement), null)
})

test('서버의 측정 설명은 한 번만 표시하고 ATR 단위만 필요한 경우 보완한다', () => {
  const explanation = '변동성 대비 기울기 = (현재 MA120 − 10봉 전 MA120) / (10 × 현재 Wilder ATR14)입니다. 점수·분류에 반영하지 않는 참고값이며 주기가 다르면 경과 시간도 다릅니다. ATR14가 0이어서 기울기만 계산할 수 없습니다.'
  const text = movementExplanation({ ...movement, status: 'PARTIAL', explanation })
  assert.equal(text, explanation + ' 기울기 단위는 ATR/봉이에요.')
  assert.equal((text.match(/변동성 대비 기울기 =/g) ?? []).length, 1)
  assert.doesNotMatch(text, /변화율 =/)
  assert.match(text, /점수·분류에 반영하지.*주기가 다르면.*ATR14가 0/)
  assert.equal(movementExplanation({ ...movement, explanation: '단위 ATR/봉인 참고값입니다.' }), '단위 ATR/봉인 참고값입니다.')
})

test('측정 설명이 없는 응답만 공통 공식을 사용하며 보류 사유는 원문을 유지한다', () => {
  for (const explanation of ['', '  ', undefined, null]) assert.equal(movementExplanation({ ...movement, explanation }), movementFormula(movement))
  const reason = '이전 결과에는 실제 변화 자료가 없습니다.'
  assert.equal(movementExplanation({ ...movement, status: 'LEGACY_UNVERIFIED', explanation: reason }), reason)
  assert.equal(movementExplanation(), movementFormula())
})
