export type SignalDetailTab = 'risk' | 'coverage' | 'score'
export interface SignalExplanationItem {
  id: string; label: string; status: string; observed: string; criterion: string; detail: string
  observedAt: string | null; receivedAt: string | null
}
export interface SignalCoverageArea {
  id: string; label: string; quality: string; coveragePercent: number; weightPercent: number; items: SignalExplanationItem[]
}
export interface SignalScoreLimit {
  id: string; label: string; ceiling: number | null; binding: boolean; observed: string; criterion: string; detail: string
}
export interface SignalExplanation {
  version: 'signal-explanation-v1'; asOf: string; regimeSnapshotId: string
  coverageAreas: SignalCoverageArea[]; riskItems: SignalExplanationItem[]; scoreLimits: SignalScoreLimit[]
  scoreCeiling: number | null; scoreReduction: number | null; notes: string[]
}
interface SignalSummary { asOf: string; regimeSnapshotId: string; score: number | null; technicalSubtotal: number | null; regimeCoveragePercent: number; state: string }
const record = (v: unknown): v is Record<string, unknown> => !!v && typeof v === 'object' && !Array.isArray(v)
const whole = (v: unknown): v is number => typeof v === 'number' && Number.isInteger(v) && v >= 0 && v <= 100
const optionalScore = (v: unknown) => v === null || whole(v)
const textFields = (v: Record<string, unknown>, fields: string[]) => fields.every(k => typeof v[k] === 'string')
const itemStates = ['ELIGIBLE', 'EXCLUDED', 'UNAVAILABLE', 'HIGH', 'CAUTION', 'NO_ELEVATED_FLAG']
const areaIds = ['TREND', 'DERIVATIVES', 'MACRO', 'CRYPTO', 'ONCHAIN']
function item(v: unknown, asOf: string): v is SignalExplanationItem {
  if (!record(v) || !textFields(v, ['id', 'label', 'status', 'observed', 'criterion', 'detail']) || !itemStates.includes(String(v.status))) return false
  // Excluded raw observations may be future-dated: retain their reason, never certify them as usable.
  return ['observedAt', 'receivedAt'].every(k => v[k] === null || typeof v[k] === 'string' && Number.isFinite(Date.parse(v[k] as string))
    && (['EXCLUDED', 'UNAVAILABLE'].includes(String(v.status)) || Date.parse(v[k] as string) <= Date.parse(asOf)))
}
export function validSignalExplanation(v: unknown, base: SignalSummary): v is SignalExplanation {
  if (!record(v) || v.version !== 'signal-explanation-v1' || v.asOf !== base.asOf || v.regimeSnapshotId !== base.regimeSnapshotId
    || !Array.isArray(v.coverageAreas) || v.coverageAreas.length > 5 || !Array.isArray(v.riskItems) || !Array.isArray(v.scoreLimits)
    || !optionalScore(v.scoreCeiling) || !optionalScore(v.scoreReduction) || !Array.isArray(v.notes) || !v.notes.every(n => typeof n === 'string')) return false
  if (!v.coverageAreas.every(a => record(a) && textFields(a, ['id', 'label', 'quality']) && areaIds.includes(String(a.id))
    && whole(a.coveragePercent) && a.weightPercent === 20 && Array.isArray(a.items) && a.items.every(i => item(i, base.asOf)))
    || new Set(v.coverageAreas.map(a => a.id)).size !== v.coverageAreas.length || !v.riskItems.every(i => item(i, base.asOf))) return false
  if (v.coverageAreas.length === 5 && Math.floor(v.coverageAreas.reduce((s, a) => s + a.coveragePercent, 0) / 5) !== base.regimeCoveragePercent) return false
  if (!v.scoreLimits.every(l => record(l) && textFields(l, ['id', 'label', 'observed', 'criterion', 'detail'])
    && optionalScore(l.ceiling) && typeof l.binding === 'boolean')) return false
  if (new Set(v.scoreLimits.map(l => l.id)).size !== v.scoreLimits.length) return false
  if (base.score === null) return v.scoreCeiling === null && v.scoreReduction === null && v.scoreLimits.every(l => !l.binding)
  if (base.technicalSubtotal === null || !whole(v.scoreCeiling) || !whole(v.scoreReduction)
    || v.scoreLimits.some(l => l.ceiling === null) || Math.min(100, ...v.scoreLimits.map(l => l.ceiling)) !== v.scoreCeiling
    || Math.min(base.technicalSubtotal, v.scoreCeiling) !== base.score || base.technicalSubtotal - base.score !== v.scoreReduction) return false
  const subtotal = base.technicalSubtotal, ceiling = v.scoreCeiling
  return v.scoreLimits.every(l => l.binding === (subtotal > ceiling && l.ceiling === ceiling))
}
export function coverageFormula(areas: SignalCoverageArea[]): string | null {
  if (areas.length !== 5) return null
  const total = areas.reduce((s, a) => s + a.coveragePercent, 0), average = total / 5
  return `(${areas.map(a => a.coveragePercent).join(' + ')}) ÷ 5 = ${Number.isInteger(average) ? average + '%' : average + '% → ' + Math.floor(average) + '% (소수점 버림)'}`
}
export const signalItemStatus = (status: string) => ({ ELIGIBLE: '반영 가능', EXCLUDED: '반영 제외', UNAVAILABLE: '상세 자료 없음', HIGH: '위험 높음', CAUTION: '위험 주의', NO_ELEVATED_FLAG: '추가 위험 상향 없음' }[status] ?? status)

