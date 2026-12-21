import { onMounted, onUnmounted, ref } from 'vue'
import { explanationId } from './assistant.ts'
import { validSignalExplanation, type SignalExplanation } from './signalExplanation.ts'

export interface WatchMarket { provider: 'BINANCE_SPOT' | 'UPBIT'; symbol: string; asset: string; quote: string; name: string }
export interface Comparison { days: number; status: string; from: string | null; through: string | null; assetReturnPercent: number | null; btcReturnPercent: number | null; relativePercent: number | null }
export interface WatchRow {
  market: WatchMarket; status: string; refreshing: boolean; retryAt: string; listingCheckedAt: string | null; historyFetchedAt: string | null
  quote: { price: number; changePercent: number; changeBasis: string; eventAt: string; receivedAt: string; quoteVolume24h?: number | null } | null
  sevenDays: Comparison; thirtyDays: Comparison
}
export interface WatchFeed { accountId: number; limit: number; catalog: WatchMarket[]; items: WatchRow[] }
export interface SignalResult {
  ruleVersion: string; mode: string; market: string; timeframe: string; asOf: string; inputHash: string; regimeSnapshotId: string
  state: string; score: number | null; technicalSubtotal: number | null; quality: string; regimeCoveragePercent: number; regimeRisk: string
  candleThrough: string | null; candleCount: number; evidence: { id: string; label: string; points: number; maximum: number; detail: string }[]
  limitations: string[]; notes: string[]; explanation?: SignalExplanation | null
}
const record = (v: unknown): v is Record<string, unknown> => !!v && typeof v === 'object' && !Array.isArray(v)
const number = (v: unknown): v is number => typeof v === 'number' && Number.isFinite(v)
const time = (v: unknown) => typeof v === 'string' && Number.isFinite(Date.parse(v))
const optionalTime = (v: unknown) => v === null || time(v)
const optionalNumber = (v: unknown) => v === null || number(v)
const strings = (v: unknown) => Array.isArray(v) && v.every(t => typeof t === 'string')
const score = (v: unknown) => v === null || (number(v) && Number.isInteger(v) && v >= 0 && v <= 100)
export const marketKey = (m: WatchMarket) => `${m.provider}:${m.symbol}`
function market(v: unknown): v is WatchMarket {
  if (!record(v) || typeof v.asset !== 'string' || !/^[A-Z0-9]{1,20}$/.test(v.asset) || typeof v.name !== 'string' || v.name.length > 100) return false
  return (v.provider === 'BINANCE_SPOT' && v.quote === 'USDT' && v.symbol === `${v.asset}USDT`)
    || (v.provider === 'UPBIT' && v.quote === 'KRW' && v.symbol === `KRW-${v.asset}`)
}
function comparison(v: unknown, days: number): boolean {
  return record(v) && v.days === days && typeof v.status === 'string' && optionalTime(v.from) && optionalTime(v.through)
    && [v.assetReturnPercent, v.btcReturnPercent, v.relativePercent].every(optionalNumber)
    && (v.status !== 'READY' || ([v.assetReturnPercent, v.btcReturnPercent, v.relativePercent].every(number) && time(v.from) && time(v.through)))
}
export function parseWatchFeed(v: unknown, accountId: number): WatchFeed {
  if (!record(v) || v.accountId !== accountId || v.limit !== 10 || !Array.isArray(v.catalog) || !v.catalog.every(market)
    || !Array.isArray(v.items) || v.items.length > 10 || !v.items.every(row => record(row) && market(row.market)
      && ['READY', 'LOADING', 'STALE', 'NOT_LISTED', 'DISABLED', 'SOURCE_UNAVAILABLE'].includes(String(row.status))
      && typeof row.refreshing === 'boolean' && time(row.retryAt) && optionalTime(row.listingCheckedAt) && optionalTime(row.historyFetchedAt)
      && (row.quote === null || (record(row.quote) && number(row.quote.price) && row.quote.price > 0 && number(row.quote.changePercent)
        && ['UTC_PREVIOUS_CLOSE', 'ROLLING_24H'].includes(String(row.quote.changeBasis)) && time(row.quote.eventAt) && time(row.quote.receivedAt)))
      && comparison(row.sevenDays, 7) && comparison(row.thirtyDays, 30))) throw new Error('INVALID_RESPONSE')
  const feed = v as unknown as WatchFeed
  if (new Set(feed.items.map(r => marketKey(r.market))).size !== feed.items.length) throw new Error('INVALID_RESPONSE')
  return feed
}
export function parseSignal(v: unknown, target = 'BINANCE_SPOT:BTCUSDT', version = 'btc-signal-preview-v0.1'): SignalResult {
  if (!record(v) || v.ruleVersion !== version || v.mode !== 'RESEARCH_PREVIEW' || v.market !== target || v.timeframe !== '4h'
    || !time(v.asOf) || !optionalTime(v.candleThrough) || !score(v.score) || !score(v.technicalSubtotal)
    || !['HELD', 'INTEREST', 'WATCH', 'RISK'].includes(String(v.state)) || typeof v.quality !== 'string' || typeof v.regimeRisk !== 'string'
    || !number(v.regimeCoveragePercent) || v.regimeCoveragePercent < 0 || v.regimeCoveragePercent > 100 || !number(v.candleCount)
    || typeof v.inputHash !== 'string' || typeof v.regimeSnapshotId !== 'string' || !strings(v.notes) || !strings(v.limitations)
    || !Array.isArray(v.evidence) || !v.evidence.every(e => record(e) && typeof e.id === 'string' && typeof e.label === 'string'
      && typeof e.detail === 'string' && number(e.points) && number(e.maximum) && e.points >= 0 && e.points <= e.maximum)
    || (v.state === 'HELD' ? v.score !== null : v.score === null)) throw new Error('INVALID_RESPONSE')
  if (v.explanation !== undefined && v.explanation !== null && !validSignalExplanation(v.explanation, v as unknown as SignalResult)) throw new Error('INVALID_RESPONSE')
  return v as unknown as SignalResult
}

