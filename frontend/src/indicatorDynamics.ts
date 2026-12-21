import type { IndicatorPath } from './indicatorPath'
import { fundingHoldLabel } from './derivatives.ts'
export interface IndicatorChange {
  window: string; status: string; direction: string; previous: number | null; current: number | null
  difference: number | null; differenceUnit: string; changePercent: number | null
  from: string | null; to: string | null; samples: number; consecutiveChanges: number
  interpretation: string; evidenceIds: string[]
}
export interface MetricDynamics {
  id: string; area: string; label: string; provider: string; currentQuality: string; changes: IndicatorChange[]; path?: IndicatorPath
  history?: { from: string | null; to: string | null; loadedObservations: number; note: string } | null
}
export interface DynamicsReport { asOf: string; ruleVersion: string; appliedToRegime: boolean; metrics: MetricDynamics[]; note: string }
export function changeLabel(change: IndicatorChange): string {
  const missingLabels: Record<string, string> = { STORAGE_ERROR: '이력 조회 오류', CURRENT_UNAVAILABLE: '현재 자료 확인 필요',
    INSUFFICIENT_HISTORY: '비교 이력 부족', WINDOW_NOT_COVERED: '필요 기간 미확보', BASELINE_NOT_OBSERVED: '해당 시점 관측 없음',
    ANCHOR_UNAVAILABLE: '현재값·이력 대조 대기', GAPPED_HISTORY: '비교 구간 누락·중복', DUPLICATE_HISTORY: '관측 중복 확인 필요' }
  if (change.status !== 'READY') return `${change.window} · ${fundingHoldLabel(change.status) ?? missingLabels[change.status] ?? '비교 상태 확인 필요'}`
  const delta = change.difference
  const number = delta === null ? '—' : new Intl.NumberFormat('ko-KR', Math.abs(delta) > 0 && Math.abs(delta) < .000001
    ? { notation: 'scientific', maximumSignificantDigits: 3, signDisplay: 'exceptZero' }
    : { maximumFractionDigits: 6, signDisplay: 'exceptZero' }).format(delta)
  const arrow = change.direction === 'UP' ? '↑' : change.direction === 'DOWN' ? '↓' : '변화 없음'
  return `${change.window} · ${arrow} ${number} ${change.differenceUnit}`
}
export function historyAvailability(metric: MetricDynamics): { label: string; text: string } | null {
  const history = metric.history
  if (!history || !history.from || !history.to || !Number.isFinite(Date.parse(history.from)) || !Number.isFinite(Date.parse(history.to))) return null
  const hours = (Date.parse(history.to) - Date.parse(history.from)) / 3600000
  if (hours < 0 || !Number.isSafeInteger(history.loadedObservations) || history.loadedObservations < 1) return null
  const duration = hours < 24 ? `${Math.floor(hours)}시간` : `${Math.floor(hours / 24)}일 ${Math.floor(hours % 24)}시간`
  const format = (value: string) => new Intl.DateTimeFormat('ko-KR', { timeZone: 'Asia/Seoul', month: '2-digit', day: '2-digit', hour: '2-digit', minute: '2-digit', hour12: false }).format(new Date(value))
  return { label: `조회 이력 ${duration} 범위 · ${history.loadedObservations}개`,
    text: `${format(history.from)} ~ ${format(history.to)} KST. ${history.note}\n\n현재값의 ‘데이터 정상’은 최신 값을 확보했다는 뜻이에요. 7일·30일 전 기준값까지 있다는 뜻은 아니에요.\n\n현재 수집은 CoinGecko 최신 시장 자료를 저장하며 수집 이전 도미넌스 이력을 가져오는 기능은 없어요. 비교값이 없을 때 0으로 표시하지 않아요.` }
}
export function changeSections(change: IndicatorChange, reportAt: string) {
  const number = (value: number | null) => value === null ? '—' : new Intl.NumberFormat('ko-KR', { maximumFractionDigits: 8 }).format(value)
  const time = (value: string | null) => value ? new Date(value).toISOString().replace('T', ' ').replace('.000Z', ' UTC') : '미확인'
  return [
    { title: '변화의 의미', body: change.interpretation },
    { title: '비교 값과 기간', body: change.status === 'READY' ? `${number(change.previous)} → ${number(change.current)} · ${time(change.from)} → ${time(change.to)}. ${change.changePercent === null ? '비율 변화율 대신 지표에 맞는 차이 단위를 사용해요.' : `기준값 대비 ${number(change.changePercent)}%.`}` : '유효한 비교 구간을 확보하지 못해 방향을 추측하지 않아요.' },
    { title: '관측과 지속성', body: `${change.samples}개 관측 사용. ${change.consecutiveChanges > 0 ? `비교 구간 끝에서 같은 방향의 변화가 ${change.consecutiveChanges}회 이어졌어요.` : '지속 추세로 분류하지 않았어요.'} 작은 증감까지 센 관측 기록이며 추세 확정이나 예측 확률은 아니에요.` },
    { title: '판단 반영 여부', body: `변화 설명 전용이며 기존 Regime 등급·점수에는 아직 반영하지 않아요. 현재값 확보율과 이력 충분 여부는 별개예요. 별도 변화 평가 시각: ${time(reportAt)}.` },
  ]
}
