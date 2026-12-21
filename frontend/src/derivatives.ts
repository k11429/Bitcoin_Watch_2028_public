export interface DerivativesMetrics {
  windowStart: string | null; windowEnd: string | null; priceUsdt: number | null
  openInterestBtc: number | null; openInterestNotionalUsdt: number | null
  priceChangePercent: number | null; openInterestChangePercent: number | null
  fundingAt: string | null; fundingRatePercent: number | null
  fundingIntervalHours: number | null; fundingRate8hPercent: number | null
}
export interface DerivativesRiskSignal {
  id: string; code: string; severity: string; observedAt: string; evidenceIds: string[]
}
export interface DerivativesProvider {
  provider: string; symbol: string; status: string; state: string
  receivedAt: string | null; lastAttemptAt: string | null; source: string | null; openInterestBasis: string | null
  metrics: DerivativesMetrics | null; evidence: { id: string; text: string }[]; warnings: string[]
  // Optional only for an older response during an update; missing quality is never treated as READY.
  priceOiState?: string; priceOiQuality?: string; fundingQuality?: string; riskSignals?: DerivativesRiskSignal[]
}
export interface DerivativesContext {
  asOf: string; ruleVersion: string; state: string; quality: string; coveragePercent: number
  summary: string; providers: DerivativesProvider[]
}

export interface FundingHistoryStatus {
  provider: 'BINANCE_FUTURES' | 'BYBIT'; state: 'PENDING' | 'FETCHING' | 'FETCHED' | 'RETRY_WAIT' | 'DISABLED'
  message: string; lastAttemptAt: string | null; lastSuccessAt: string | null; nextRetryAt: string | null
  from: string | null; to: string | null; fetchedCount: number; availableSettlements: number
  previousSettlementAt: string | null; latestSettlementAt: string | null
  observedFrom: string | null; observedThrough: string | null; intervalMinutes: number | null
  fundingQuality: string; fundingReason: string
}
export type FundingHistoryResult = { status: 'READY'; rows: FundingHistoryStatus[] }
  | { status: 'ERROR' | 'AUTH'; rows: null }
type FundingHistoryFetcher = (input: string, init?: RequestInit) => Promise<Pick<Response, 'ok' | 'status' | 'json'>>

/** Read-only polling; invalidation also rejects late responses from a previous login. */
export function createFundingHistoryLoader(fetcher: FundingHistoryFetcher, publish: (result: FundingHistoryResult) => void) {
  let requestId = 0
  let controller: AbortController | undefined
  return {
    invalidate() { requestId += 1; controller?.abort(); controller = undefined },
    async load() {
      const id = ++requestId
      controller?.abort()
      const currentController = new AbortController()
      controller = currentController
      let result: FundingHistoryResult
      try {
        const response = await fetcher('/api/v1/market/derivatives/funding-history', {
          method: 'GET', credentials: 'same-origin', signal: currentController.signal,
        })
        if (id !== requestId || currentController.signal.aborted) return
        if (response.status === 401) result = { status: 'AUTH', rows: null }
        else if (!response.ok) result = { status: 'ERROR', rows: null }
        else {
          const rows: unknown = await response.json()
          result = Array.isArray(rows) && rows.every(row => row && typeof row === 'object'
            && ['BINANCE_FUTURES', 'BYBIT'].includes(row.provider))
            ? { status: 'READY', rows: rows as FundingHistoryStatus[] } : { status: 'ERROR', rows: null }
        }
      } catch { result = { status: 'ERROR', rows: null } }
      if (id === requestId && !currentController.signal.aborted) publish(result)
    },
  }
}

