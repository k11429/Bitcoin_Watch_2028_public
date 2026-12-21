// Synthetic UI/test observations only; these are not current market values.
export const signalAt = '2026-09-18T04:40:00Z'
export const signalAltMarket = { provider: 'UPBIT', symbol: 'KRW-SOL', asset: 'SOL', quote: 'KRW', name: '솔라나' }
const labels = { TREND: '가격 추세', DERIVATIVES: 'Funding·미결제약정', MACRO: '거시경제', CRYPTO: '시장 구조', ONCHAIN: '온체인' }
export function signalFixture(scenario = 'risk95', at = signalAt, revision = 1) {
  const item = (id, label, status, observed, criterion, detail) => ({ id, label, status, observed, criterion, detail, observedAt: at, receivedAt: at })
  const areas = Object.entries(labels).map(([id, label]) => ({ id, label, quality: id === 'DERIVATIVES' ? 'PARTIAL' : 'READY', coveragePercent: id === 'DERIVATIVES' ? 75 : 100, weightPercent: 20,
    items: [item(id + '-fixture', label + ' 검수 자료', 'ELIGIBLE', '이 분석 시각에 유효', '원천·시각·품질 검사 통과', '검수용 가상 자료예요.')] }))
  areas[1].items = [
    item('binance-price-oi', 'Binance 가격·OI', 'ELIGIBLE', '1시간 가격 +0.3% · OI +0.4%', '유효한 1시간 비교 자료', '파생 영역 25% 반영'),
    item('binance-funding', 'Binance Funding', 'ELIGIBLE', '8시간 환산 +0.0100%', '유효 정산값·정산 주기·관측 시각 확인', '파생 영역 25% 반영'),
    item('bybit-price-oi', 'Bybit 가격·OI', 'EXCLUDED', '관측 후 16분 경과', '비교 종료 후 15분 이내 자료', '오래된 자료를 반영하지 않아 파생 영역 25%가 빠졌어요.'),
    item('bybit-funding', 'Bybit Funding', 'ELIGIBLE', '8시간 환산 +0.0100%', '유효 정산값·정산 주기·관측 시각 확인', '파생 영역 25% 반영'),
  ]
  const limits = [
    { id: 'coverage-partial', label: '종합 근거 일부 부족', ceiling: 59, binding: true, observed: '다섯 영역 평균 95% · 일부 자료 제외', criterion: '종합 품질 PARTIAL이면 최대 59점', detail: '관심 조건을 허용하지 않아요. 자료 확보율이 승률을 뜻하지 않아요.' },
    { id: 'risk-caution', label: '관측 위험 주의', ceiling: 59, binding: true, observed: '미국 10년물 금리 4.80%', criterion: '금리 4.5% 이상: CAUTION', detail: '유효한 위험 경고 중 가장 높은 수준을 적용해요.' },
    { id: 'resistance-near', label: '위쪽 저항이 가까움', ceiling: 69, binding: false, observed: '종가 100,000 USDT · 저항 하단 100,500 USDT · ATR 1,000 USDT · 거리 0.50 ATR', criterion: '저항 하단이 종가 이상이고 1 ATR 이내이면 최대 69점', detail: '더 낮은 59점 상한이 있어 이 조건 때문에 추가 차감하지 않아요.' },
  ]
  const value = { ruleVersion: 'btc-signal-preview-v0.1', mode: 'RESEARCH_PREVIEW', market: 'BINANCE_SPOT:BTCUSDT', timeframe: '4h', asOf: at,
    inputHash: 'ui-fixture-' + revision, regimeSnapshotId: 'ui-regime-' + revision, state: 'RISK', score: 59, technicalSubtotal: 90, quality: 'PARTIAL',
    regimeCoveragePercent: 95, regimeRisk: 'CAUTION', candleThrough: at, candleCount: 200,
    evidence: [{ id: 'MA', label: '이동평균 정렬', points: 30, maximum: 30, detail: '검수용 조건 충족' }, { id: 'MACD', label: 'MACD 모멘텀', points: 20, maximum: 20, detail: '검수용 양수' }, { id: 'RSI', label: 'RSI', points: 15, maximum: 15, detail: '검수용 RSI 55' }, { id: 'VOLUME', label: '가격·거래량', points: 15, maximum: 15, detail: '검수용 거래량 충족' }, { id: 'SUPPORT', label: '지지 거리', points: 10, maximum: 20, detail: '검수용 지지 2 ATR 이내' }],
    limitations: ['종합 근거 일부 부족: 관심 상태를 허용하지 않고 최대 59점으로 제한해요.', '관측 위험 주의: 최대 59점·위험 경고로 제한해요.', '위쪽 저항이 1 ATR 이내: 최대 69점으로 관심 상태를 제한해요.'], notes: ['격리 검수용 가상 분석 · 주문·실제 API 호출 없음'],
    explanation: { version: 'signal-explanation-v1', asOf: at, regimeSnapshotId: 'ui-regime-' + revision, coverageAreas: areas,
      riskItems: [item('macro-yield', '미국 10년물 국채 금리', 'CAUTION', '4.80%', '4.5% 이상이면 위험 주의', '유효 관측이 기준 이상이므로 CAUTION이에요.'), item('macro-vix', 'VIX 공포 지수', 'NO_ELEVATED_FLAG', '19.00', '20 이상 CAUTION · 30 이상 HIGH', '이번 관측은 위험 상향 기준 미만이에요.')],
      scoreLimits: limits, scoreCeiling: 59, scoreReduction: 31, notes: ['상한은 더하지 않고 최솟값을 적용해요. 이 자료는 UI 검수 예시예요.'] } }
  if (scenario === 'legacy') delete value.explanation
  if (scenario === 'zero') { value.technicalSubtotal = 40; value.score = 40; value.evidence = []; value.explanation.scoreReduction = 0; limits.forEach(limit => { limit.binding = false }) }
  if (scenario === 'normal') {
    value.state = 'INTEREST'; value.score = 90; value.quality = 'READY'; value.regimeCoveragePercent = 100; value.regimeRisk = 'NO_ELEVATED_FLAG'; value.limitations = []
    areas.forEach(area => { area.coveragePercent = 100; area.quality = 'READY'; area.items = [item(area.id + '-ready', area.label, 'ELIGIBLE', '이 분석 시각에 유효', '원천·품질·관측 시각 통과', '해당 영역 자료 모두 반영 가능')] })
    value.explanation.riskItems = [item('macro-vix', 'VIX 공포 지수', 'NO_ELEVATED_FLAG', '19.00', '20 이상 CAUTION · 30 이상 HIGH', '위험 상향 기준 미만')]
    value.explanation.scoreLimits = []; value.explanation.scoreCeiling = 100; value.explanation.scoreReduction = 0
  }
  if (scenario === 'held') {
    value.state = 'HELD'; value.score = null; value.quality = 'INSUFFICIENT_DATA'; value.regimeRisk = 'PARTIAL_UNKNOWN'
    value.explanation.scoreCeiling = value.explanation.scoreReduction = null; value.explanation.riskItems = []
    limits.forEach(limit => { limit.binding = false }); limits.push({ id: 'required-risk', label: '위험 판단 자료 부족', ceiling: null, binding: false, observed: '필수 위험 관측 일부 미확인', criterion: '유효한 위험 분류가 필요해요', detail: '자료 부족을 안전 또는 0점으로 해석하지 않아요.' })
    value.limitations.unshift('위험 판단 자료 부족으로 최종 Signal을 보류해요.')
  }
  if (scenario === 'alt') {
    value.ruleVersion = 'spot-signal-preview-v0.2'; value.market = 'UPBIT:KRW-SOL'
    limits.push({ id: 'alt-relative', label: 'BTC 대비 7일 상대 성과', ceiling: 69, binding: false, observed: 'SOL -2.0% · BTC +1.0% · 상대 성과 -2.97%', criterion: '같은 거래소·호가의 7일 상대 성과가 0 이하이면 최대 69점', detail: 'BTC 시장 위험과 별개인 SOL 자체 조건이에요.' })
  }
  return value
}

export function altSignalFixture(at = signalAt, revision = 1) {
  return { accountId: 12, analysis: { market: signalAltMarket, status: 'READY', refreshing: false, fetchedAt: at, retryAt: at, candleCount: 200, result: signalFixture('alt', at, revision) } }
}
