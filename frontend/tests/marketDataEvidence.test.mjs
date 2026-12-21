import test from 'node:test'
import assert from 'node:assert/strict'
import { readFileSync } from 'node:fs'
import { marketDataEvidence, marketEvidenceNumber, marketEvidenceTime, marketEvidenceStatus, recordedMarketDomains } from '../src/marketDataEvidence.ts'

const metric = (id, value, status = 'STALE') => ({ id, label: `저장된 ${id} 이름`, provider: 'COINGECKO', status, value,
  unit: id.includes('DOMINANCE') ? '%' : 'USD', periodEnd: '2026-09-09T04:00:00Z', receivedAt: '2026-09-09T04:02:50Z',
  lastAttemptAt: '2026-09-09T04:02:40Z', warnings: ['저장된 경고 원문: 1시간이 지나 지연으로 표시합니다.', '원문 줄 1\n원문 줄 2'] })
const metrics = () => [metric('BTC_DOMINANCE', 58.360538625400196), metric('ETH_DOMINANCE', 11.229052822498046),
  metric('MARKET_CAP', 2693682488999.832), metric('VOLUME_24H', 87495901038.42288)]

test('정상 근거에서 제외된 시장 마지막 값은 두 자리·천 단위 쉼표로 보여준다', () => {
  const evidence = marketDataEvidence({ metrics: metrics() })
  assert.equal(evidence.inputProvided, true)
  assert.match(evidence.summary, /시장 자료 지연.*마지막 수집값 4개 보존됨/)
  assert.deepEqual(evidence.rows.map(row => row.valueText), ['58.36', '11.23', '2,693,682,488,999.83', '87,495,901,038.42'])
  assert.ok(evidence.rows.every(row => row.status === 'STALE' && /지연.*제외/.test(row.statusLabel)))
  assert.ok(evidence.rows.every(row => /마지막 관측 참고값/.test(row.valueNote)))
})

test('마지막 관측 0과 값 미제공을 구분하고 비정상 값을 0으로 바꾸지 않는다', () => {
  for (const value of [0, -0]) {
    const evidence = marketDataEvidence({ metrics: [metric('MARKET_CAP', value, 'ERROR')] })
    const row = evidence.rows.find(row => row.id === 'MARKET_CAP')
    assert.equal(row.valueText, '0.00')
    assert.equal(row.value, value)
    assert.match(row.valueNote, /마지막 관측 참고값/)
  }
  for (const value of [null, undefined, NaN, Infinity, '0', '', false]) {
    assert.equal(marketEvidenceNumber(value), '값 미제공')
    const row = marketDataEvidence({ metrics: [metric('MARKET_CAP', value)] }).rows.find(row => row.id === 'MARKET_CAP')
    assert.equal(row.value, null)
    assert.match(row.valueNote, /0을 뜻하지 않/)
  }
})

test('수집 대기·실패·지연·비활성·값 부족과 미지 상태를 각각 구분한다', () => {
  for (const [status, expected] of [['WAITING', /첫 관측 수집 대기/], ['ERROR', /수집 실패/], ['STALE', /관측 지연/],
    ['DISABLED', /수집 비활성/], ['INSUFFICIENT_DATA', /관측값 부족/], ['UNKNOWN', /상태 미확인/]]) {
    const input = metrics().map(value => ({ ...value, status }))
    const evidence = marketDataEvidence({ metrics: input })
    assert.match(evidence.rows[0].statusLabel, expected)
    assert.equal(evidence.rows[0].status, status)
    assert.match(marketEvidenceStatus(status, true), /^당시 /)
  }
})

test('접힌 요약만으로 지연·실패·대기·비활성·미제공 원인을 구분한다', () => {
  for (const [status, expected] of [['STALE', /시장 자료 지연/], ['ERROR', /시장 자료 수집 실패/], ['WAITING', /시장 자료 첫 수집 대기/],
    ['DISABLED', /시장 자료 수집 비활성/], ['INSUFFICIENT_DATA', /시장 관측값 부족/], ['UNKNOWN', /시장 자료 상태 미확인/]]) {
    const input = { metrics: metrics().map(value => ({ ...value, status })) }
    const live = marketDataEvidence(input)
    const past = marketDataEvidence(input, true)
    assert.match(live.summary, expected)
    assert.match(live.summary, /마지막 수집값 4개 보존됨/)
    assert.equal(past.summary, `당시 ${live.summary}`)
    assert.match(marketDataEvidence({ metrics: input.metrics.map(value => ({ ...value, value: null })) }).summary, /마지막 수집값 미제공/)
  }
  assert.match(marketDataEvidence({ metrics: [] }).summary, /시장 지표 입력 미제공.*상태 확인 불가/)
})

test('접힌 요약에서 혼합 상태나 READY 값을 정상 판단 근거로 승격하지 않는다', () => {
  const input = metrics()
  input[0].status = 'READY'
  assert.match(marketDataEvidence({ metrics: input }).summary, /상태 혼재.*상태별 확인 필요/)
  const ready = marketDataEvidence({ metrics: input.map(value => ({ ...value, status: 'READY' })) })
  assert.match(ready.summary, /판단 반영 여부는 상위 근거 확인/)
  assert.doesNotMatch(ready.summary, /정상 근거|근거 충족|100%/)
})