const fundingRecoveryLabels: Record<string, string> = {
  PENDING: '자동 보충 대기', FETCHING: '과거 정산값 조회 중', FETCHED: '자동 보충 조회 완료',
  RETRY_WAIT: '자동 보충 재시도 대기', DISABLED: '자동 보충 비활성화',
}
function fundingHistoryTime(value: string | null | undefined): string {
  if (typeof value !== 'string' || !Number.isFinite(Date.parse(value))) return '미확인'
  return new Intl.DateTimeFormat('ko-KR', {
    timeZone: 'Asia/Seoul', year: 'numeric', month: '2-digit', day: '2-digit',
    hour: '2-digit', minute: '2-digit', second: '2-digit', hour12: false,
  }).format(new Date(value))
}
function fundingHistoryCount(value: number | null | undefined): string {
  return value != null && Number.isSafeInteger(value) && value >= 0 ? `${derivativesNumber(value, 0)}개` : '미확인'
}
export function fundingHistoryView(rows: readonly FundingHistoryStatus[] | null, provider: string,
  status: 'LOADING' | 'READY' | 'ERROR' | 'AUTH') {
  const matching = status === 'READY' ? rows?.filter(row => row.provider === provider) ?? [] : []
  const row = matching.length === 1 ? matching[0] : undefined
  const knownState = row && Object.hasOwn(fundingRecoveryLabels, row.state)
  const knownQuality = row && (row.fundingQuality === 'READY' || Object.hasOwn(fundingQualityLabels, row.fundingQuality)
    || row.fundingQuality === 'INSUFFICIENT_HISTORY')
  const interval = row?.intervalMinutes
  return {
    state: knownState ? fundingRecoveryLabels[row.state] : '자동 보충 상태 미확인',
    message: status === 'ERROR' ? '이력 상태를 가져오지 못했어요. 정산값이 0개라는 뜻은 아니에요.'
      : status === 'AUTH' ? '로그인 세션을 확인해 주세요.'
      : status === 'LOADING' ? '저장된 이력 상태를 확인하고 있어요.'
      : typeof row?.message === 'string' && row.message.trim() ? row.message : '이력 상태를 확인하지 못했어요.',
    available: fundingHistoryCount(row?.availableSettlements), fetched: fundingHistoryCount(row?.fetchedCount),
    previousSettlementAt: fundingHistoryTime(row?.previousSettlementAt), latestSettlementAt: fundingHistoryTime(row?.latestSettlementAt),
    observedFrom: fundingHistoryTime(row?.observedFrom), observedThrough: fundingHistoryTime(row?.observedThrough),
    lastAttemptAt: fundingHistoryTime(row?.lastAttemptAt), lastSuccessAt: fundingHistoryTime(row?.lastSuccessAt),
    nextRetryAt: row?.nextRetryAt == null && knownState ? '예정 없음' : fundingHistoryTime(row?.nextRetryAt),
    from: fundingHistoryTime(row?.from), to: fundingHistoryTime(row?.to),
    interval: interval != null && Number.isFinite(interval) && interval > 0
      ? interval % 60 === 0 ? `${derivativesNumber(interval / 60)}시간` : `${derivativesNumber(interval)}분` : '미확인',
    quality: row?.fundingQuality === 'READY' ? '환산 근거 확인'
      : `${knownQuality ? derivativesStatusLabel(row.fundingQuality) : '환산 근거 미확인'} · 환산·경고 판단 보류`,
    reason: typeof row?.fundingReason === 'string' ? row.fundingReason : '',
  }
}
export const fundingHistoryHelp = '자동 보충은 최근 8일 정산값을 조회하고, 이력 부족·누락·지연 시 다시 확인해요. 정산값 조회 완료와 환산 근거 확인은 별개예요. 과거 정산 구간에 적용된 주기 근거가 없으면 추가 조회 후에도 주기 검증을 기다릴 수 있어요. 아래 시각은 한국 시간(KST)이에요.'

