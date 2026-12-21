import type { PublicationSummary } from './publicationHistory'
import { regimeCycle, regimeDirection, regimeRisk } from './regime.ts'
import { derivativesStateLabel, derivativesStatusLabel } from './derivatives.ts'
import { publicationTime } from './publicationHistory.ts'

export interface MarketChangeZone {
  type: string | null; lower: number | null; upper: number | null; quoteUnit: string | null
  firstOccurredAt: string | null; confirmedAt: string | null; invalidatedAt: string | null; expiredAt: string | null
}

export interface MarketChange {
  id: string; kind: 'STATE' | 'QUALITY' | 'WARNING_ADDED' | 'WARNING_ENDED' | 'ZONE_NEW' | 'ZONE_STATE' | 'ZONE_HISTORY' | 'CONFIGURATION'
  key: string; title: string; before: string | null; after: string | null
  publicationId: string; evaluatedAt: string; occurredAt: string | null; historical: boolean
  zone?: MarketChangeZone | null
}
export interface MarketUpdatesFeed {
  schemaVersion: 'market-updates-v1'; status: 'WAITING' | 'BASELINE_REQUIRED' | 'READY' | 'BASELINE_UNAVAILABLE'
  market: string; baseline: PublicationSummary | null; latest: PublicationSummary | null; through: PublicationSummary | null
  comparedPublications: number; hasMore: boolean; changes: MarketChange[]; notes: string[]
}
export type UpdatesError = 'AUTH' | 'FORBIDDEN' | 'UNSUPPORTED' | 'ERROR' | 'STALE_TARGET' | 'UNCERTAIN' | null
export interface MarketUpdatesState {
  feed: MarketUpdatesFeed | null; pendingFeed: MarketUpdatesFeed | null; loading: boolean; error: UpdatesError
  acknowledging: boolean; acknowledgementError: UpdatesError; acknowledgedTarget: string | null; notice: string
}
type Fetcher = (input: string, init?: RequestInit) => Promise<Pick<Response, 'ok' | 'status' | 'json'>>
const initialState = (): MarketUpdatesState => ({ feed: null, pendingFeed: null, loading: false, error: null,
  acknowledging: false, acknowledgementError: null, acknowledgedTarget: null, notice: '' })
const object = (value: unknown): value is Record<string, unknown> => value !== null && typeof value === 'object' && !Array.isArray(value)
const textOrNull = (value: unknown): value is string | null => value === null || typeof value === 'string'
const timestamp = (value: unknown): value is string => typeof value === 'string' && Number.isFinite(Date.parse(value))
function summary(value: unknown): value is PublicationSummary {
  return object(value) && ['id', 'summary', 'quality', 'ruleVersion', 'market', 'schemaVersion'].every(key => typeof value[key] === 'string')
    && !!value.id && timestamp(value.evaluatedAt) && timestamp(value.publishedAt)
}
const changeKinds = ['STATE', 'QUALITY', 'WARNING_ADDED', 'WARNING_ENDED', 'ZONE_NEW', 'ZONE_STATE', 'ZONE_HISTORY', 'CONFIGURATION']
function validZone(value: unknown, evaluatedAt: string): boolean {
  if (value === undefined || value === null) return true // Older servers/publications have no display details.
  if (!object(value) || !textOrNull(value.type) || !textOrNull(value.quoteUnit)) return false
  if (!(value.lower === null && value.upper === null) && !(typeof value.lower === 'number' && typeof value.upper === 'number'
    && Number.isFinite(value.lower) && Number.isFinite(value.upper) && value.lower > 0 && value.lower <= value.upper)) return false
  if (![value.firstOccurredAt, value.confirmedAt, value.invalidatedAt, value.expiredAt].every(v => v === null || timestamp(v) && Date.parse(v) <= Date.parse(evaluatedAt))) return false
  return [value.confirmedAt, value.invalidatedAt, value.expiredAt].every(v => v === null || timestamp(value.firstOccurredAt) && Date.parse(String(v)) >= Date.parse(value.firstOccurredAt))
}
function parseFeed(value: unknown): MarketUpdatesFeed | null {
  if (!object(value) || value.schemaVersion !== 'market-updates-v1'
    || !['WAITING', 'BASELINE_REQUIRED', 'READY', 'BASELINE_UNAVAILABLE'].includes(String(value.status))
    || typeof value.market !== 'string' || ![value.baseline, value.latest, value.through].every(v => v === null || summary(v))
    || !Number.isSafeInteger(value.comparedPublications) || Number(value.comparedPublications) < 0
    || typeof value.hasMore !== 'boolean' || !Array.isArray(value.changes) || !Array.isArray(value.notes)
    || !value.notes.every(note => typeof note === 'string')) return null
  const ids = new Map<string, string>(), changes: MarketChange[] = []
  for (const change of value.changes) {
    if (!object(change) || !['id', 'kind', 'key', 'title', 'publicationId'].every(key => typeof change[key] === 'string')
      || !change.id || !changeKinds.includes(String(change.kind)) || !textOrNull(change.before) || !textOrNull(change.after)
      || !timestamp(change.evaluatedAt) || !(change.occurredAt === null || timestamp(change.occurredAt))
      || typeof change.historical !== 'boolean' || !validZone(change.zone, change.evaluatedAt as string)) return null
    const signature = JSON.stringify(change)
    if (ids.has(String(change.id))) { if (ids.get(String(change.id)) !== signature) return null; continue }
    ids.set(String(change.id), signature); changes.push(change as unknown as MarketChange)
  }
  if (value.status === 'READY' && (!summary(value.baseline) || !summary(value.through))) return null
  if (value.status === 'BASELINE_REQUIRED' && !summary(value.latest)) return null
  return { ...value, changes } as unknown as MarketUpdatesFeed
}