test('관측 시각은 저장된 시각만 표시하고 null·숫자·파손 값은 epoch로 만들지 않는다', () => {
  for (const value of [null, undefined, 0, NaN, '', '0', 'not-a-date', '2026-09-09T99:00:00Z', '2026-09-09', {}]) {
    assert.equal(marketEvidenceTime(value), '시각 미제공')
    assert.doesNotMatch(marketEvidenceTime(value), /1970|2000/)
  }
  assert.match(marketEvidenceTime('2026-09-09T04:02:50Z'), /2026.*09.*09.*13:02:50 KST/)
  assert.match(marketEvidenceTime('2026-09-09T13:02:50+09:00'), /13:02:50 KST/)
  assert.match(marketEvidenceTime('2026-09-09T04:02:50.123456Z'), /13:02:50 KST/)
})

test('구버전 환경 입력 누락은 실제 수집 대기나 사건 부재처럼 추측하지 않는다', () => {
  for (const input of [{}, { domains: null }, { domains: [] }, { domains: [{ id: 'MACRO', metrics: [] }] }, { metrics: 'bad-data' }]) {
    const evidence = marketDataEvidence(input, true)
    assert.equal(evidence.inputProvided, false)
    assert.deepEqual(evidence.rows, [])
    assert.match(evidence.summary, /당시 시장 입력 미제공/)
    assert.match(evidence.note, /이전 형식 또는 누락된 입력.*판단할 수 없/)
    assert.doesNotMatch(evidence.summary, /수집 대기|수집 실패|관측 지연/)
  }
  assert.equal(recordedMarketDomains({}), undefined)
  assert.equal(recordedMarketDomains({ environment: null }), undefined)
  assert.equal(recordedMarketDomains(null), undefined)
})

test('환경 입력은 있지만 일부 지표가 없으면 그 지표만 미제공으로 표시한다', () => {
  const evidence = marketDataEvidence({ domains: [{ id: 'CRYPTO', metrics: [metric('BTC_DOMINANCE', 58.36, 'READY')] }] })
  assert.equal(evidence.inputProvided, true)
  assert.equal(evidence.rows[0].status, 'READY')
  assert.equal(evidence.rows[0].valueText, '58.36')
  assert.ok(evidence.rows.slice(1).every(row => row.status === 'INPUT_NOT_PROVIDED' && row.value === null))
  const empty = marketDataEvidence({ metrics: [] })
  assert.equal(empty.inputProvided, true)
  assert.ok(empty.rows.every(row => row.status === 'INPUT_NOT_PROVIDED'))
})

test('당시 상태·경고·이름·입력은 원문 그대로 두며 오래된 READY도 현재 시각으로 바꾸지 않는다', () => {
  const inputs = { environment: { domains: [{ id: 'CRYPTO', metrics: metrics().map(value => ({ ...value, status: 'READY',
    periodEnd: '2020-01-01T00:00:00Z', receivedAt: '2020-01-01T00:00:01Z' })) }] } }
  const before = JSON.stringify(inputs)
  const evidence = marketDataEvidence({ domains: recordedMarketDomains(inputs) }, true)
  assert.equal(JSON.stringify(inputs), before)
  assert.ok(evidence.rows.every(row => row.status === 'READY' && row.statusLabel === '당시 정상 관측'))
  assert.equal(evidence.rows[0].label, '저장된 BTC_DOMINANCE 이름')
  assert.deepEqual(evidence.rows[0].warnings, inputs.environment.domains[0].metrics[0].warnings)
  assert.notEqual(evidence.rows[0].warnings, inputs.environment.domains[0].metrics[0].warnings)
  assert.match(evidence.note, /지금 시각으로 지연 여부를 다시 판단하지 않/)
})

test('시장 지표 외 입력은 제외하고 중복 식별자를 임의로 정상 값으로 선택하지 않는다', () => {
  const evidence = marketDataEvidence({ metrics: [...metrics(), metric('MARKET_CAP', 123), metric('VIX', 20)] })
  assert.equal(evidence.rows.length, 4)
  const cap = evidence.rows.find(row => row.id === 'MARKET_CAP')
  assert.equal(cap.status, 'AMBIGUOUS_INPUT')
  assert.equal(cap.value, null)
  assert.match(cap.statusLabel, /중복 입력/)
})

test('영역 id가 없던 입력은 지표 식별자를 확인해서 읽고 원천 목록을 변경하지 않는다', () => {
  const input = [{ metrics: [metric('VIX', 20)] }, { metrics: metrics() }]
  const before = JSON.stringify(input)
  const evidence = marketDataEvidence({ domains: input })
  assert.equal(evidence.inputProvided, true)
  assert.equal(evidence.rows.length, 4)
  assert.equal(JSON.stringify(input), before)
  assert.match(evidence.note, /현재 값 확보와 7일·30일 비교 이력 확보는 별개/)
})

test('과거 시장 보조 근거는 같은 저장 입력에만 연결하며 fetch·현재 시각·갱신 동작이 없다', () => {
  const component = readFileSync(new URL('../src/components/MarketDataEvidence.vue', import.meta.url), 'utf8')
  assert.doesNotMatch(component, /fetch\(|Date\.now|useIndicatorDynamics|refreshMarket|<dialog|<button/)
  const helpers = readFileSync(new URL('../src/marketDataEvidence.ts', import.meta.url), 'utf8')
  assert.doesNotMatch(helpers, /Date\.now|new Date\(\)|fetch\(/)
  const record = readFileSync(new URL('../src/components/PublicationRecordDetails.vue', import.meta.url), 'utf8')
  assert.match(record, /recordedMarketDomains\(record\.regime\.inputs\)/)
  assert.match(record, /<MarketDataEvidence[^>]+historical/)
  assert.match(record, /area\.id === 'CRYPTO'/)
})