export function derivativesStateLabel(state?: string): string {
  return ({ LONG_CROWDING: '롱 쏠림 가능성', SHORT_CROWDING: '숏 쏠림 가능성', DELEVERAGING: '포지션 축소',
    BUILDUP_UP: '가격 상승·OI 증가', BUILDUP_DOWN: '가격 하락·OI 증가', POSITIVE_FUNDING_EXTREME: '양수 Funding 편향',
    NEGATIVE_FUNDING_EXTREME: '음수 Funding 편향', NO_STRONG_PATTERN: '뚜렷한 패턴 없음', MIXED: '거래소별 관측 혼재',
    INSUFFICIENT_DATA: '판단 보류' } as Record<string, string>)[state ?? ''] ?? '상태 확인 필요'
}
const fundingQualityLabels: Record<string, string> = {
  METADATA_UNAVAILABLE: '정산 주기 미확인', METADATA_STALE: '정산 주기 정보 지연',
  FUTURE_METADATA: '주기 정보 시각 확인 필요', UNVERIFIED_INTERVAL: '정산 주기 검증 대기',
  GAPPED_SETTLEMENTS: '정산 관측 누락', INVALID_HISTORY: '정산 이력 확인 필요', STALE_SETTLEMENT: '정산 관측 지연',
}
export function fundingHoldLabel(status?: string): string | undefined { return fundingQualityLabels[status ?? ''] }
export function derivativesStatusLabel(status?: string): string {
  return ({ READY: '데이터 정상', PARTIAL: '부분 분석', ERROR: '수집 오류', STALE: '오래된 데이터', WAITING: '수집 대기',
    DISABLED: '비활성화', INSUFFICIENT_DATA: '근거 부족', GAPPED: '정산 관측 누락', DUPLICATE: '중복 관측 확인 필요',
    INSUFFICIENT_HISTORY: '정산 이력 부족', UNVERIFIED: '품질 확인 필요', ...fundingQualityLabels,
  } as Record<string, string>)[status ?? ''] ?? '품질 확인 필요'
}

type QualityProvider = Pick<DerivativesProvider, 'provider' | 'status' | 'priceOiQuality' | 'fundingQuality'>
const qualityProviderIds = ['BINANCE_FUTURES', 'BYBIT'] as const
const summaryQualityLabels: Record<string, string> = {
  READY: '정상', ERROR: '수집 오류', STALE: '데이터 지연', DISABLED: '비활성화', WAITING: '수집 대기',
  INSUFFICIENT_DATA: '근거 부족', INSUFFICIENT_HISTORY: '이력 부족', GAPPED: '정산 관측 누락',
  DUPLICATE: '중복 관측 확인 필요', UNVERIFIED: '미확인', LEGACY_UNVERIFIED: '미확인', ...fundingQualityLabels,
}
function effectiveQualityLabel(provider: QualityProvider | undefined, field: 'priceOiQuality' | 'fundingQuality'): string {
  if (!provider) return '미확인'
  // A failed or stale provider cannot become healthy through an older inner READY field.
  if (['ERROR', 'STALE', 'DISABLED', 'WAITING'].includes(provider.status)) {
    return summaryQualityLabels[provider.status] ?? '미확인'
  }
  if (!['READY', 'PARTIAL', 'INSUFFICIENT_DATA'].includes(provider.status)) return '미확인'
  const quality = provider[field]
  if (!quality || !Object.hasOwn(summaryQualityLabels, quality)) return '미확인'
  if (provider.status === 'INSUFFICIENT_DATA' && quality === 'READY') return '근거 부족'
  return summaryQualityLabels[quality] ?? '미확인'
}
function summarizeQuality(labels: readonly string[]): string {
  if (labels.every(label => label === labels[0])) return labels[0] ?? '미확인'
  if (labels.includes('정상')) return `일부 정상·${labels.find(label => label !== '정상') ?? '미확인'}`
  return '거래소별 상태 혼재'
}
export function derivativesQualitySummary(providers: readonly QualityProvider[] | null | undefined): string {
  const rows = providers ?? []
  // Coverage has two fixed exchange slots; missing/duplicate slots are not valid evidence.
  const unexpectedProvider = rows.some(row => !qualityProviderIds.some(id => id === row.provider))
  const slots = qualityProviderIds.map(id => {
    const matching = rows.filter(row => row.provider === id)
    return !unexpectedProvider && matching.length === 1 ? matching[0] : undefined
  })
  return `가격·OI ${summarizeQuality(slots.map(provider => effectiveQualityLabel(provider, 'priceOiQuality')))} · Funding ${summarizeQuality(slots.map(provider => effectiveQualityLabel(provider, 'fundingQuality')))}`
}

