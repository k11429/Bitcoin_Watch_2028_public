export interface IndicatorPath {
  status: string; policyVersion: string; interval: string; stepUnit: string
  latestStep: number | null; typicalStep: number | null; magnitudeRatio: number | null; noiseBand: number | null
  direction: string; consecutiveSteps: number; transition: string; precedingSteps: number
  baselineSamples: number; baselineFrom: string | null; baselineTo: string | null; from: string | null; to: string | null
  evidenceIds: string[]; explanation: string
}
const number = (n: number | null) => n === null ? '—' : new Intl.NumberFormat('ko-KR', Math.abs(n) > 0 && Math.abs(n) < .0001
  ? { notation: 'scientific', maximumSignificantDigits: 3 } : { maximumFractionDigits: 4 }).format(n)
const time = (n: string | null) => n ? new Date(n).toISOString().replace('T', ' ').replace('.000Z', ' UTC') : '미확인'
export function pathLabel(path: IndicatorPath): string {
  const marketLabels: Record<string, string> = { HOURLY_HISTORY_INCOMPLETE: '시간별 자료 축적·누락 확인',
    ANCHOR_UNAVAILABLE: '현재값·이력 대조 대기', DUPLICATE_HISTORY: '관측 중복 확인 필요', GAPPED_HISTORY: '연속 관측 누락·중복' }
  if (marketLabels[path.status]) return `흐름 분석 · ${marketLabels[path.status]}`
  if (path.status !== 'READY') return `흐름 분석 · ${fundingHoldLabel(path.status) ?? (path.status === 'IRREGULAR_HISTORY' ? '불규칙 이력' : path.status === 'STORAGE_ERROR' ? '이력 조회 오류' : path.status === 'CURRENT_UNAVAILABLE' ? '현재 자료 확인 필요' : path.status === 'FLAT_BASELINE' ? '변동폭 기준 부족' : '비교 자료 확인 필요')}`
  if (path.transition === 'REVERSAL_RULE_MET') return '흐름 · 전환 조건 충족(시범)'
  if (path.transition === 'REVERSAL_CANDIDATE') return '흐름 · 전환 후보(시범)'
  if (path.direction === 'WITHIN_BAND') return '흐름 · 최근 변화가 기준 범위 이내'
  return `흐름 · ${path.direction === 'UP' ? '증가' : '감소'} ${path.consecutiveSteps}회 연속(시범)`
}
export function pathSections(path: IndicatorPath) {
  if (path.status !== 'READY') return [
    { title: '분류 보류 이유', body: path.explanation },
    { title: '기간별 비교와는 별개', body: '두 시점의 증감을 계산할 수 있어도 변동폭·지속성에 필요한 연속 이력은 부족할 수 있어요. 보류는 횡보나 안전을 뜻하지 않아요.' },
    { title: '판단 반영 여부', body: '시범 설명 규칙이며 종합 Regime 등급과 매매 신호에는 반영하지 않아요.' },
  ]
  return [
    { title: '최근 변화의 크기', body: `${path.interval} 변화 ${number(path.latestStep)} ${path.stepUnit}. 이번 변화를 제외한 직전 ${path.baselineSamples}회 절대 변동폭 중앙값은 ${number(path.typicalStep)} ${path.stepUnit}이고, 최근 변화폭은 그 ${number(path.magnitudeRatio)}배예요. 장기 분포나 성공 확률이 아니에요.` },
    { title: '지속성과 전환', body: `기준 범위는 ±${number(path.noiseBand)} ${path.stepUnit}(중앙값의 25%)예요. 최근 10회 안에서 이 범위를 넘는 ${path.direction === 'UP' ? '증가' : path.direction === 'DOWN' ? '감소' : '한 방향 변화'}가 끝에서 ${path.consecutiveSteps}회 연속 관측됐어요. 이전 방향 3회 뒤 반대 방향 1~2회는 후보, 3회 이상은 시범 전환 조건 충족이에요. 범위 안 변화는 연속 횟수를 끊어요.` },
    { title: '관측 기간', body: `기준 구간: ${time(path.baselineFrom)} ~ ${time(path.baselineTo)}. 최근 변화: ${time(path.from)} ~ ${time(path.to)}. 새로고침 횟수가 아닌 고유 관측으로 계산해요.` },
    { title: '시범 규칙의 한계', body: `${path.policyVersion}. 25%·3회는 검증 중인 설명 기준이지 시장 추세 확정 조건이 아니에요. 지표 수치 증가가 호재라는 뜻은 아니며, Regime 등급·점수에 반영하지 않아요. ${path.policyVersion === 'market-structure-path-v0.1-experimental' ? '시장 지표는 매 시간 기준 이전45분 이내의 실제 관측22개를 선택해요. 실제 관측 간격은 일정하지 않을 수 있고 중간 자료를 보간하지 않아요. 도미넌스는%p, 시총·24시간 거래대금은% 변화예요.' : 'OI는 1시간 간격, Funding은 확정 정산별 8시간 환산값을 비교해요.'}` },
  ]
}
import { fundingHoldLabel } from './derivatives.ts'
