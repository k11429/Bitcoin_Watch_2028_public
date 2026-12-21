import test from 'node:test'
import assert from 'node:assert/strict'
import { environmentTerm, domainHelpMetric, environmentMetricHelp } from '../src/environmentHelp.ts'

const ready = value => ({ value, status: 'READY', periodEnd: '2026-09-08T00:00:00Z' })
test('지표 이름을 풀어 쓰고 거시·온체인에만 안내를 연결한다', () => {
  assert.match(environmentTerm('VIX'), /미국 증시 예상 변동성/)
  assert.match(environmentTerm('MVRV'), /시장가치\/실현가치 비율/)
  assert.equal(domainHelpMetric('MACRO'), 'VIX')
  assert.equal(domainHelpMetric('ONCHAIN'), 'MVRV')
  assert.equal(domainHelpMetric('CRYPTO'), null)
  assert.equal(environmentMetricHelp('YIELD_10Y'), null)
})
test('VIX의 대상·기간·연율과 BTC 하락 확률이 아니라는 점을 설명한다', () => {
  const guide = environmentMetricHelp('VIX', ready(18.5))
  assert.equal(guide.sections.length, 5)
  for (const expected of [/S&P 500/, /30일/, /연율/, /VIX 18.5/, /BTC 하락 확률/, /2026-09-08 UTC/, /Cboe/]) assert.match(guide.text, expected)
})
test('VIX 20과 30 경계가 앱 초기 기준임을 구분한다', () => {
  assert.match(environmentMetricHelp('VIX', ready(19.99)).sections[2].body, /20 미만/)
  assert.match(environmentMetricHelp('VIX', ready(20)).sections[2].body, /20 이상·30 미만/)
  assert.match(environmentMetricHelp('VIX', ready(30)).sections[2].body, /30 이상/)
  assert.match(environmentMetricHelp('VIX', ready(30)).text, /초기 구분 기준/)
})
test('MVRV 계산과 원가·수익률 오해를 설명하고 1·3 경계를 구분한다', () => {
  const guide = environmentMetricHelp('MVRV', ready(2))
  for (const expected of [/시장 시가총액 ÷ 실현 시가총액/, /마지막으로 이동/, /실제 매수 원가/, /수익률이 100%라는 뜻은 아니/, /CapMVRVCur/]) assert.match(guide.text, expected)
  assert.match(environmentMetricHelp('MVRV', ready(0.99)).sections[2].body, /1 미만/)
  assert.match(environmentMetricHelp('MVRV', ready(1)).sections[2].body, /1 이상·3 미만/)
  assert.match(environmentMetricHelp('MVRV', ready(3)).sections[2].body, /3 이상/)
})
test('대기·지연·오류·누락·비정상 값을 현재 정상 구간으로 해석하지 않는다', () => {
  for (const id of ['VIX', 'MVRV']) {
    for (const metric of [undefined, {value: null, status:'READY'}, {value:NaN,status:'READY'}, {value:-1,status:'READY'}, ...['WAITING','STALE','ERROR','DISABLED'].map(status=>({value:2,status}))]) {
      assert.match(environmentMetricHelp(id, metric).sections[2].body, /해석을 보류/)
    }
  }
  assert.match(environmentMetricHelp('MVRV', ready(0)).sections[2].body, /해석을 보류/)
  assert.doesNotMatch(environmentMetricHelp('VIX', {...ready(18),periodEnd:'bad-date'}).text, /Invalid Date/)
})