export const derivativesCoverageHelp = '현재 근거 확보율은 Binance Futures·Bybit 2개 거래소의 가격·OI와 Funding, 총 4개 근거 묶음으로 계산해요. 묶음별 25%이며, 두 거래소의 가격·OI만 정상이면 50%예요. 정상 거래소 비율이나 상승 확률·예측 정확도가 아니에요. 현재 근거 확보와 변화·흐름 분석에 필요한 이력의 충분성은 별개예요.'

export function derivativesNumber(value?: number | null, digits = 2): string {
  return value == null || !Number.isFinite(value) ? '—' : new Intl.NumberFormat('ko-KR', { maximumFractionDigits: digits }).format(value)
}
export function derivativesPercent(value?: number | null, digits = 2): string {
  return value == null || !Number.isFinite(value) ? '—' : `${value > 0 ? '+' : ''}${value.toFixed(digits)}%`
}

export function derivativesView(provider: Pick<DerivativesProvider, 'priceOiState' | 'priceOiQuality' | 'fundingQuality' | 'riskSignals' | 'metrics'>) {
  const fundingReady = provider.fundingQuality === 'READY' && provider.metrics?.fundingRate8hPercent != null
    && Number.isFinite(provider.metrics.fundingRate8hPercent)
  const priceOiReady = provider.priceOiQuality === 'READY'
  const risks = (provider.riskSignals ?? []).map(signal => ({
    ...signal,
    label: `${signal.severity === 'HIGH' ? '위험 높음' : signal.severity === 'CAUTION' ? '위험 주의' : '수준 확인 필요'} · ${derivativesStateLabel(signal.code)}`,
  }))
  return {
    priceOi: priceOiReady ? derivativesStateLabel(provider.priceOiState) : '가격·OI 판단 보류',
    priceOiQuality: derivativesStatusLabel(provider.priceOiQuality),
    fundingReady,
    fundingQuality: fundingReady ? '환산 근거 확인' : `${provider.fundingQuality === 'READY' ? '환산 값 미확인' : derivativesStatusLabel(provider.fundingQuality)} · 환산·경고 판단 보류`,
    rawFunding: derivativesPercent(provider.metrics?.fundingRatePercent, 4),
    normalizedFunding: fundingReady ? derivativesPercent(provider.metrics?.fundingRate8hPercent, 4) : '판단 보류',
    interval: provider.metrics?.fundingIntervalHours != null && Number.isFinite(provider.metrics.fundingIntervalHours)
      ? `${derivativesNumber(provider.metrics.fundingIntervalHours)}시간` : '정산 주기 미확인',
    risks,
    noRisk: priceOiReady && fundingReady && provider.riskSignals != null
      ? '추가 위험 경고 미관측 · 안전을 뜻하지 않아요.'
      : '일부 위험 근거 미확인 · 경고가 없다고 판단하지 않아요.',
  }
}

export const derivativesFundingHelp = '거래소가 제공한 정산 주기 근거와 정산 관측의 연속성을 확인한 경우에만 8시간 기준으로 환산해요. 보류 시 원값은 참고로 남기고 환산·Funding 경고 판단은 보류하며, 유효한 가격·OI 분석은 유지해요.\n\n정산 주기 검증 대기는 값 수집 실패와 달라요. 해당 정산 구간 전체의 주기 적용 근거가 부족하며, 현재 주기를 과거에 소급하지 않아요.\n\n다음 정산 1회만으로 해결을 보장하지 않아요. 연속 관측이 필요하며, 현재 검증 정상화와 변화·흐름 분석의 이력 충분성은 별개예요.'
