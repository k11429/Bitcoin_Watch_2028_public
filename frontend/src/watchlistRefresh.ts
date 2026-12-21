import { parseWatchFeed, parseAltSignal, type WatchMarket } from './researchWorkspace.ts'
import { parseTimingFeed, type TimingFeed } from './timing.ts'

export type RefreshPhase = 'queued' | 'running' | 'ready' | 'held' | 'failed' | 'waiting' | 'cancelled'
export interface RefreshStep { phase: RefreshPhase; message: string; fetchedAt: string | null; notes: string[] }
export interface RefreshRow { market: WatchMarket; rules: RefreshStep; signal: RefreshStep }
export interface RefreshRun { running: boolean; startedAt: string | null; finishedAt: string | null; rows: RefreshRow[]; error: string; nextAllowedAt: number }
const step = (): RefreshStep => ({ phase: 'queued', message: '대기', fetchedAt: null, notes: [] })
export const refreshInitial = (): RefreshRun => ({ running: false, startedAt: null, finishedAt: null, rows: [], error: '', nextAllowedAt: 0 })
export const refreshTerminal = (s: RefreshStep) => !['queued', 'running'].includes(s.phase)
export function refreshSummary(run: RefreshRun) {
  const category = (r: RefreshRow): RefreshPhase => {
    const phases = [r.rules.phase, r.signal.phase]
    if (phases.includes('cancelled')) return 'cancelled'
    if (!refreshTerminal(r.rules) || !refreshTerminal(r.signal)) return 'running'
    return phases.includes('failed') ? 'failed' : phases.includes('waiting') ? 'waiting' : phases.includes('held') ? 'held' : 'ready'
  }
  const categories = run.rows.map(category)
  return {
    total: run.rows.length,
    done: categories.filter(c => !['running', 'cancelled'].includes(c)).length,
    held: categories.filter(c => c === 'held').length,
    failed: categories.filter(c => c === 'failed').length,
    waiting: categories.filter(c => c === 'waiting').length,
    cancelled: categories.filter(c => c === 'cancelled').length,
  }
}
const sourceMessages: Record<string, string> = {
  DISABLED: '수집 비활성', NOT_LISTED: '거래 지원 미확인', CAUTION: '거래 유의 종목',
  SOURCE_UNAVAILABLE: '원천 조회 실패', STALE: '자료 지연 · 재요청 대기', BUSY: '수집 대기열 혼잡', LOADING: '자료 준비 대기',
}
function sourceStep(status: string, fetchedAt: string | null, retryAt: string | null): RefreshStep {
  return { phase: status === 'SOURCE_UNAVAILABLE' ? 'failed' : ['STALE', 'BUSY', 'LOADING'].includes(status) ? 'waiting' : 'held',
    message: sourceMessages[status] ?? '자료 상태 확인 필요', fetchedAt, notes: retryAt ? [`재요청 기준 시각: ${retryAt}`] : [] }
}
export function ruleRefreshResult(feed: TimingFeed): RefreshStep {
  const source = feed.source
  if (source && source.status !== 'READY') return sourceStep(source.status, source.fetchedAt, source.retryAt)
  const held = feed.periods.some(p => p.quality === 'HELD') || feed.trendState.timeframes.some(p => p.score === null)
    || !feed.rangePeriods || feed.rangePeriods.some(p => p.quality === 'HELD')
  const notes: string[] = []
  if (source) {
    for (const tf of ['4h', '1d', '1w']) {
      const n = source.candleCounts[tf]!
      if (n < 201) notes.push(`${tf === '4h' ? '4시간' : tf === '1d' ? '일간' : '주간'} 이력 ${n}개 · 추세 200개 / 시점 201개 필요. 횡보장 반등은 별도 62봉 조건이에요.`)
    }
  } else notes.push('BTC는 기존 상시 수집 자료를 조회했어요. 이 버튼으로 BTC 원천 수집을 강제하지 않아요.')
  if (held) notes.push('수집 상태와 계산 가능 여부는 달라요. 봉 누락·기간별 조건 등 정확한 보류 근거는 종목 분석에서 확인해 주세요.')
  if (!feed.rangePeriods) notes.push('횡보장 반등 응답이 없어 세 규칙 전체 확인으로 표시하지 않아요.')
  return { phase: held ? 'held' : 'ready', message: held ? '자료 확인 · 일부 규칙 판단 보류' : '최신 자료 확인', fetchedAt: source?.fetchedAt ?? null, notes }
}
class SessionChanged extends Error {}
class MarketRemoved extends Error {}
class RequestLimited extends Error {
  readonly until: number
  constructor(until: number) { super('요청 제한으로 일괄 확인을 멈췄어요. 표시된 대기 시간 후 다시 시도해 주세요.'); this.until = until }
}
const abortError = () => new DOMException('중단됨', 'AbortError')
const failureMessage = (error: unknown, timeout: string) => error instanceof Error && error.name !== 'AbortError'
  ? error.message === 'INVALID_RESPONSE' ? '계정·종목·응답 형식을 확인하지 못했어요.' : error.message : timeout
