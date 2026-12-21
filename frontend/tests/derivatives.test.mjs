import test from 'node:test'
import assert from 'node:assert/strict'
import { derivativesView, derivativesStatusLabel, derivativesNumber, derivativesPercent, derivativesFundingHelp,
  derivativesQualitySummary, derivativesCoverageHelp, createFundingHistoryLoader, fundingHistoryView, fundingHistoryHelp } from '../src/derivatives.ts'
import { changeLabel } from '../src/indicatorDynamics.ts'
import { pathLabel } from '../src/indicatorPath.ts'

const metrics = {
  windowStart: '2026-09-09T00:00:00Z', windowEnd: '2026-09-09T01:00:00Z', priceUsdt: 100800,
  openInterestBtc: 102, openInterestNotionalUsdt: 10281600, priceChangePercent: .8, openInterestChangePercent: 2,
  fundingAt: '2026-09-09T00:00:00Z', fundingRatePercent: -.05, fundingIntervalHours: 8, fundingRate8hPercent: -.05,
}
const risk = (code, severity = 'CAUTION') => ({ id: `BYBIT:${code}:2026-09-09`, code, severity,
  observedAt: '2026-09-09T00:00:00Z', evidenceIds: ['FUNDING:2026-09-09'] })
const provider = (overrides = {}) => ({ priceOiState: 'BUILDUP_UP', priceOiQuality: 'READY', fundingQuality: 'READY',
  metrics, riskSignals: [risk('NEGATIVE_FUNDING_EXTREME')], ...overrides })

test('상승·OI 증가 설명과 반대 방향 Funding 위험 경고를 동시에 표시한다', () => {
  const view = derivativesView(provider())
  assert.equal(view.priceOi, '가격 상승·OI 증가')
  assert.equal(view.risks[0].label, '위험 주의 · 음수 Funding 편향')
  assert.equal(view.rawFunding, '-0.0500%')
  assert.equal(view.normalizedFunding, '-0.0500%')
  assert.equal(view.interval, '8시간')
  assert.equal(view.fundingReady, true)
})

test('하락·OI 증가 설명도 양수 Funding 경고를 숨기지 않는다', () => {
  const view = derivativesView(provider({ priceOiState: 'BUILDUP_DOWN', riskSignals: [risk('POSITIVE_FUNDING_EXTREME')] }))
  assert.equal(view.priceOi, '가격 하락·OI 증가')
  assert.equal(view.risks[0].label, '위험 주의 · 양수 Funding 편향')
})

test('포지션 축소와 Funding 편향, 복합 쏠림 경고를 단일 상태로 덮어쓰지 않는다', () => {
  const view = derivativesView(provider({ priceOiState: 'DELEVERAGING', riskSignals: [
    risk('DELEVERAGING', 'HIGH'), risk('POSITIVE_FUNDING_EXTREME'), risk('LONG_CROWDING', 'HIGH'),
  ] }))
  assert.equal(view.priceOi, '포지션 축소')
  assert.deepEqual(view.risks.map(signal => signal.label), ['위험 높음 · 포지션 축소', '위험 주의 · 양수 Funding 편향', '위험 높음 · 롱 쏠림 가능성'])
  assert.deepEqual(view.risks[0].evidenceIds, ['FUNDING:2026-09-09'])
})

test('정산 누락으로 환산을 보류해도 원값과 유효 가격·OI는 유지한다', () => {
  // An inconsistent old normalized value must not leak through when its quality is held.
  const input = provider({ fundingQuality: 'GAPPED_SETTLEMENTS', riskSignals: [],
    metrics: { ...metrics, fundingRatePercent: .04, fundingIntervalHours: null, fundingRate8hPercent: .02 } })
  const view = derivativesView(input)
  assert.equal(view.priceOi, '가격 상승·OI 증가')
  assert.equal(input.metrics.openInterestBtc, 102)
  assert.equal(view.rawFunding, '+0.0400%')
  assert.equal(view.interval, '정산 주기 미확인')
  assert.equal(view.normalizedFunding, '판단 보류')
  assert.match(view.fundingQuality, /정산 관측 누락.*환산·경고 판단 보류/)
  assert.match(view.noRisk, /경고가 없다고 판단하지/)
  assert.doesNotMatch(view.noRisk, /추가 위험 경고 미관측/)
})

