export const sentimentSource = 'https://alternative.me/crypto/fear-and-greed-index/'
export interface SentimentPoint { at: string; value: number; classification: string }
export interface SentimentChange { days: number; status: string; baselineAt: string | null; baselineValue: number | null; points: number | null }
export interface SentimentReport {
  version: string; asOf: string; status: string; provider: string; market: string
  includedInRegime: false; historicalReplayEligible: false; latest: SentimentPoint | null
  receivedAt: string | null; lastAttemptAt: string | null; nextAttemptAt: string | null; error: string | null
  availableDays: number; historyFrom: string | null; changes: SentimentChange[]
  average7d: number | null; average30d: number | null; history: SentimentPoint[]
}
const classifications: Record<string, string> = { 'Extreme Fear': '극단적 공포', Fear: '공포', Neutral: '중립', Greed: '탐욕', 'Extreme Greed': '극단적 탐욕' }
export function sentimentClass(value: string) { return classifications[value] ?? '분류 확인 필요' }
export function sentimentStatus(status: string) {
  return ({ READY: '자료 정상', WAITING: '첫 자료 수집 중', STALE: '자료 지연 · 해석 보류', ERROR: '수집 확인 필요', DISABLED: '수집 꺼짐' } as Record<string, string>)[status] ?? '조회 확인 필요'
}
export function pointChange(value: number | null) { return value == null ? '—' : `${value > 0 ? '+' : ''}${value}점` }
export function changeReason(change: SentimentChange) {
  if (change.status === 'MISSING_BASELINE') return `${change.days}일 전 기준 자료 없음`
  if (change.status !== 'READY') return '최신 자료 확인까지 비교 보류'
  return change.points === 0 ? '점수 변화 없음' : (change.points ?? 0) > 0 ? '탐욕 쪽으로 이동' : '공포 쪽으로 이동'
}
export function sentimentTime(value: string | null | undefined) {
  return value && Number.isFinite(Date.parse(value)) ? new Intl.DateTimeFormat('ko-KR', {
    month: '2-digit', day: '2-digit', hour: '2-digit', minute: '2-digit', timeZone: 'Asia/Seoul', hour12: false,
  }).format(new Date(value)) + ' KST' : '—'
}
export function parseSentiment(value: unknown): SentimentReport {
  const r = value as SentimentReport
  const timestamp = (at: unknown) => typeof at === 'string' && /^\d{4}-\d{2}-\d{2}T.*Z$/.test(at) && Number.isFinite(Date.parse(at))
  const optionalTime = (at: unknown) => at === null || timestamp(at)
  const score = (v: unknown) => typeof v === 'number' && Number.isFinite(v) && v >= 0 && v <= 100
  const point = (p: SentimentPoint) => p && timestamp(p.at) && score(p.value) && Number.isInteger(p.value) && Object.hasOwn(classifications, p.classification)
  if (!r || r.version !== 'crypto-sentiment-v1' || !timestamp(r.asOf) || r.provider !== 'ALTERNATIVE_ME' || r.market !== 'BTC'
    || r.includedInRegime !== false || r.historicalReplayEligible !== false || !['READY','WAITING','STALE','ERROR','DISABLED'].includes(r.status)
    || ![r.receivedAt,r.lastAttemptAt,r.nextAttemptAt,r.historyFrom].every(optionalTime)
    || !(r.error === null || typeof r.error === 'string' && r.error.length <= 300)
    || !(r.latest === null || point(r.latest)) || r.status === 'READY' && !r.latest
    || !Number.isInteger(r.availableDays) || r.availableDays < 0 || r.availableDays > 366
    || !Array.isArray(r.history) || r.history.length > 31 || !r.history.every(point)
    || !Array.isArray(r.changes) || r.changes.length !== 3
    || ![r.average7d, r.average30d].every(v => v === null || score(v))) throw new Error('Invalid sentiment report')
  for (const [i, c] of r.changes.entries()) {
    if (!c || c.days !== [1,7,30][i] || !optionalTime(c.baselineAt)
      || !(c.baselineValue === null || score(c.baselineValue) && Number.isInteger(c.baselineValue))
      || !['READY','MISSING_BASELINE','WAITING','STALE','ERROR','DISABLED'].includes(c.status)
      || (c.status === 'READY' ? r.status !== 'READY' || !c.baselineAt || c.baselineValue === null || c.points !== r.latest!.value - c.baselineValue
        : c.points !== null || c.baselineAt !== null || c.baselineValue !== null)) throw new Error('Invalid sentiment comparison')
  }
  if (r.history.some((p, i) => Date.parse(p.at) > Date.parse(r.asOf) || i > 0 && p.at.slice(0,10) <= r.history[i-1]!.at.slice(0,10))) throw new Error('Invalid sentiment dates')
  if (r.latest && (Date.parse(r.latest.at) > Date.parse(r.asOf) || !r.receivedAt || Date.parse(r.latest.at) > Date.parse(r.receivedAt))) throw new Error('Invalid latest sentiment time')
  if (r.status !== 'READY' && (r.average7d !== null || r.average30d !== null)) throw new Error('Unavailable sentiment averages')
  for (const c of r.changes) if (c.status === 'READY') {
    const days = (Date.parse(r.latest!.at.slice(0,10)) - Date.parse(c.baselineAt!.slice(0,10))) / 86400000
    if (days !== c.days) throw new Error('Invalid comparison date')
  }
  return r
}
export function sentimentBars(report: SentimentReport) {
  if (!report.latest) return []
  const end = new Date(report.latest.at.slice(0,10) + 'T00:00:00Z').getTime()
  const byDay = new Map(report.history.map(p => [p.at.slice(0,10), p]))
  return Array.from({ length: 30 }, (_, i) => {
    const day = new Date(end - (29-i)*86400000).toISOString().slice(0,10)
    return { day, point: byDay.get(day) ?? null }
  })
}
export const sentimentHelp = [
  { title: '무엇을 보나요?', body: 'Alternative.me의 비트코인 대상 일별 공포·탐욕 지수예요. 0에 가까우면 공포, 100에 가까우면 탐욕이에요. 알트 개별 심리나 상승 확률이 아니에요. 상태 이름은 제공업체의 분류를 번역해요.' },
  { title: '어떻게 계산하나요?', body: '제공업체가 변동성·거래량/모멘텀·소셜 반응·BTC 도미넌스·검색 동향 등을 종합해요. 앱은 원천 점수를 가져오며 다시 계산하지 않아요. 공식 설명의 설문 항목은 중단 상태라 고정 비중을 임의로 재구성하지 않아요.' },
  { title: '변화는 어떻게 읽나요?', body: '최신 원천 날짜와 정확히 1·7·30일 전 UTC 날짜의 점수 차이예요. +는 탐욕 쪽, −는 공포 쪽 이동이며 수익률이 아니에요. 평균은 최신 날짜를 포함한 연속 7일/30일이 모두 있을 때만 계산해요.' },
  { title: 'VIX·기존 점수와의 차이', body: 'VIX는 미국 증시 예상 변동성이고, 이 지수는 BTC 시장 심리예요. 가격·거래량·도미넌스 근거의 중복을 피하려고 Regime·Signal·근거 확보율에 합산하지 않아요. 공포=매수, 탐욕=매도로 해석하지 않아요.' },
]