export interface MarketSearchResult { provider: string; query: string; checkedAt: string; markets: WatchMarket[]; cautionSymbols: string[]; total: number; nextOffset: number | null }
export function parseMarketSearch(v: unknown, provider: string, query: string): MarketSearchResult {
  if (!record(v) || v.provider !== provider || v.query !== query.trim() || !time(v.checkedAt) || !Array.isArray(v.markets)
    || v.markets.length > 50 || !v.markets.every(m => market(m) && m.provider === provider) || !strings(v.cautionSymbols)
    || !number(v.total) || !Number.isInteger(v.total) || v.total < 0
    || !(v.nextOffset === null || (number(v.nextOffset) && Number.isInteger(v.nextOffset) && v.nextOffset > 0 && v.nextOffset < v.total))) throw new Error('INVALID_RESPONSE')
  const result = v as unknown as MarketSearchResult
  if (new Set(result.markets.map(marketKey)).size !== result.markets.length) throw new Error('INVALID_RESPONSE')
  return result
}
export interface SpotSignalView { market: WatchMarket; status: string; refreshing: boolean; fetchedAt: string | null; retryAt: string; candleCount: number; result: SignalResult }
export function parseAltSignal(v: unknown, accountId: number, target: WatchMarket): SpotSignalView {
  if (!record(v) || v.accountId !== accountId || !record(v.analysis)) throw new Error('INVALID_RESPONSE')
  const a = v.analysis
  if (!market(a.market) || marketKey(a.market) !== marketKey(target) || !['READY', 'LOADING', 'STALE', 'NOT_LISTED', 'DISABLED', 'SOURCE_UNAVAILABLE', 'BUSY'].includes(String(a.status))
    || typeof a.refreshing !== 'boolean' || !optionalTime(a.fetchedAt) || !time(a.retryAt) || !number(a.candleCount) || !Number.isInteger(a.candleCount) || a.candleCount < 0 || a.candleCount > 200) throw new Error('INVALID_RESPONSE')
  parseSignal(a.result, marketKey(target), 'spot-signal-preview-v0.2')
  return a as unknown as SpotSignalView
}