/** Presentation adapter for the retained v1 response; never changes eligibility or fills missing values. */
export function fundingExplanationView(item: SignalExplanationItem) {
  if (!/^DERIVATIVES:(BINANCE_FUTURES|BYBIT):FUNDING$/.test(item.id)) return null
  const numeric = '([+-]?(?:\\d+(?:\\.\\d+)?|\\.\\d+)(?:[eE][+-]?\\d+)?)'
  const read = (label: string, unit: string) => item.observed.match(new RegExp(`(?:^| · )${label} ${numeric}${unit}(?: · |$)`))?.[1] ?? null
  const rawRate = read('원천 요율', '%'), normalizedRate = read('8시간 환산', '%'), intervalHours = read('정산 주기', '시간')
  // Only the primary exclusion reason may select this explanation. A trailing quality code may be outdated
  // when another gate (source failure, receipt age, wrong market) was the actual reason for exclusion.
  const awaitingInterval = item.status === 'EXCLUDED'
    && item.detail.startsWith('미반영: Funding 품질 UNVERIFIED_INTERVAL,')
  const conflict = awaitingInterval && /충돌|다른 주기 정보가 겹쳐/.test(item.detail)
  const primary = item.detail.split(' · 출처')[0] ?? item.detail
  const latestness = item.status === 'EXCLUDED' && /마지막 수신 후 3분 초과|정산 이후 원천 주기 \+ 30분 초과|미반영: 원천 상태 STALE/.test(primary)
  const reason = awaitingInterval
    ? conflict ? '해당 정산 구간의 주기 기록이 서로 맞지 않아, 8시간 환산과 점수 반영을 보류해요.'
      : `${rawRate === null ? '해당 정산 구간의' : '정산 요율은 받았지만, 그 회차에 적용된'} 주기 확인 기록이 부족해요. 8시간 환산과 점수 반영은 검증 후 진행해요.`
    : item.status === 'ELIGIBLE' ? '이 분석 시점에는 정산 요율·주기·시각 검증을 통과했어요. 요율의 높고 낮음과 매매 판단은 별개예요.'
      : latestness ? '이전 정산 자료는 있지만 최신성 기준을 넘었어요. 새 자료를 확인하기 전까지 점수에 반영하지 않아요.'
        : '이 분석에서는 Funding 자료를 점수에 반영하지 않았어요. 수집·주기·시각 등 구체적인 사유는 아래 세부 기록에서 확인할 수 있어요.'
  return {
    rawRate, normalizedRate, intervalHours, awaitingInterval, reason,
    statusLabel: awaitingInterval ? conflict ? '정산 주기 기록 확인 필요' : '정산 주기 검증 대기'
      : latestness ? '자료 최신성 확인 필요' : signalItemStatus(item.status),
  }
}
export const signalStateLabel = (state: string) => ({ HELD: '판단 보류', RISK: '위험 경고', WATCH: '관망', INTEREST: '관심 조건' }[state] ?? '자료 확인')
export const signalRiskMeaning = (risk: string) => ({
  HIGH: '유효하게 확인한 거시·파생 경고 중 높은 위험 조건이 있어요. 위험 상한은 29점이며, 최종 판단이 가능하면 점수와 별개로 ‘위험 경고’를 표시해요.',
  CAUTION: '유효하게 확인한 거시·파생 경고 중 주의 조건이 있어요. 위험 상한은 59점이며, 최종 판단이 가능하면 점수와 별개로 ‘위험 경고’를 표시해요.',
  NO_ELEVATED_FLAG: '확인된 거시·파생 자료에서 추가 위험 상향 조건이 관측되지 않았어요. 안전이나 상승을 보장하는 뜻은 아니에요.',
  PARTIAL_UNKNOWN: '위험 자료 일부가 부족하고 확인된 상향 경고도 없어 위험을 확정할 수 없어요. 정상·안전으로 간주하지 않고 최종 Signal을 보류해요.',
  UNKNOWN: '위험 판단에 필요한 유효 자료를 확보하지 못했어요. 최종 Signal은 보류하며 0점으로 처리하지 않아요.',
}[risk] ?? '이 응답의 위험 분류를 확인해 주세요. 상세 근거가 없으면 위험 원인을 추측하지 않아요.')
