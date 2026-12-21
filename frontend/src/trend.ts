export type TrendState = 'STRONG_UPTREND' | 'UPTREND' | 'SIDEWAYS' | 'DOWNTREND' | 'STRONG_DOWNTREND' | 'INSUFFICIENT_DATA'
export interface TrendContribution {
  id: string; label: string; points: number | null; maximumPoints: number
  value: number | null; unit: string; explanation: string
}
export interface TrendMovement {
  status: string; lookbackBars: number | null; from: string | null; to: string | null
  closeChangePercent: number | null; ma120ChangePercent: number | null
  ma120SlopeAtrPerBar: number | null; atr14: number | null; explanation: string
}
export interface TrendEvidence {
  timeframe: string; weight: number; asOf: string | null; receivedAt: string | null
  candleCount: number; excludedOpenCandles: number; status: string
  state: TrendState; score: number | null; coveragePercent: number
  contributions: TrendContribution[]; warnings: string[]; movement?: TrendMovement | null
}
export interface TrendResult {
  asOf: string; ruleVersion: string; candlePolicy: string; state: TrendState
  score: number | null; quality: string; coveragePercent: number; summary: string; timeframes: TrendEvidence[]
}

export function trendStateLabel(state?: string): string {
  return ({ STRONG_UPTREND: '상승 조건 우세(높음)', UPTREND: '상승 조건 우세', SIDEWAYS: '중립·조건 혼재',
    DOWNTREND: '하락 조건 우세', STRONG_DOWNTREND: '하락 조건 우세(높음)',
    INSUFFICIENT_DATA: '방향 판단 보류' } as Record<string, string>)[state ?? ''] ?? '판단 대기'
}
export const trendScoreHelp = '방향 점수는 0이면 하락 쪽, 50이면 중립, 100이면 상승 쪽인 가중 규칙 점수예요. 이동평균·고점·저점의 방향 조건에 거래량 보조와 ATR 급증 조정도 반영해요. 단순히 찬성하는 지표 개수를 센 비율이나 실제 변화 크기·상승 확률이 아니에요.'
export const trendScoreBands = '80 이상: 상승 조건 우세(높음) · 60 이상~80 미만: 상승 조건 우세 · 40 이상~60 미만: 중립·조건 혼재 · 20 이상~40 미만: 하락 조건 우세 · 20 미만: 하락 조건 우세(높음)'
export function trendScore(value?: number | null): string {
  return value != null && Number.isFinite(value) ? `${value} / 100` : '판단 보류'
}
export function trendTimeframe(value: string): string {
  return ({ '4h': '4시간봉', '1d': '일봉', '1w': '주봉' } as Record<string, string>)[value] ?? value
}
export function movementPeriod(timeframe: string, bars?: number | null): string {
  if (bars == null || !Number.isInteger(bars) || bars <= 0) return '비교 기간 미제공'
  const duration = timeframe === '4h' ? `${bars * 4}시간` : timeframe === '1d' ? `${bars}일` : timeframe === '1w' ? `${bars}주` : null
  return `${bars}봉 전 → 최근 마감된 캔들${duration ? ` · ${duration}` : ''}`
}
export function movementStatus(value?: string): string {
  return ({ READY: '측정 가능', PARTIAL: '일부 계산 보류', INSUFFICIENT_DATA: '자료 부족 · 보류',
    STALE: '자료 지연 · 보류', GAPPED: '봉 누락·중복 · 보류', LEGACY_UNVERIFIED: '이전 응답 · 미제공' } as Record<string, string>)[value ?? ''] ?? '변화 자료 미제공'
}
// A small but nonzero movement must not be rounded into a claim of no movement.
export function movementNumber(value?: number | null, signed = true): string {
  if (value == null || !Number.isFinite(value)) return '미제공'
  if (value === 0) return '0.00'
  const magnitude = Math.abs(value)
  const digits = Math.max(2, Math.min(8, 2 - Math.floor(Math.log10(magnitude))))
  const number = magnitude < 0.00000001 ? magnitude.toExponential(2)
    : new Intl.NumberFormat('ko-KR', { minimumFractionDigits: 2, maximumFractionDigits: digits }).format(magnitude)
  return `${value < 0 ? '−' : signed ? '+' : ''}${number}`
}
export function movementRows(movement?: TrendMovement | null) {
  const usable = movement?.status === 'READY' || movement?.status === 'PARTIAL'
  return [
    { label: '종가 변화', value: usable ? movement.closeChangePercent : null, unit: '%' },
    { label: 'MA120 변화', value: usable ? movement.ma120ChangePercent : null, unit: '%' },
    { label: '변동성 대비 MA120 기울기', value: usable ? movement.ma120SlopeAtrPerBar : null, unit: 'ATR/봉' },
  ].map(row => ({ ...row, text: row.value == null || !Number.isFinite(row.value) ? '계산 보류' : `${movementNumber(row.value)} ${row.unit}` }))
}
export function movementAtr(movement?: TrendMovement | null, unit = ''): string {
  const value = movement?.status === 'READY' || movement?.status === 'PARTIAL' ? movement.atr14 : null
  return value == null || !Number.isFinite(value) ? '미제공' : `${movementNumber(value, false)}${unit ? ` ${unit}` : ''}`
}
export function trendContributionMeasurement(part: TrendContribution, movement?: TrendMovement | null): string | null {
  if (part.id === 'ma120-slope') {
    const precise = movement?.status === 'READY' || movement?.status === 'PARTIAL' ? movement.ma120ChangePercent : null
    if (precise != null && Number.isFinite(precise)) return `${movementNumber(precise)} ${part.unit}`
    // Legacy contribution values were rounded to eight places; do not infer their original magnitude.
    if (part.value === 0 && part.points != null && part.points !== 0) return '표시 정밀도 미만 · 방향만 확인'
  }
  return part.value == null ? null : `${movementNumber(part.value, false)} ${part.unit}`
}
export function movementFormula(movement?: TrendMovement | null): string {
  const bars = movement?.lookbackBars
  if (bars == null || !Number.isInteger(bars) || bars <= 0) return '변화 측정 정보가 없는 응답이에요. 자료가 없는 값은 0으로 표시하지 않아요.'
  return `변화율 = (최근 값 ÷ ${bars}봉 전 값 − 1) × 100. 변동성 대비 기울기 = (최근 MA120 − ${bars}봉 전 MA120) ÷ (${bars} × 최근 ATR14), 단위는 ATR/봉이에요. 서로 다른 주기의 ${bars}봉은 같은 기간이 아니며 합산하지 않아요. 이 값으로 새 등급을 만들거나 방향 점수를 바꾸지 않아요.`
}
export function movementExplanation(movement?: TrendMovement | null): string {
  const explanation = movement?.explanation?.trim()
  if (!explanation) return movementFormula(movement)
  const usable = movement?.status === 'READY' || movement?.status === 'PARTIAL'
  return explanation + (usable && !explanation.includes('ATR/봉') ? ' 기울기 단위는 ATR/봉이에요.' : '')
}