export function marketUpdatesTarget(feed: MarketUpdatesFeed | null): PublicationSummary | null {
  if (feed?.status === 'BASELINE_REQUIRED' || feed?.status === 'BASELINE_UNAVAILABLE') return feed.latest
  if (feed?.status === 'READY' && feed.through?.id !== feed.baseline?.id) return feed.through
  return null
}
export function marketUpdatesErrorText(error: UpdatesError): string {
  return ({ AUTH: '로그인 세션이 만료되었어요. 다시 로그인해 주세요.',
    FORBIDDEN: '접근 권한이나 보안 토큰을 확인하지 못했어요. 새로 확인 후 다시 시도해 주세요.',
    UNSUPPORTED: '현재 화면에서 읽을 수 없는 변화 형식이에요. 확인 위치는 옮기지 않아요.',
    ERROR: '변화 기록을 가져오지 못했어요. 이전에 표시된 기록과 확인 위치는 그대로예요.',
    STALE_TARGET: '표시한 기록을 확인 기준으로 저장할 수 없어요. 목록을 새로 확인해 주세요.',
    UNCERTAIN: '확인 요청의 반영 여부를 알 수 없어요. 자동으로 다시 보내지 않으니 목록 새로 확인으로 저장된 기준을 확인해 주세요.',
  } as const)[error ?? 'ERROR']
}
export function marketChangeLabel(change: MarketChange): string {
  if (change.kind === 'ZONE_STATE' && change.historical) return '과거 사건 상태 변경'
  if (change.historical || change.kind === 'ZONE_HISTORY') return '과거 사건 추가 확인'
  return ({ STATE: '상태 변화', QUALITY: '자료 품질 변화', WARNING_ADDED: '경고 추가',
    WARNING_ENDED: '경고 미관측 전환', ZONE_NEW: 'Zone 사건 확인', ZONE_STATE: 'Zone 추적 상태 변화',
    CONFIGURATION: '분석 규칙·설정 변경' } as Record<string, string>)[change.kind] ?? '변화 확인'
}

export function marketChangeTitle(change: MarketChange): string {
  if (!change.kind.startsWith('ZONE_') || !change.zone) return change.title
  const zone = change.zone
  if (zone.lower === null || zone.upper === null) return `${change.title} · 가격대 미기록`
  const price = (n: number) => new Intl.NumberFormat('ko-KR', n < .000001
    ? { notation: 'scientific', maximumSignificantDigits: 5 }
    : { minimumFractionDigits: 2, maximumFractionDigits: n < 1 ? 8 : 2 }).format(n)
  return `${change.title} · ${price(zone.lower)} ~ ${price(zone.upper)} ${zone.quoteUnit ?? '(단위 미기록)'}`
}

export function marketChangeTimes(change: MarketChange): { label: string; value: string }[] {
  const zone = change.kind.startsWith('ZONE_') ? change.zone : null
  if (!zone) return change.occurredAt ? [{ label: '변경 시각', value: publicationTime(change.occurredAt) }] : []
  const rows = [
    { label: zone.type === 'SUPPORT' ? '최초 이탈 시각' : zone.type === 'RESISTANCE' ? '최초 돌파 시각' : '최초 발생 시각', value: publicationTime(zone.firstOccurredAt) },
    { label: '추가 확인 시각', value: zone.confirmedAt ? publicationTime(zone.confirmedAt) : '미기록' },
  ]
  if (zone.invalidatedAt) rows.push({ label: '경계 안쪽 복귀 시각', value: publicationTime(zone.invalidatedAt) })
  if (zone.expiredAt) rows.push({ label: '추적 종료 시각', value: publicationTime(zone.expiredAt) })
  return rows
}