function pause(ms: number, signal: AbortSignal): Promise<void> {
  return new Promise((resolve, reject) => {
    if (signal.aborted) { reject(abortError()); return }
    const stop = () => { clearTimeout(timer); signal.removeEventListener('abort', stop); reject(abortError()) }
    const timer = setTimeout(() => { signal.removeEventListener('abort', stop); resolve() }, ms)
    signal.addEventListener('abort', stop, { once: true })
  })
}
/** Bounded browser orchestration of existing authenticated collectors; no new job or force-refresh API. */
export function createWatchlistRefresh(options: {
  accountId: number; update: (state: RefreshRun) => void; expired: () => void; completed?: () => void
  fetch?: typeof fetch; now?: () => number; sleep?: (ms: number, signal: AbortSignal) => Promise<void>
}) {
  const request = options.fetch ?? fetch, now = options.now ?? Date.now, sleep = options.sleep ?? pause
  let state = refreshInitial(), active: AbortController | null = null, disposed = false
  const emit = () => { if (!disposed) options.update(structuredClone(state)) }
  const alive = (controller: AbortController) => !disposed && active === controller && !controller.signal.aborted
  async function read(url: string, controller: AbortController, timeoutMs = 15_000) {
    const timeout = new AbortController()
    const abort = () => timeout.abort()
    controller.signal.addEventListener('abort', abort, { once: true })
    const timer = setTimeout(abort, timeoutMs)
    try {
      if (!alive(controller)) throw abortError()
      const response = await request(url, { cache: 'no-store', signal: timeout.signal, headers: { 'X-Watchlist-Account': String(options.accountId) } })
      if (!alive(controller)) throw abortError()
      if ([401, 403, 409, 412].includes(response.status)) throw new SessionChanged()
      if (response.status === 404) throw new MarketRemoved()
      if (response.status === 429) {
        const retry = response.headers.get('Retry-After'), seconds = retry === null ? NaN : Number(retry)
        const until = Number.isFinite(seconds) && seconds >= 0 ? now() + seconds * 1000 : retry ? Date.parse(retry) : NaN
        throw new RequestLimited(Math.max(now() + 60_000, Number.isFinite(until) ? until : 0))
      }
      if (!response.ok) throw new Error('분석 응답을 받지 못했어요.')
      const value: unknown = await response.json()
      if (!alive(controller)) throw abortError()
      return value
    } finally { clearTimeout(timer); controller.signal.removeEventListener('abort', abort) }
  }
  async function collect(row: RefreshRow, kind: 'rules' | 'signal', controller: AbortController) {
    const query = new URLSearchParams({ provider: row.market.provider, symbol: row.market.symbol })
    const url = kind === 'rules' ? `/api/v1/market/timing?${query}` : `/api/me/watchlist/signal?${query}`
    const deadline = now() + 120_000
    row[kind] = { ...step(), phase: 'running', message: '분석 자료 확인 중' }; emit()
    try {
      for (let attempt = 0; attempt < 9 && now() < deadline; attempt++) {
        const raw = await read(url, controller, Math.max(1, Math.min(15_000, deadline - now())))
        let pending: boolean, result: RefreshStep
        if (kind === 'rules') {
          const feed = parseTimingFeed(raw, row.market.provider, row.market.symbol, options.accountId)
          if (Date.parse(feed.asOf) > now() + 5000 || Date.parse(feed.asOf) < now() - 90_000) throw new Error('분석 응답 시각이 오래됐거나 미래예요.')
          pending = !!feed.source?.refreshing; result = ruleRefreshResult(feed)
        } else {
          const view = parseAltSignal(raw, options.accountId, row.market)
          if (Date.parse(view.result.asOf) > now() + 5000 || Date.parse(view.result.asOf) < now() - 90_000) throw new Error('분석 응답 시각이 오래됐거나 미래예요.')
          if (view.status === 'READY' && (!view.fetchedAt || Date.parse(view.fetchedAt) > Date.parse(view.result.asOf)
            || Date.parse(view.fetchedAt) < Date.parse(view.result.asOf) - 600_000)) throw new Error('Signal 원천 조회 시각을 확인하지 못했어요.')
          pending = view.refreshing
          result = view.status !== 'READY' ? sourceStep(view.status, view.fetchedAt, view.retryAt)
            : { phase: view.result.state === 'HELD' ? 'held' : 'ready', message: view.result.state === 'HELD' ? '자료 확인 · Signal 판단 보류' : '최신 자료 확인', fetchedAt: view.fetchedAt,
                notes: view.result.state === 'HELD' ? view.result.limitations.slice(0, 3) : [] }
        }
        if (!alive(controller)) throw abortError()
        if (!pending) { row[kind] = result; emit(); return }
        row[kind] = { ...result, phase: 'running', message: '서버 수집 중 · 상태 확인' }; emit()
        await sleep(Math.max(1, Math.min(15_000, deadline - now())), controller.signal)
      }
      row[kind] = { ...row[kind], phase: 'waiting', message: '수집 확인 시간 초과', notes: ['서버 수집이 계속될 수 있어요. 잠시 후 다시 확인해 주세요.'] }; emit()
    } catch (error) {
      if (!alive(controller) || error instanceof SessionChanged || error instanceof MarketRemoved || error instanceof RequestLimited) throw error
      row[kind] = { ...step(), phase: 'failed', message: failureMessage(error, '응답 대기 시간 초과'), notes: [] }; emit()
    }
  }
  async function start() {
    if (disposed || active || now() < state.nextAllowedAt) return
    const controller = new AbortController(); active = controller
    state = { ...refreshInitial(), running: true, startedAt: new Date(now()).toISOString(), nextAllowedAt: now() + 60_000 }; emit()
    try {
      const list = parseWatchFeed(await read('/api/me/watchlist', controller), options.accountId)
      if (!alive(controller)) return
      state.rows = list.items.map(item => ({ market: item.market, rules: step(), signal: step() })); emit()
      for (const row of state.rows) {
        if (!alive(controller)) return
        try { await collect(row, 'rules', controller); await collect(row, 'signal', controller) }
        catch (error) {
          if (!alive(controller) || error instanceof SessionChanged || error instanceof RequestLimited) throw error
          if (error instanceof MarketRemoved) {
            for (const kind of ['rules', 'signal'] as const) row[kind] = { ...step(), phase: 'held', message: '관심목록에서 삭제됐거나 분석 경로를 찾지 못했어요.' }
            emit()
          } else throw error
        }
      }
      if (alive(controller)) options.completed?.()
    } catch (error) {
      if (!alive(controller)) return
      if (error instanceof SessionChanged) {
        state.rows = []; state.error = '로그인 상태가 바뀌어 일괄 갱신을 중단했어요.'
        controller.abort(); options.expired()
      } else if (error instanceof RequestLimited) {
        state.error = error.message; state.nextAllowedAt = error.until
      } else state.error = error instanceof MarketRemoved ? '관심목록을 조회할 수 없어요. 서버 적용 상태를 확인해 주세요.'
        : failureMessage(error, '목록 조회 시간이 초과됐어요.')
    } finally {
      if (active === controller) {
        for (const row of state.rows) for (const kind of ['rules', 'signal'] as const) if (!refreshTerminal(row[kind])) row[kind] = { ...step(), phase: 'cancelled', message: '확인 중단' }
        state.running = false; state.finishedAt = new Date(now()).toISOString(); active = null; emit()
      }
    }
  }
  return { start, cancel: () => active?.abort(), dispose: () => { disposed = true; active?.abort(); state = refreshInitial() } }
}