test('Funding 보류와 별도로 확인된 포지션 축소 경고를 유지한다', () => {
  const view = derivativesView(provider({ fundingQuality: 'UNVERIFIED_INTERVAL', priceOiState: 'DELEVERAGING',
    riskSignals: [risk('DELEVERAGING', 'HIGH')] }))
  assert.equal(view.risks[0].label, '위험 높음 · 포지션 축소')
  assert.equal(view.normalizedFunding, '판단 보류')
  assert.match(view.fundingQuality, /정산 주기 검증 대기/)
})

test('OI 보류 중에도 정상 Funding 원값·환산 값과 독립 경고는 유지한다', () => {
  const view = derivativesView(provider({ priceOiState: 'INSUFFICIENT_DATA', priceOiQuality: 'INSUFFICIENT_DATA' }))
  assert.equal(view.priceOi, '가격·OI 판단 보류')
  assert.equal(view.normalizedFunding, '-0.0500%')
  assert.equal(view.risks[0].label, '위험 주의 · 음수 Funding 편향')
})

test('새 품질 필드가 없는 이전 응답과 미지 상태는 정상으로 추측하지 않는다', () => {
  for (const quality of [undefined, 'UNRECOGNIZED', 'ERROR', 'STALE', 'INSUFFICIENT_HISTORY', 'METADATA_UNAVAILABLE',
    'METADATA_STALE', 'FUTURE_METADATA', 'UNVERIFIED_INTERVAL', 'GAPPED_SETTLEMENTS', 'INVALID_HISTORY', 'STALE_SETTLEMENT']) {
    const view = derivativesView(provider({ fundingQuality: quality, riskSignals: [] }))
    assert.equal(view.fundingReady, false)
    assert.equal(view.normalizedFunding, '판단 보류')
    assert.match(view.fundingQuality, /보류/)
    assert.doesNotMatch(view.fundingQuality, /데이터 정상/)
    assert.notEqual(derivativesStatusLabel(quality), quality)
  }
})

test('READY 표기만 있고 환산 값이 없거나 유효하지 않으면 판단을 보류한다', () => {
  for (const fundingRate8hPercent of [null, NaN, Infinity]) {
    const view = derivativesView(provider({ metrics: { ...metrics, fundingRate8hPercent } }))
    assert.equal(view.normalizedFunding, '판단 보류')
    assert.match(view.fundingQuality, /환산 값 미확인/)
    assert.doesNotMatch(view.fundingQuality, /데이터 정상/)
  }
})

test('경고 미관측은 두 분석이 유효하고 경고 목록을 받은 경우에만 표시한다', () => {
  assert.match(derivativesView(provider({ riskSignals: [] })).noRisk, /추가 위험 경고 미관측.*안전을 뜻하지/)
  assert.match(derivativesView(provider({ riskSignals: undefined })).noRisk, /일부 위험 근거 미확인/)
  assert.equal(derivativesNumber(NaN), '—')
  assert.equal(derivativesPercent(Infinity), '—')
  assert.equal(derivativesPercent(0, 4), '0.0000%')
})

test('Funding 설명은 누락 보류와 유효 가격·OI 보존을 명시한다', () => {
  assert.match(derivativesFundingHelp, /주기 근거와 정산 관측의 연속성/)
  assert.match(derivativesFundingHelp, /원값은 참고로 남기고/)
  assert.match(derivativesFundingHelp, /유효한 가격·OI 분석은 유지/)
})

