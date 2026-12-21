import test from 'node:test'
import assert from 'node:assert/strict'
import { pathLabel, pathSections } from '../src/indicatorPath.ts'
const path = { status: 'READY', policyVersion: 'indicator-path-v0.1-experimental', interval: '1시간', stepUnit: '%', latestStep: .2,
  typicalStep: .1, magnitudeRatio: 2, noiseBand: .025, direction: 'UP', consecutiveSteps: 3, transition: 'REVERSAL_RULE_MET', precedingSteps: 4,
  baselineSamples: 20, baselineFrom: '2026-09-01T00:00:00Z', baselineTo: '2026-09-01T20:00:00Z', from: '2026-09-01T20:00:00Z', to: '2026-09-01T21:00:00Z', evidenceIds: [], explanation: '시범' }
test('시범 전환을 추세 확정처럼 표시하지 않는다', () => {
  assert.match(pathLabel(path), /전환 조건 충족\(시범\)/)
  assert.match(pathLabel({ ...path, transition: 'REVERSAL_CANDIDATE' }), /전환 후보/)
  assert.match(pathSections(path)[3].body, /시장 추세 확정 조건이 아니에요/)
})
test('미세 변화와 자료 부족을 횡보·안전으로 바꾸지 않는다', () => {
  assert.match(pathLabel({ ...path, transition: 'NO_CLEAR_MOVE', direction: 'WITHIN_BAND' }), /기준 범위 이내/)
  assert.match(pathLabel({ ...path, status: 'FLAT_BASELINE' }), /기준 부족/)
  assert.match(pathSections({ ...path, status: 'IRREGULAR_HISTORY' })[1].body, /횡보나 안전을 뜻하지/)
})
test('변동폭 기준·최근 구간·단위·판단 미반영을 문단으로 설명한다', () => {
  const sections = pathSections(path)
  assert.equal(sections.length, 4)
  assert.match(sections[0].body, /직전 20회/)
  assert.match(sections[0].body, /2배/)
  assert.match(sections[1].body, /최근 10회/)
  assert.match(sections[3].body, /Regime 등급·점수에 반영하지/)
})

test('시장 흐름 분석은 시간별 관측 부족 사유와 독립적인 비교 가능 여부를 설명한다', () => {
  const missing = { ...path, status: 'HOURLY_HISTORY_INCOMPLETE', explanation: '22개 중 12개 관측을 확보했어요.' }
  assert.match(pathLabel(missing), /시간별 자료 축적·누락 확인/)
  assert.doesNotMatch(pathLabel(missing), /불규칙 이력/)
  assert.match(pathSections(missing)[0].body, /22개 중 12개/)
  assert.match(pathSections(missing)[1].body, /두 시점의 증감을 계산할 수 있어도/)
  const market = pathSections({ ...path, policyVersion: 'market-structure-path-v0.1-experimental' })[3].body
  for (const text of ['45분', '22개', '보간하지', '%p']) assert.ok(market.includes(text))
})
