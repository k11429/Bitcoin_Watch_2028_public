import test from 'node:test'
import assert from 'node:assert/strict'
import { regimeDirection, regimeRisk, regimeCycle, regimeMvrvMetric, regimeReasonText, regimeCoverageHelp, regimeAreaCoverageHelp, regimeRiskHelp } from '../src/regime.ts'
import { environmentMetricHelp } from '../src/environmentHelp.ts'
import { derivativesCoverageHelp } from '../src/derivatives.ts'

test('시장 구조의 관측 값만 소수 두 자리와 천 단위 쉼표로 표시한다', () => {
  for (const [id, label, raw, formatted, unit] of [
    ['BTC_DOMINANCE', 'BTC 도미넌스', '58.360538625400196', '58.36', '%'],
    ['ETH_DOMINANCE', 'ETH 도미넌스', '11.229052822498046', '11.23', '%'],
    ['MARKET_CAP', '전체 시가총액', '2693682488999.832', '2,693,682,488,999.83', 'USD'],
    ['VOLUME_24H', '전체 24시간 거래대금', '87495901038.42288', '87,495,901,038.42', 'USD'],
  ]) {
    const suffix = ` ${unit} · 시장 구조 관측 · 증감 방향은 별도 이력 필요`
    const reason = { id: `ENVIRONMENT:${id}`, text: `${label} ${raw}${suffix}` }
    assert.equal(regimeReasonText(reason), `${label} ${formatted}${suffix}`)
    assert.equal(reason.text, `${label} ${raw}${suffix}`)
  }
})

test('시장 구조 숫자는 정수·반올림·이미 포맷된 값도 일관되게 표시한다', () => {
  for (const [raw, expected] of [['0', '0.00'], ['1000', '1,000.00'], ['999.999', '1,000.00'], ['1,234.50', '1,234.50']]) {
    assert.equal(regimeReasonText({ id: 'ENVIRONMENT:MARKET_CAP', text: `전체 시가총액 ${raw} USD · 관측` }), `전체 시가총액 ${expected} USD · 관측`)
  }
})

test('다른 지표와 값이 없는 시장 구조 설명은 원문을 보존한다', () => {
  for (const reason of [
    { id: 'MACRO:VIX', text: 'VIX 18.1234 · 20/30 구간' },
    { id: 'DERIVATIVES:BINANCE', text: 'Funding 0.0001 % · OI 1.2345 %' },
    { id: 'ENVIRONMENT:VOLUME_24H', text: '전체 24시간 거래대금 미확인 · 2026-09-09' },
  ]) assert.equal(regimeReasonText(reason), reason.text)
})

test('종합 방향은 기존 추세 상태와 판단 보류를 구분한다', () => {
  assert.equal(regimeDirection('UPTREND'), '상승 조건 우세')
  assert.equal(regimeDirection('DOWNTREND'), '하락 조건 우세')
  assert.equal(regimeDirection('STRONG_UPTREND'), '상승 조건 우세(높음)')
  assert.equal(regimeDirection('STRONG_DOWNTREND'), '하락 조건 우세(높음)')
  assert.equal(regimeDirection('SIDEWAYS'), '중립·조건 혼재')
  assert.equal(regimeDirection('INSUFFICIENT_DATA'), '방향 판단 보류')
})
test('위험 미관측과 자료 부족은 안전이라는 표현을 쓰지 않는다', () => {
  assert.equal(regimeRisk('NO_ELEVATED_FLAG'), '추가 위험 경고 미관측')
  assert.equal(regimeRisk('UNKNOWN'), '위험 판단 자료 부족')
  assert.equal(regimeRisk('PARTIAL_UNKNOWN'), '일부 위험 자료 미확인')
  assert.match(regimeRiskHelp, /안전을 뜻하지 않으며/)
  assert.match(regimeRiskHelp, /보류돼도 확인된 위험 경고는 유지/)
  assert.equal(regimeRisk('HIGH'), '관측 위험 높음')
})
test('가치 구간은 시장 바닥·고점 확정이 아니다', () => {
  assert.equal(regimeCycle('BELOW_REALIZED_VALUE'), 'MVRV 1 미만 · 실현가치 아래')
  assert.equal(regimeCycle('VALUATION_GAP_HIGH'), 'MVRV 3 이상 · 가치 괴리 확대')
  assert.equal(regimeCycle('UNKNOWN'), '가치 구간 판단 보류')
})

test('가치 설명은 종합 판단 스냅샷의 MVRV 값과 관측일을 사용한다', () => {
  const metric = { id: 'MVRV', value: 2.1, status: 'READY', periodEnd: '2026-09-08T00:00:00Z' }
  const domains = [{ metrics: [{ id: 'VIX', value: 18, status: 'READY' }] }, { metrics: [metric] }]
  const selected = regimeMvrvMetric('MVRV_1_TO_3', domains)
  assert.equal(selected, metric)
  const guide = environmentMetricHelp('MVRV', selected)
  assert.match(guide.text, /MVRV 2.1배/)
  assert.match(guide.text, /2026-09-08 UTC/)
  assert.equal(guide.sections.length, 5)
})

test('판단 보류·누락·중복 MVRV는 정상 구간 설명으로 바꾸지 않는다', () => {
  const metric = { id: 'MVRV', value: 2.1, status: 'READY' }
  for (const [cycle, domains] of [
    ['UNKNOWN', [{ metrics: [metric] }]],
    ['UNRECOGNIZED', [{ metrics: [metric] }]],
    ['MVRV_1_TO_3', []],
    ['MVRV_1_TO_3', [{ metrics: [metric, metric] }]],
  ]) {
    const selected = regimeMvrvMetric(cycle, domains)
    assert.equal(selected, undefined)
    assert.match(environmentMetricHelp('MVRV', selected).text, /현재 구간 해석을 보류/)
  }
})
test('확보율의 5개 영역과 미연결 확장을 명확히 구분한다', () => {
  assert.match(regimeCoverageHelp, /5개 영역/)
  assert.match(regimeCoverageHelp, /같은 비중으로 평균/)
  assert.match(regimeCoverageHelp, /미연결 검색 관심도·ETF·청산은 포함하지/)
  assert.match(regimeCoverageHelp, /상승 확률이 아니/)
})

test('추세 영역의 확보율은 5개 영역 평균 대신 최대 배점과 주기 비중을 설명한다', () => {
  const help = regimeAreaCoverageHelp('TREND')
  assert.match(help, /최대 배점 합 ÷ 전체 최대 배점 50 × 100/)
  assert.match(help, /25%·45%·30%/)
  assert.doesNotMatch(help, /5개 영역/)
  assert.equal(regimeAreaCoverageHelp('MACRO'), regimeCoverageHelp)
})

test('파생 영역의 확보율은 종합 5개 영역 평균과 구분한다', () => {
  assert.equal(regimeAreaCoverageHelp('DERIVATIVES'), derivativesCoverageHelp)
  assert.doesNotMatch(regimeAreaCoverageHelp('DERIVATIVES'), /5개 영역/)
})