test('현재 Funding과 변화·흐름에 같은 주기 미확인·누락 설명을 표시한다', () => {
  for (const [status, label] of [ ['METADATA_UNAVAILABLE', '정산 주기 미확인'], ['UNVERIFIED_INTERVAL', '정산 주기 검증 대기'],
    ['GAPPED_SETTLEMENTS', '정산 관측 누락'], ['INVALID_HISTORY', '정산 이력 확인 필요'] ]) {
    assert.equal(changeLabel({ status, window: '직전 확정 정산 대비' }), `직전 확정 정산 대비 · ${label}`)
    assert.equal(pathLabel({ status }), `흐름 분석 · ${label}`)
    assert.equal(derivativesStatusLabel(status), label)
  }
})

const qualityProviders = (binance = {}, bybit = {}) => [
  { provider: 'BINANCE_FUTURES', status: 'READY', priceOiQuality: 'READY', fundingQuality: 'READY', ...binance },
  { provider: 'BYBIT', status: 'READY', priceOiQuality: 'READY', fundingQuality: 'READY', ...bybit },
]

test('두 거래소 가격·OI 정상과 Funding 주기 검증 대기를 분리해서 요약한다', () => {
  const held = { status: 'PARTIAL', fundingQuality: 'UNVERIFIED_INTERVAL' }
  assert.equal(derivativesQualitySummary(qualityProviders(held, held)),
    '가격·OI 정상 · Funding 정산 주기 검증 대기')
})

test('네 근거가 모두 정상이면 두 분석을 각각 정상으로 표시한다', () => {
  assert.equal(derivativesQualitySummary(qualityProviders()), '가격·OI 정상 · Funding 정상')
})

test('한 거래소가 오류이면 남은 정상 근거를 일부 정상으로 한정한다', () => {
  assert.equal(derivativesQualitySummary(qualityProviders({}, { status: 'ERROR' })),
    '가격·OI 일부 정상·수집 오류 · Funding 일부 정상·수집 오류')
})

test('전체 오류·지연·비활성·대기는 내부 READY보다 우선한다', () => {
  for (const [status, label] of [ ['ERROR', '수집 오류'], ['STALE', '데이터 지연'],
    ['DISABLED', '비활성화'], ['WAITING', '수집 대기'] ]) {
    assert.equal(derivativesQualitySummary(qualityProviders({ status }, { status })),
      `가격·OI ${label} · Funding ${label}`)
  }
})

test('한 거래소의 오래된 READY는 전체 정상으로 요약하지 않는다', () => {
  assert.equal(derivativesQualitySummary(qualityProviders({ status: 'STALE' })),
    '가격·OI 일부 정상·데이터 지연 · Funding 일부 정상·데이터 지연')
})

test('서로 다른 보류 사유는 정상으로 뭉개지 않고 거래소별 혼재로 표시한다', () => {
  assert.equal(derivativesQualitySummary(qualityProviders({ status: 'ERROR' }, { status: 'STALE' })),
    '가격·OI 거래소별 상태 혼재 · Funding 거래소별 상태 혼재')
  assert.equal(derivativesQualitySummary(qualityProviders(
    { status: 'PARTIAL', fundingQuality: 'UNVERIFIED_INTERVAL' },
    { status: 'PARTIAL', fundingQuality: 'GAPPED_SETTLEMENTS' })),
    '가격·OI 정상 · Funding 거래소별 상태 혼재')
})

test('Funding 정상 여부는 가격·OI 근거 부족과 별도로 요약한다', () => {
  const held = { status: 'PARTIAL', priceOiQuality: 'INSUFFICIENT_DATA' }
  assert.equal(derivativesQualitySummary(qualityProviders(held, held)), '가격·OI 근거 부족 · Funding 정상')
})

test('빈 응답이나 구형 응답의 누락 품질을 정상으로 추측하지 않는다', () => {
  for (const rows of [null, undefined, [], qualityProviders(
    { priceOiQuality: undefined, fundingQuality: undefined },
    { priceOiQuality: undefined, fundingQuality: undefined })]) {
    assert.equal(derivativesQualitySummary(rows), '가격·OI 미확인 · Funding 미확인')
  }
  for (const quality of ['', 'UNKNOWN', 'LEGACY_UNVERIFIED', 'UNVERIFIED', 'toString', '__proto__']) {
    const unknown = { priceOiQuality: quality, fundingQuality: quality }
    assert.equal(derivativesQualitySummary(qualityProviders(unknown, unknown)), '가격·OI 미확인 · Funding 미확인')
  }
})