const directionStates = ['STRONG_UPTREND', 'UPTREND', 'SIDEWAYS', 'DOWNTREND', 'STRONG_DOWNTREND', 'INSUFFICIENT_DATA']
const riskStates = ['HIGH', 'CAUTION', 'NO_ELEVATED_FLAG', 'PARTIAL_UNKNOWN', 'UNKNOWN']
const cycleStates = ['BELOW_REALIZED_VALUE', 'VALUATION_GAP_HIGH', 'MVRV_1_TO_3', 'UNKNOWN']
const qualityStates = ['READY', 'PARTIAL', 'ERROR', 'STALE', 'WAITING', 'DISABLED', 'INSUFFICIENT_DATA', 'GAPPED',
  'DUPLICATE', 'INSUFFICIENT_HISTORY', 'UNVERIFIED', 'METADATA_UNAVAILABLE', 'METADATA_STALE', 'FUTURE_METADATA',
  'UNVERIFIED_INTERVAL', 'GAPPED_SETTLEMENTS', 'INVALID_HISTORY', 'STALE_SETTLEMENT']
const derivativeStates = ['LONG_CROWDING', 'SHORT_CROWDING', 'DELEVERAGING', 'BUILDUP_UP', 'BUILDUP_DOWN',
  'POSITIVE_FUNDING_EXTREME', 'NEGATIVE_FUNDING_EXTREME', 'NO_STRONG_PATTERN', 'MIXED', 'INSUFFICIENT_DATA']
export function marketChangeValue(change: MarketChange, value: string | null, side: 'before' | 'after'): string {
  if (value === null) return side === 'before' ? '이전 기록 없음' : '이후 기록 없음'
  if (change.key === 'regime.direction' && directionStates.includes(value)) return regimeDirection(value)
  if (change.key === 'regime.risk' && riskStates.includes(value)) return regimeRisk(value)
  if (change.kind === 'STATE' && change.key.startsWith('warning.') && change.key.endsWith('.severity')
    && riskStates.includes(value)) return regimeRisk(value)
  if (change.key === 'regime.cycle' && cycleStates.includes(value)) return regimeCycle(value)
  if (change.key.endsWith('.priceOiState') && derivativeStates.includes(value)) return derivativesStateLabel(value)
  if (change.kind === 'QUALITY' && qualityStates.includes(value)) return derivativesStatusLabel(value)
  if (change.kind.startsWith('ZONE_')) {
    const [state, quality] = value.split(' · ')
    const labels: Record<string, string> = { BREAK: '첫 마감 확인', CONFIRMED: '2개 캔들 연속 확인',
      INVALIDATED: '경계 안쪽 복귀', EXPIRED: '추적 범위 종료' }
    if (state && Object.hasOwn(labels, state) && quality) return `${labels[state]} · ${qualityStates.includes(quality) ? derivativesStatusLabel(quality) : quality}`
  }
  if (change.kind === 'WARNING_ADDED' || change.kind === 'WARNING_ENDED') {
    const [code, severity] = value.split(' · ')
    if (code && derivativeStates.includes(code) && severity && riskStates.includes(severity))
      return `${derivativesStateLabel(code)} · ${regimeRisk(severity)}`
  }
  if (/^[A-Z][A-Z0-9_]*$/.test(value) && change.kind !== 'CONFIGURATION') return `상태 확인 필요 (${value})`
  return value
}

