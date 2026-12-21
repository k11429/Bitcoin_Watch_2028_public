export const windowKeys = ['5m', '15m', '1h', '4h', '24h', '7d'] as const
export interface ChangeWindow {
  window: string; status: string; change: number | null; unit: '%' | '%p'; currentAt: string | null; baselineAt: string | null
}
export interface WindowProvider {
  provider: 'BINANCE_FUTURES' | 'BYBIT'; symbol: 'BTCUSDT'; source: string | null
  oi: { status: string; currentAt: string | null; quantityBtc: number | null; notionalUsdt: number | null; basis: string | null; windows: ChangeWindow[] }
  live: { status: string; currentAt: string | null; ratePercent: number | null; nextFundingAt: string | null; intervalMinutes: number | null; source: string | null; windows: ChangeWindow[] }
  settled: { status: string; intervalQuality: string; previousChangePp: number | null; truncated: boolean; observed24h: number; history7d: { at: string; ratePercent: number }[] }
}
export interface WindowsReport { version: string; asOf: string; appliedToRegime: false; providers: WindowProvider[] }
export interface WindowsState { data: WindowsReport | null; loading: boolean; error: 'AUTH' | 'ERROR' | null }
const object = (v: unknown): v is Record<string, unknown> => !!v && typeof v === 'object' && !Array.isArray(v)
const number = (v: unknown) => typeof v === 'number' && Number.isFinite(v)
const nullableNumber = (v: unknown) => v === null || number(v)
const time = (v: unknown) => typeof v === 'string' && Number.isFinite(Date.parse(v))
const nullableTime = (v: unknown) => v === null || time(v)
const nullableText = (v: unknown) => v === null || typeof v === 'string'
function windows(v: unknown, unit: string) {
  return Array.isArray(v) && v.length === 6 && v.every((w, i) => object(w) && w.window === windowKeys[i]
    && typeof w.status === 'string' && nullableNumber(w.change) && w.unit === unit && nullableTime(w.currentAt) && nullableTime(w.baselineAt)
    && (w.change === null || usable.has(w.status) && time(w.currentAt) && time(w.baselineAt)))
}
export function parseWindowsReport(v: unknown): WindowsReport {
  if (!object(v) || v.version !== 'derivatives-windows-v1' || !time(v.asOf) || v.appliedToRegime !== false
    || !Array.isArray(v.providers) || v.providers.length !== 2 || !v.providers.every((p, i) => {
      if (!object(p) || p.provider !== ['BINANCE_FUTURES', 'BYBIT'][i] || p.symbol !== 'BTCUSDT' || !nullableText(p.source)
        || !object(p.oi) || !object(p.live) || !object(p.settled)) return false
      const { oi, live, settled } = p
      return typeof oi.status === 'string' && nullableTime(oi.currentAt) && nullableNumber(oi.quantityBtc) && nullableNumber(oi.notionalUsdt)
        && nullableText(oi.basis) && windows(oi.windows, '%') && typeof live.status === 'string' && nullableTime(live.currentAt)
        && nullableNumber(live.ratePercent) && nullableTime(live.nextFundingAt) && nullableText(live.source)
        && (live.intervalMinutes === null || number(live.intervalMinutes) && Number.isInteger(live.intervalMinutes) && (live.intervalMinutes as number) > 0 && (live.intervalMinutes as number) <= 1440)
        && windows(live.windows, '%p') && typeof settled.status === 'string' && typeof settled.intervalQuality === 'string'
        && nullableNumber(settled.previousChangePp) && typeof settled.truncated === 'boolean'
        && Number.isSafeInteger(settled.observed24h) && (settled.observed24h as number) >= 0
        && Array.isArray(settled.history7d) && settled.history7d.length <= 500
        && settled.history7d.every(r => object(r) && time(r.at) && number(r.ratePercent))
    })) throw new Error('Invalid derivatives windows response')
  return v as unknown as WindowsReport
}
export const usable = new Set(['READY', 'ROUND_CHANGED', 'SAME_ROUND_UNVERIFIED'])
const labels: Record<string, string> = {
  READY: '정상', ROUND_CHANGED: '다른 정산 회차 비교', SAME_ROUND_UNVERIFIED: '같은 회차 · 주기 미확인',
  INSUFFICIENT_HISTORY: '비교 이력 부족', INSUFFICIENT_DATA: '자료 부족', WAITING: '첫 수집 대기', DISABLED: '수집 꺼짐',
  SERIES_CHANGED: '원천 기준 확인 필요', INTERVAL_CHANGED: '정산 주기 변경', INTERVAL_UNKNOWN: '회차 간 주기 미확인',
  STALE: '갱신 지연 · 이전 값', STALE_BASELINE: '과거 관측 지연', ERROR: '수집 오류 · 이전 값',
  SOURCE_ERROR: '수집 오류 · 이전 값', STORAGE_ERROR: '저장·조회 확인 필요', INVALID_VALUE: '값 확인 필요',
}
export function windowStatus(status: string) { return labels[status] ?? '확인 필요' }
export function windowNumber(value: number | null | undefined, digits = 2) {
  return value == null || !Number.isFinite(value) ? '—' : new Intl.NumberFormat('ko-KR', { minimumFractionDigits: digits, maximumFractionDigits: digits }).format(value)
}
export function signedValue(value: number | null | undefined, unit: string) {
  if (value == null || !Number.isFinite(value)) return '—'
  const digits = unit === '%p' ? 4 : 2
  const rounded = Number(value.toFixed(digits))
  // Tiny movements are not displayed as a false +0.0000.
  if (rounded === 0 && value !== 0) return `${value > 0 ? '+' : '−'}${unit === '%p' ? '0.0001' : '0.01'}${unit} 미만`
  return `${rounded > 0 ? '+' : ''}${windowNumber(rounded, digits)}${unit}`
}
export function changeText(row: ChangeWindow) { return usable.has(row.status) ? signedValue(row.change, row.unit) : '—' }
export function windowTime(value: string | null | undefined) {
  return !value || !Number.isFinite(Date.parse(value)) ? '미확인' : new Intl.DateTimeFormat('ko-KR', {
    timeZone: 'Asia/Seoul', month: '2-digit', day: '2-digit', hour: '2-digit', minute: '2-digit', second: '2-digit', hour12: false,
  }).format(new Date(value))
}
export function windowHelp(row: ChangeWindow) {
  const explanation = row.unit === '%' ? 'OI는 BTC 수량의 양끝값을 비교해요. (현재 ÷ 과거 − 1) × 100이며, 가격 상승에 따른 명목금액 증가는 포함하지 않아요.'
    : '정산 전 요율의 차이예요. 0.01% → 0.02%는 +0.01%p예요. 실제 지급한 Funding이나 기간 누적 수익률은 아니에요.'
  return `${explanation}\n\n${windowStatus(row.status)} · 기준 ${windowTime(row.currentAt)} → 비교 ${windowTime(row.baselineAt)} (KST).\n\n${row.unit === '%p' ? '예상치 기준점은 목표 시각 이전 2분 이내 관측만 사용해요. 다른 회차라면 서로 다른 정산 대상의 요율을 비교한 것이며 같은 회차 내 상승·하락 추세가 아니에요.' : '정확히 해당 구간 전의 5분 관측이 없으면 비교를 보류해요.'} 양끝 사이의 연속 추세나 데이터 공백 여부를 판단하는 표는 아니에요.`
}
type Fetcher = (input: string, init?: RequestInit) => Promise<Pick<Response, 'ok' | 'status' | 'json'>>
export function createWindowsLoader(fetcher: Fetcher, publish: (state: WindowsState) => void) {
  let id = 0, disposed = false
  let active: AbortController | undefined
  return {
    async load() {
      if (disposed) return
      const own = ++id
      active?.abort(); const controller = new AbortController(); active = controller
      publish({ data: null, loading: true, error: null })
      const timeout = setTimeout(() => controller.abort(), 15000)
      let result: WindowsState
      try {
        const response = await fetcher('/api/v1/market/derivatives/windows', { credentials: 'same-origin', signal: controller.signal })
        if (response.status === 401) result = { data: null, loading: false, error: 'AUTH' }
        else if (!response.ok) throw new Error('Request failed')
        else result = { data: parseWindowsReport(await response.json()), loading: false, error: null }
      } catch { result = { data: null, loading: false, error: 'ERROR' } }
      finally { clearTimeout(timeout) }
      if (!disposed && own === id) publish(result)
    },
    dispose() { disposed = true; id++; active?.abort() },
  }
}