test('미지 거래소 상태나 전체 근거 부족은 내부 READY를 정상으로 인정하지 않는다', () => {
  for (const status of [undefined, '', 'UNRECOGNIZED']) {
    assert.equal(derivativesQualitySummary(qualityProviders({ status }, { status })), '가격·OI 미확인 · Funding 미확인')
  }
  assert.equal(derivativesQualitySummary(qualityProviders({ status: 'INSUFFICIENT_DATA' }, { status: 'INSUFFICIENT_DATA' })),
    '가격·OI 근거 부족 · Funding 근거 부족')
})

test('일부 거래소 품질 누락은 확인된 거래소만 일부 정상으로 표시한다', () => {
  assert.equal(derivativesQualitySummary(qualityProviders({}, { priceOiQuality: undefined, fundingQuality: undefined })),
    '가격·OI 일부 정상·미확인 · Funding 일부 정상·미확인')
})

test('두 거래소 고정 범위에서 누락·중복·알 수 없는 공급자를 정상 근거로 세지 않는다', () => {
  const rows = qualityProviders()
  assert.equal(derivativesQualitySummary([rows[0]]), '가격·OI 일부 정상·미확인 · Funding 일부 정상·미확인')
  assert.equal(derivativesQualitySummary([rows[0], rows[0], rows[1]]),
    '가격·OI 일부 정상·미확인 · Funding 일부 정상·미확인')
  assert.equal(derivativesQualitySummary([rows[0], rows[0]]), '가격·OI 미확인 · Funding 미확인')
  assert.equal(derivativesQualitySummary([...rows, { ...rows[0], provider: 'UNKNOWN_EXCHANGE' }]),
    '가격·OI 미확인 · Funding 미확인')
})

test('공급자 순서와 무관하게 같은 요약을 반환하고 입력 사본을 바꾸지 않는다', () => {
  const rows = Object.freeze(qualityProviders({ status: 'STALE' }).map(row => Object.freeze(row)))
  const before = JSON.stringify(rows)
  assert.equal(derivativesQualitySummary(rows), derivativesQualitySummary([...rows].reverse()))
  assert.equal(JSON.stringify(rows), before)
})

test('근거 확보율 도움말은 네 묶음의 분모와 비확률적 의미를 명확히 한다', () => {
  assert.match(derivativesCoverageHelp, /2개 거래소의 가격·OI와 Funding, 총 4개 근거 묶음/)
  assert.match(derivativesCoverageHelp, /묶음별 25%/)
  assert.match(derivativesCoverageHelp, /가격·OI만 정상이면 50%/)
  assert.match(derivativesCoverageHelp, /정상 거래소 비율이나 상승 확률·예측 정확도가 아니/)
  assert.match(derivativesCoverageHelp, /현재 근거 확보와 변화·흐름 분석.*별개/)
})

test('Funding 도움말은 세 짧은 문단으로 비소급과 정상화 조건을 설명한다', () => {
  assert.equal(derivativesFundingHelp.split('\n\n').length, 3)
  assert.ok(derivativesFundingHelp.length <= 300)
  assert.match(derivativesFundingHelp, /값 수집 실패와 달라/)
  assert.match(derivativesFundingHelp, /해당 정산 구간 전체의 주기 적용 근거/)
  assert.match(derivativesFundingHelp, /현재 주기를 과거에 소급하지/)
  assert.match(derivativesFundingHelp, /다음 정산 1회만으로 해결을 보장하지/)
  assert.match(derivativesFundingHelp, /연속 관측이 필요/)
  assert.match(derivativesFundingHelp, /현재 검증 정상화와 변화·흐름 분석의 이력 충분성은 별개/)
})