/** Per-component lifetime, abort/sequence protection and explicit cross-tab account assertion for private data. */
export function useWorkspaceFeed<T>(url: string, parse: (v: unknown) => T, expired: () => void, accountId?: number) {
  const explanationContextId = ref<string | null>(null)
  const data = ref<T | null>(null), loading = ref(false), saving = ref(false), error = ref(''), notice = ref('')
  const now = ref(Date.now())
  let disposed = false, sequence = 0, read: AbortController | undefined, write: AbortController | undefined
  let poll: ReturnType<typeof setInterval>, age: ReturnType<typeof setInterval>
  const headers = (): Record<string, string> => accountId === undefined ? {} : { 'X-Watchlist-Account': String(accountId) }
  function check(response: Response) {
    if (response.status === 401 || (accountId !== undefined && response.status === 409)) {
      data.value = null; expired(); throw new Error('로그인 상태가 바뀌었어요. 다시 로그인해 주세요.')
    }
    if (response.status === 404) { if (url.includes('/watchlist/signal')) data.value = null; throw new Error(url.includes('/watchlist/signal') ? '관심목록에서 삭제됐거나 분석 대상이 없어요. 종목 목록을 새로고침해 주세요.' : '이 기능의 백엔드가 아직 적용되지 않았어요.') }
    if (response.status === 422) throw new Error('관심 시장은 최대 10개예요. 다른 종목을 삭제한 후 등록해 주세요.')
    if (response.status === 403) throw new Error('보안 토큰이나 권한을 확인하지 못했어요. 다시 시도해 주세요.')
    if (!response.ok) throw new Error('요청을 완료하지 못했어요. 잠시 후 다시 시도해 주세요.')
  }
  async function load() {
    if (disposed || loading.value || saving.value) return
    const id = ++sequence; read = new AbortController(); loading.value = true; error.value = ''
    const timeout = setTimeout(() => read?.abort(), 15_000)
    try {
      const response = await fetch(url, { headers: headers(), signal: read.signal, cache: 'no-store' })
      if (disposed || id !== sequence) return
      check(response)
      const value = parse(await response.json())
      if (!disposed && id === sequence) { data.value = value as typeof data.value; explanationContextId.value = explanationId(response); now.value = Date.now() }
    } catch (e) {
      if (!disposed && id === sequence) { explanationContextId.value = null; error.value = e instanceof Error && e.name !== 'AbortError' ? e.message : '조회 시간이 초과됐어요. 다시 시도해 주세요.'; if (accountId === undefined) data.value = null }
    } finally { clearTimeout(timeout); if (!disposed && id === sequence) loading.value = false }
  }
  async function change(method: 'POST' | 'DELETE', market: WatchMarket) {
    if (disposed || saving.value) return
    ++sequence; read?.abort(); loading.value = false; saving.value = true; error.value = ''; notice.value = ''
    write = new AbortController()
    const timeout = setTimeout(() => write?.abort(), 15_000)
    try {
      const tokenResponse = await fetch('/api/v1/auth/csrf', { signal: write.signal, cache: 'no-store' }); if (disposed) return
      check(tokenResponse)
      const token = await tokenResponse.json() as { headerName: string; token: string }
      if (disposed) return
      if (typeof token.headerName !== 'string' || typeof token.token !== 'string') throw new Error('보안 토큰 응답을 확인할 수 없어요.')
      const response = await fetch(url, { method, headers: { ...headers(), 'Content-Type': 'application/json', [token.headerName]: token.token },
        signal: write.signal, body: JSON.stringify({ provider: market.provider, symbol: market.symbol }) })
      if (disposed) return
      check(response); notice.value = method === 'POST' ? '관심종목에 등록했어요.' : '관심종목에서 삭제했어요.'
    } catch (e) {
      if (!disposed) notice.value = `저장 결과를 확인하지 못했어요. 목록을 다시 조회해 주세요. ${e instanceof Error && e.name !== 'AbortError' ? e.message : ''}`
    } finally {
      clearTimeout(timeout)
      if (!disposed) { saving.value = false; await load() }
    }
  }
  const resume = () => { now.value = Date.now(); if (!document.hidden) void load() }
  onMounted(() => {
    void load()
    poll = setInterval(() => { if (!document.hidden) void load() }, accountId === undefined ? 60_000 : 15_000)
    age = setInterval(() => { now.value = Date.now() }, 5_000)
    document.addEventListener('visibilitychange', resume); window.addEventListener('online', resume)
  })
  onUnmounted(() => { disposed = true; ++sequence; read?.abort(); write?.abort(); clearInterval(poll); clearInterval(age)
    document.removeEventListener('visibilitychange', resume); window.removeEventListener('online', resume) })
  return { data, loading, saving, error, notice, now, load, change, explanationContextId }
}
export function percent(value: number | null | undefined): string {
  return value == null || !Number.isFinite(value) ? '—' : new Intl.NumberFormat('ko-KR', { maximumFractionDigits: 2, minimumFractionDigits: 2, signDisplay: 'exceptZero' }).format(value) + '%'
}
export function timestamp(value: string | null | undefined): string {
  return !value || !Number.isFinite(Date.parse(value)) ? '—' : new Intl.DateTimeFormat('ko-KR', { timeZone: 'Asia/Seoul', month: '2-digit', day: '2-digit', hour: '2-digit', minute: '2-digit' }).format(new Date(value)) + ' KST'
}
export function rowReady(row: WatchRow, now: number): boolean {
  return row.status === 'READY' && row.quote !== null && Date.parse(row.quote.eventAt) <= now + 5000
    && now - Date.parse(row.quote.eventAt) < 120_000 && now - Date.parse(row.quote.receivedAt) < 120_000
}
