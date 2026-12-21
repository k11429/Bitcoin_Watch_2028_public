import { trendStateLabel } from './trend.ts'
import { trendCoverageHelp } from './dataQuality.ts'
import { derivativesCoverageHelp } from './derivatives.ts'

export function regimeDirection(value: string) {
  return trendStateLabel(value)
}
export function regimeRisk(value: string) {
  return ({ HIGH: '관측 위험 높음', CAUTION: '관측 위험 주의', NO_ELEVATED_FLAG: '추가 위험 경고 미관측',
    PARTIAL_UNKNOWN: '일부 위험 자료 미확인', UNKNOWN: '위험 판단 자료 부족' } as Record<string, string>)[value] ?? '판단 대기'
}
export function regimeCycle(value: string) {
  return ({ BELOW_REALIZED_VALUE: 'MVRV 1 미만 · 실현가치 아래', VALUATION_GAP_HIGH: 'MVRV 3 이상 · 가치 괴리 확대', MVRV_1_TO_3: 'MVRV 1~3 구간', UNKNOWN: '가치 구간 판단 보류' } as Record<string, string>)[value] ?? '판단 대기'
}
export function regimeMvrvMetric<T extends { id: string }>(cycle: string, domains: { metrics: T[] }[]): T | undefined {
  if (!['BELOW_REALIZED_VALUE', 'VALUATION_GAP_HIGH', 'MVRV_1_TO_3'].includes(cycle)) return undefined
  const matches = domains.flatMap(domain => domain.metrics).filter(metric => metric.id === 'MVRV')
  return matches.length === 1 ? matches[0] : undefined
}
const marketStructureNumber = new Intl.NumberFormat('en-US', {
  useGrouping: true, minimumFractionDigits: 2, maximumFractionDigits: 2,
})
const marketStructureReasons = new Set([
  'ENVIRONMENT:BTC_DOMINANCE', 'ENVIRONMENT:ETH_DOMINANCE',
  'ENVIRONMENT:MARKET_CAP', 'ENVIRONMENT:VOLUME_24H',
])
export function regimeReasonText(reason: { id: string; text: string }): string {
  if (!marketStructureReasons.has(reason.id)) return reason.text
  // Format only the observed value before its unit; retain labels and interpretation verbatim.
  return reason.text.replace(/(?<![\d.,])([+-]?\d[\d,]*(?:\.\d+)?)(\s+(?:%|USD)(?=\s*·|$))/, (match, raw: string, unit: string) => {
    const value = Number(raw.replaceAll(',', ''))
    return Number.isFinite(value) ? marketStructureNumber.format(value) + unit : match
  })
}
export const regimeCoverageHelp = '5개 영역(가격 추세·파생·거시·시장 구조·온체인)의 데이터 확보율을 같은 비중으로 평균한 값이에요. 방향 점수나 정확도·상승 확률이 아니에요. 미연결 검색 관심도·ETF·청산은 포함하지 않아요.'
export function regimeAreaCoverageHelp(area: string) {
  return area === 'TREND' ? trendCoverageHelp : area === 'DERIVATIVES' ? derivativesCoverageHelp : regimeCoverageHelp
}
export const regimeRiskHelp = '각각 유효성이 확인된 가격·OI, Funding, 거시 경고 중 가장 높은 수준이에요. 가격·OI 패턴에 가려지지 않도록 Funding 편향 경고도 따로 확인해요. 높은 위험과 상승 조건 우세가 동시에 나올 수 있어요. 경고 미관측도 안전을 뜻하지 않으며, 유효한 경고가 없지만 미확인 자료가 남으면 일부 위험 자료 미확인으로 표시해요. 다른 항목이 보류돼도 확인된 위험 경고는 유지해요.'