const fundingHistory = (overrides = {}) => ({
  provider: 'BINANCE_FUTURES', state: 'FETCHED', message: '과거 정산값을 조회했어요.',
  lastAttemptAt: '2026-09-09T01:01:00Z', lastSuccessAt: '2026-09-09T01:01:02Z', nextRetryAt: '2026-09-09T01:16:02Z',
  from: '2026-09-01T01:01:00Z', to: '2026-09-09T01:01:00Z', fetchedCount: 24, availableSettlements: 26,
  previousSettlementAt: '2026-09-08T16:00:00Z', latestSettlementAt: '2026-09-09T00:00:00Z',
  observedFrom: '2026-09-09T00:30:00Z', observedThrough: '2026-09-09T01:01:00Z', intervalMinutes: 480,
  fundingQuality: 'UNVERIFIED_INTERVAL', fundingReason: '해당 정산 구간 전체의 주기 적용 근거를 확인하지 못했어요.',
  ...overrides,
})
const historyResponse = (status = 200, rows = [fundingHistory()]) => ({ status, ok: status >= 200 && status < 300, json: async () => rows })

test('Funding 이력 조회 완료를 주기 검증 정상화와 구분하고 시각은 KST로 표시한다', () => {
  const row = Object.freeze(fundingHistory())
  const view = fundingHistoryView([row], 'BINANCE_FUTURES', 'READY')
  assert.equal(view.state, '자동 보충 조회 완료')
  assert.equal(view.available, '26개'); assert.equal(view.fetched, '24개')
  assert.equal(view.interval, '8시간')
  assert.match(view.latestSettlementAt, /2026.*09.*09.*09:00:00/)
  assert.match(view.previousSettlementAt, /2026.*09.*09.*01:00:00/)
  assert.match(view.observedFrom, /09:30:00/)
  assert.match(view.observedThrough, /10:01:00/)
  assert.match(view.nextRetryAt, /10:16:02/)
  assert.match(view.quality, /정산 주기 검증 대기.*환산·경고 판단 보류/)
  assert.match(fundingHistoryHelp, /최근 8일/)
  assert.match(fundingHistoryHelp, /조회 완료와 환산 근거 확인은 별개/)
  assert.equal(fundingHistoryView([fundingHistory({ fundingQuality: 'READY' })], 'BINANCE_FUTURES', 'READY').quality, '환산 근거 확인')
  assert.equal(row.availableSettlements, 26)
})

test('Funding 이력 상태 조회 실패와 누락·중복 거래소는 0개나 정상으로 표시하지 않는다', () => {
  const row = fundingHistory({ fundingQuality: 'READY' })
  for (const [rows, status] of [[[row], 'ERROR'], [[row], 'AUTH'], [[row], 'LOADING'], [[], 'READY'], [[row, row], 'READY']]) {
    const view = fundingHistoryView(rows, 'BINANCE_FUTURES', status)
    assert.equal(view.available, '미확인'); assert.equal(view.fetched, '미확인')
    assert.equal(view.latestSettlementAt, '미확인'); assert.equal(view.interval, '미확인')
    assert.match(view.state, /미확인/); assert.match(view.quality, /판단 보류/)
  }
  assert.match(fundingHistoryView([row], 'BINANCE_FUTURES', 'ERROR').message, /0개라는 뜻은 아니/)
  assert.equal(fundingHistoryView([row], 'BYBIT', 'READY').available, '미확인')
})

test('이력 0개는 유효한 0을 받은 경우에만 표시하고 손상된 수치·시각·미지 상태는 추정하지 않는다', () => {
  assert.equal(fundingHistoryView([fundingHistory({ availableSettlements: 0 })], 'BINANCE_FUTURES', 'READY').available, '0개')
  for (const count of [null, undefined, NaN, Infinity, -1, 2.5, '3']) {
    const view = fundingHistoryView([fundingHistory({ availableSettlements: count, fetchedCount: count,
      state: '__proto__', fundingQuality: 'toString', intervalMinutes: null, latestSettlementAt: 'invalid' })], 'BINANCE_FUTURES', 'READY')
    assert.equal(view.available, '미확인'); assert.equal(view.fetched, '미확인')
    assert.equal(view.latestSettlementAt, '미확인'); assert.equal(view.interval, '미확인')
    assert.match(view.state, /미확인/); assert.match(view.quality, /미확인.*판단 보류/)
  }
})