/** Polling is read-only. Keep the displayed batch stable until an explicit refresh or acknowledgement. */
export function createMarketUpdates(accountId: number, fetcher: Fetcher, changed: (state: MarketUpdatesState) => void,
  expired: () => void = () => {}) {
  if (!Number.isSafeInteger(accountId) || accountId <= 0) throw Error('A valid updates account is required')
  // Capture the account that owns this mounted view, independently of later shared-cookie changes.
  const accountHeader = { 'X-Market-Updates-Account': String(accountId) }
  let state = initialState(), active = true, generation = 0
  let readController: AbortController | undefined, acknowledgementController: AbortController | undefined
  const emit = (patch: Partial<MarketUpdatesState>) => { state = { ...state, ...patch }; changed(state) }
  const valid = (ticket: number) => active && ticket === generation
  function clearAuth() {
    generation++; readController?.abort(); acknowledgementController?.abort()
    emit({ ...initialState(), error: 'AUTH' }); expired()
  }
  async function load(mode: 'refresh' | 'poll' = 'refresh') {
    if (!active || state.loading || state.acknowledging || state.error === 'AUTH') return
    const ticket = generation
    readController = new AbortController()
    emit({ loading: true, error: null })
    try {
      const response = await fetcher('/api/v1/market/updates', {
        method: 'GET', credentials: 'same-origin', headers: accountHeader, signal: readController.signal,
      })
      if (!valid(ticket)) return
      if (response.status === 401) { clearAuth(); return }
      if (response.status === 409) {
        const error: unknown = await response.json()
        if (!valid(ticket)) return
        if (object(error) && error.code === 'MARKET_UPDATES_ACCOUNT_CHANGED') { clearAuth(); return }
      }
      if (response.status === 403) { emit({ feed: null, pendingFeed: null, loading: false, error: 'FORBIDDEN' }); return }
      if (!response.ok) throw Error('Updates unavailable')
      const value: unknown = await response.json()
      if (!valid(ticket)) return
      const feed = parseFeed(value)
      if (!feed) { emit({ loading: false, error: object(value) && value.schemaVersion !== 'market-updates-v1' ? 'UNSUPPORTED' : 'ERROR' }); return }
      if (mode === 'poll' && state.feed) {
        emit({ loading: false, pendingFeed: JSON.stringify(state.feed) === JSON.stringify(feed) ? null : feed })
      } else emit({ feed, pendingFeed: null, loading: false, error: null })
    } catch { if (valid(ticket)) emit({ loading: false, error: 'ERROR' }) }
  }
  async function acknowledge(publicationId: string) {
    if (!active || state.acknowledging || state.loading || state.error || !publicationId
      || marketUpdatesTarget(state.feed)?.id !== publicationId || state.acknowledgedTarget === publicationId) return
    const ticket = ++generation
    readController?.abort()
    acknowledgementController = new AbortController()
    const signal = acknowledgementController.signal
    emit({ acknowledging: true, acknowledgementError: null, notice: '' })
    let sent = false
    try {
      const csrfResponse = await fetcher('/api/v1/auth/csrf', { credentials: 'same-origin', signal })
      if (!valid(ticket)) return
      if (csrfResponse.status === 401) { clearAuth(); return }
      if (!csrfResponse.ok) { emit({ acknowledging: false, acknowledgementError: csrfResponse.status === 403 ? 'FORBIDDEN' : 'ERROR' }); return }
      const csrf: unknown = await csrfResponse.json()
      if (!valid(ticket)) return
      if (!object(csrf) || typeof csrf.headerName !== 'string' || !/^[!#$%&'*+.^_`|~\w-]+$/.test(csrf.headerName)
        || typeof csrf.token !== 'string' || !csrf.token || /[\r\n]/.test(csrf.token)) {
        emit({ acknowledging: false, acknowledgementError: 'FORBIDDEN' }); return
      }
      sent = true
      const response = await fetcher('/api/v1/market/updates/acknowledgement', {
        method: 'POST', credentials: 'same-origin', headers: { 'Content-Type': 'application/json', [csrf.headerName]: csrf.token, ...accountHeader },
        body: JSON.stringify({ publicationId }), signal,
      })
      if (!valid(ticket)) return
      if (response.status === 401) { clearAuth(); return }
      if (response.status === 409) {
        const error: unknown = await response.json()
        if (!valid(ticket)) return
        if (object(error) && error.code === 'MARKET_UPDATES_ACCOUNT_CHANGED') { clearAuth(); return }
      }
      if (!response.ok) { emit({ acknowledging: false, acknowledgementError: response.status === 403 ? 'FORBIDDEN'
        : response.status >= 500 ? 'UNCERTAIN' : 'STALE_TARGET' }); return }
      const result: unknown = await response.json()
      if (!valid(ticket)) return
      if (!object(result) || typeof result.publicationId !== 'string' || !result.publicationId
        || !timestamp(result.acknowledgedAt) || typeof result.advanced !== 'boolean'
        || result.advanced && result.publicationId !== publicationId) throw Error('Unverified acknowledgement')
      emit({ acknowledging: false, acknowledgedTarget: publicationId, acknowledgementError: null,
        notice: result.advanced ? '화면에 표시한 기록까지 확인했어요.' : '이미 확인된 기준을 유지했어요. 더 최근 기준을 과거로 되돌리지 않아요.' })
      await load('refresh')
    } catch { if (valid(ticket)) emit({ acknowledging: false, acknowledgementError: sent ? 'UNCERTAIN' : 'ERROR' }) }
  }
  return {
    state: () => state, load, acknowledge,
    dispose() { active = false; generation++; readController?.abort(); acknowledgementController?.abort(); state = initialState() },
  }
}