test('자동 보충 진행·재시도·비활성은 원값 조회 상태로 표시한다', () => {
  for (const [state, label] of [['PENDING', '자동 보충 대기'], ['FETCHING', '과거 정산값 조회 중'],
    ['RETRY_WAIT', '자동 보충 재시도 대기'], ['DISABLED', '자동 보충 비활성화']]) {
    const view = fundingHistoryView([fundingHistory({ state })], 'BINANCE_FUTURES', 'READY')
    assert.equal(view.state, label); assert.match(view.quality, /판단 보류/)
  }
  assert.equal(fundingHistoryView([fundingHistory({ nextRetryAt: null })], 'BINANCE_FUTURES', 'READY').nextRetryAt, '예정 없음')
})

test('Funding 이력은 인증된 GET만 보내고 수집 명령 없이 응답을 표시한다', async () => {
  const calls = [], received = []
  const loader = createFundingHistoryLoader(async (url, init) => { calls.push({ url, init }); return historyResponse() }, result => received.push(result))
  await loader.load()
  assert.equal(calls.length, 1)
  assert.equal(calls[0].url, '/api/v1/market/derivatives/funding-history')
  assert.equal(calls[0].init.method, 'GET'); assert.equal(calls[0].init.credentials, 'same-origin')
  assert.equal(received[0].status, 'READY'); assert.equal(received[0].rows[0].availableSettlements, 26)
})

test('Funding 상태 오류·잘못된 응답은 미확인으로 반환하고 로그인 만료를 구분한다', async () => {
  for (const [response, expected] of [[historyResponse(401), 'AUTH'], [historyResponse(403), 'ERROR'],
    [historyResponse(500), 'ERROR'], [historyResponse(200, {}), 'ERROR'],
    [historyResponse(200, [null]), 'ERROR'], [historyResponse(200, [{ provider: 'UNKNOWN' }]), 'ERROR']]) {
    const received = []
    await createFundingHistoryLoader(async () => response, result => received.push(result)).load()
    assert.deepEqual(received, [{ status: expected, rows: null }])
  }
  const received = []
  await createFundingHistoryLoader(async () => { throw Error('offline') }, result => received.push(result)).load()
  assert.deepEqual(received, [{ status: 'ERROR', rows: null }])
})

test('로그아웃 후 돌아오는 Funding 성공·401은 폐기하고 재로그인 요청은 정상 처리한다', async () => {
  for (const status of [200, 401]) {
    let resolveFirst
    const received = []
    let count = 0
    const loader = createFundingHistoryLoader(async () => ++count === 1
      ? new Promise(resolve => { resolveFirst = resolve }) : historyResponse(), result => received.push(result))
    const first = loader.load()
    loader.invalidate()
    await loader.load()
    resolveFirst(historyResponse(status))
    await first
    assert.equal(received.length, 1); assert.equal(received[0].status, 'READY')
  }
})

test('이전 Funding JSON 처리가 늦어져도 최신 응답을 덮어쓰지 않는다', async () => {
  let resolveBody
  const received = []
  let count = 0
  const loader = createFundingHistoryLoader(async () => ++count === 1
    ? { status: 200, ok: true, json: () => new Promise(resolve => { resolveBody = resolve }) }
    : historyResponse(200, [fundingHistory({ availableSettlements: 27 })]), result => received.push(result))
  const first = loader.load()
  await Promise.resolve()
  await loader.load()
  resolveBody([fundingHistory({ availableSettlements: 1 })])
  await first
  assert.equal(received.length, 1); assert.equal(received[0].rows[0].availableSettlements, 27)
})
