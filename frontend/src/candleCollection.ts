export type CollectionTone = 'healthy' | 'waiting' | 'warning' | 'error'
export interface CollectionLabel { label: string; tone: CollectionTone; note: string }
export interface SeriesKey { provider: string; symbol: string; timeframe: string }
export interface CandleRecoveryReport {
  generatedAt: string; enabled: boolean; running: boolean; storageUnavailable: boolean
  tickerStaleAfterMillis: number; configuredSeries: SeriesKey[]; states: unknown[]; gaps: unknown[]
}
export interface CollectionOverview { generatedAt: string; providers: unknown[] }
export interface CollectionPayload { recovery: CandleRecoveryReport; overview: CollectionOverview }
export interface CollectionLoadState {
  payload: CollectionPayload | null; receivedAt: number | null; loading: boolean
  error: 'AUTH' | 'HTTP' | 'FORMAT' | 'TIMEOUT' | null
}
export const COLLECTION_POLL_MS = 10_000
export const RECOVERY_STALE_MS = 120_000
const RESPONSE_STALE_MS = 30_000
const frames: Record<string, string> = { MINUTE_1: '1분', MINUTE_5: '5분', MINUTE_15: '15분', HOUR_1: '1시간',
  HOUR_4: '4시간', DAY_1: '1일', WEEK_1: '1주', MONTH_1: '1개월' }
const order = Object.keys(frames)
function record(value: unknown): Record<string, unknown> | null {
  return value !== null && typeof value === 'object' && !Array.isArray(value) ? value as Record<string, unknown> : null
}
function instant(value: unknown): number | null {
  if (typeof value !== 'string' || !/^\d{4}-\d\d-\d\dT.*(?:Z|[+-]\d\d:\d\d)$/.test(value)) return null
  const time = Date.parse(value)
  return Number.isFinite(time) ? time : null
}
function count(value: unknown): value is number { return typeof value === 'number' && Number.isSafeInteger(value) && value >= 0 }
function matches(value: unknown, key: SeriesKey): boolean {
  const candidate = record(value)
  return candidate?.provider === key.provider && candidate?.symbol === key.symbol && candidate?.timeframe === key.timeframe
}
function label(label: string, tone: CollectionTone, note: string): CollectionLabel { return { label, tone, note } }
const unknown = () => label('상태 미확인', 'warning', '입력이 없거나 일관되지 않아 정상 여부를 판단하지 않아요.')
export function collectionTime(value: unknown): string {
  const time = instant(value)
  if (time === null) return '미확인'
  return new Intl.DateTimeFormat('ko-KR', { timeZone: 'Asia/Seoul', year: 'numeric', month: '2-digit', day: '2-digit',
    hour: '2-digit', minute: '2-digit', second: '2-digit', hour12: false }).format(time)
}
export function readCollectionPayload(recovery: unknown, overview: unknown): CollectionPayload | null {
  const r = record(recovery), o = record(overview)
  if (!r || !o || instant(r.generatedAt) === null || instant(o.generatedAt) === null
      || typeof r.enabled !== 'boolean' || typeof r.running !== 'boolean' || typeof r.storageUnavailable !== 'boolean'
      || !count(r.tickerStaleAfterMillis) || r.tickerStaleAfterMillis === 0
      || !Array.isArray(r.configuredSeries) || !Array.isArray(r.states) || !Array.isArray(r.gaps) || !Array.isArray(o.providers)) return null
  if (!r.configuredSeries.every(value => {
    const k = record(value)
    return k && ['BINANCE_SPOT', 'UPBIT'].includes(String(k.provider)) && typeof k.symbol === 'string'
      && k.symbol.length > 0 && typeof k.timeframe === 'string' && Object.hasOwn(frames, k.timeframe)
  })) return null
  return { recovery: r as unknown as CandleRecoveryReport, overview: o as unknown as CollectionOverview }
}
function floor(time: number, timeframe: string): number {
  const date = new Date(time)
  if (timeframe === 'MONTH_1') return Date.UTC(date.getUTCFullYear(), date.getUTCMonth(), 1)
  if (timeframe === 'WEEK_1') return Date.UTC(date.getUTCFullYear(), date.getUTCMonth(), date.getUTCDate() - (date.getUTCDay() + 6) % 7)
  const seconds: Record<string, number> = { MINUTE_1: 60, MINUTE_5: 300, MINUTE_15: 900, HOUR_1: 3600, HOUR_4: 14400, DAY_1: 86400 }
  const duration = (seconds[timeframe] ?? 60) * 1000
  return Math.floor(time / duration) * duration
}
export interface RecoveryRow extends CollectionLabel {
  key: string; timeframe: string; from: string; cursor: string; target: string; updatedAt: string
  retryAt: string; unresolved: number | null
}
function recoveryRow(key: SeriesKey, input: unknown, now: number): RecoveryRow {
  const r = record(input)
  let view = unknown()
  const from = instant(r?.from), cursor = instant(r?.cursor), target = instant(r?.target), updated = instant(r?.updatedAt)
  const unresolved = count(r?.unresolvedWindows) ? r.unresolvedWindows : null
  const valid = r && from !== null && cursor !== null && target !== null && updated !== null && unresolved !== null
    && from <= cursor && cursor <= target && target <= now + 5_000 && updated <= now + 5_000
  if (valid) {
    const retry = instant(r.nextAttempt)
    if (r.status === 'RETRY_WAIT' && retry !== null && retry > now)
      view = label('자동 재시도 대기', 'warning', '요청 제한·오류 뒤 예정된 재시도 시각까지 기다리고 있어요. 오래된 점검 시각만으로 중단이라 판단하지 않아요.')
    else if (now - updated > RECOVERY_STALE_MS) view = label('복구 점검 지연', 'warning', '2분 넘게 새로운 점검 기록이 없어요. 이전 완료 상태를 현재 정상으로 보지 않아요.')
    else if (r.status === 'RETRY_WAIT') view = label('자동 재시도 대기', 'warning', '조회·저장 오류 또는 요청 제한으로 대기 중이에요. 다음 재시도 시각을 확인해 주세요.')
    else if (r.status === 'RECOVERING') view = label('과거 데이터 복구 중', 'waiting', '저장된 검사 위치부터 구간별로 이어받고 있어요.')
    else if (r.status === 'PARTIAL') view = label('미확보 구간 있음', 'warning', '검사 범위에 확보하지 못한 구간이 남아 있어요. 원천에 없는 값은 만들지 않아요.')
    else if (r.status === 'CAUGHT_UP') {
      if (unresolved > 0) view = label('미확보 구간 있음', 'warning', '완료 표기와 별개로 미해결 장부가 남아 있어요.')
      else if (cursor < target || target < floor(now - RECOVERY_STALE_MS, key.timeframe))
        view = label('최근 마감 확인 대기', 'waiting', '현재 시각에 비해 검사 위치가 뒤에 있어요.')
      else view = label('검사 범위 완료', 'healthy', '표시된 시작~목표 범위를 검사했고 미해결 창이 없어요. 모든 과거 데이터의 완전성을 보장하지는 않아요.')
    }
  }
  return { ...view, key: `${key.provider}/${key.symbol}/${key.timeframe}`, timeframe: frames[key.timeframe] ?? key.timeframe,
    from: collectionTime(r?.from), cursor: collectionTime(r?.cursor), target: collectionTime(r?.target),
    updatedAt: collectionTime(r?.updatedAt), retryAt: r?.status === 'RETRY_WAIT' ? collectionTime(r.nextAttempt) : '—', unresolved }
}
function recoveryView(report: CandleRecoveryReport, provider: string, symbol: string, now: number) {
  const expected = report.configuredSeries.filter(k => k.provider === provider && k.symbol === symbol)
    .sort((a, b) => order.indexOf(a.timeframe) - order.indexOf(b.timeframe))
  const rows = expected.map(key => {
    const candidates = report.states.filter(s => matches(record(s)?.key, key))
    const row = recoveryRow(key, candidates.length === 1 ? candidates[0] : null, now)
    const visibleGaps = report.gaps.filter(g => matches(record(g)?.key, key)).length
    if (visibleGaps > 0 && (row.unresolved === null || row.unresolved < visibleGaps)) {
      Object.assign(row, label('미확보 기록 확인 필요', 'warning', '진행 상태와 미해결 장부가 일치하지 않아 완료로 판단하지 않아요.'))
      row.unresolved = null
    }
    if (report.storageUnavailable) Object.assign(row, label('복구 상태 조회 실패', 'error', '저장소에서 현재 진행 상태를 확인하지 못했어요.'))
    else if (!report.enabled) Object.assign(row, label('자동 복구 꺼짐', 'warning', '저장된 이전 결과만 참고할 수 있어요.'))
    else if (!report.running) Object.assign(row, label('복구 작업 중지', 'warning', '기능 설정은 켜져 있지만 작업이 실행 중이 아니에요.'))
    else if (candidates.length === 0) Object.assign(row, label('첫 점검 대기', 'waiting', '이 주기의 복구 진행 기록을 아직 받지 못했어요.'))
    return row
  })
  let summary: CollectionLabel
  if (report.storageUnavailable) summary = label('저장소 연결 확인 필요', 'error', '복구 상태를 DB에서 읽지 못했어요. 빈 목록을 정상으로 보지 않아요.')
  else if (!report.enabled) summary = label('자동 복구 꺼짐', 'warning', '서버의 수집 또는 캔들 복구 설정이 꺼져 있어요.')
  else if (!report.running) summary = label('복구 작업 중지', 'warning', '자동 복구 작업이 실행 중이 아니에요.')
  else if (!expected.length || new Set(expected.map(k => k.timeframe)).size !== expected.length) summary = unknown()
  else if (rows.some(r => r.unresolved !== null && r.unresolved > 0)) summary = label('미확보 구간 있음', 'warning', '일부 구간을 확보하지 못했어요. 진행 중인 복구·재시도 상태도 주기별로 확인해 주세요.')
  else if (rows.some(r => r.tone === 'warning' || r.tone === 'error')) summary = rows.find(r => r.tone === 'warning' || r.tone === 'error')!
  else if (rows.some(r => r.tone === 'waiting')) summary = rows.find(r => r.tone === 'waiting')!
  else summary = label('캔들 검사 범위 완료', 'healthy', '선택한 시장의 설정된 모든 주기에서 검사 목표 도달·미해결 창 0개예요.')
  return { summary, rows }
}
function liveView(payload: CollectionPayload, provider: string, symbol: string, now: number): CollectionLabel & { received: string } {
  const candidates = payload.overview.providers.map(record).filter(s => s?.provider === provider && s?.symbol === symbol)
  const s = candidates.length === 1 ? candidates[0] : null
  const received = collectionTime(s?.lastReceivedAt), at = instant(s?.lastReceivedAt)
  const generated = instant(payload.overview.generatedAt)!
  let view = unknown()
  if (s?.enabled === false || s?.state === 'DISABLED') view = label('시세 수집 꺼짐', 'warning', '해당 거래소의 실시간 시세 수집이 꺼져 있어요.')
  else if (s?.state === 'STOPPED') view = label('시세 수집 중지', 'warning', '서버의 거래소 수집기가 중지 상태예요.')
  else if (now - generated > RESPONSE_STALE_MS || generated > now + 5_000) view = label('시세 상태 갱신 지연', 'warning', '오래된 연결 상태를 현재 정상으로 표시하지 않아요.')
  else if (s?.stale === true || s?.state === 'STALE' || (at !== null && now - at > payload.recovery.tickerStaleAfterMillis))
    view = label('시세 수신 지연', 'warning', '마지막 시세 수신이 서버의 신선도 기준을 벗어났어요.')
  else if (s?.state === 'CONNECTING') view = label('거래소 연결 중', 'waiting', '서버가 거래소에 연결하고 있어요.')
  else if (s?.state === 'DEGRADED' || s?.connected === false) view = label('시세 수집 연결 확인', 'warning', '연결이 불안정하거나 예비 수집 상태예요.')
  else if (s?.state === 'LIVE' && s.enabled === true && s.connected === true && s.stale === false && at !== null && at <= now + 5_000)
    view = label('시세 수집 정상', 'healthy', '최근 시세 수신 기준이에요. 과거 캔들 복구나 Funding·환경 자료의 완전성과는 달라요.')
  return { ...view, received }
}
export function browserCollectionView(state: string): CollectionLabel {
  if (state === 'live') return label('브라우저 실시간 연결', 'healthy', '브라우저와 서버 사이의 연결 상태예요.')
  if (state === 'reconnecting') return label('브라우저 재연결 중', 'waiting', '서버의 과거 데이터 복구와 별개예요. 연결이 돌아오면 상태를 다시 조회해요.')
  if (state === 'offline') return label('브라우저 예비 연결', 'warning', '실시간 연결 대신 REST 조회를 사용하고 있어요.')
  return label('브라우저 연결 대기', 'waiting', '실시간 연결을 확인하고 있어요.')
}
export function collectionView(state: CollectionLoadState, provider: string, symbol: string, browser: string, now: number) {
  const connection = browserCollectionView(browser)
  const result = { summary: label('수집 상태 확인 중', 'waiting', '시세와 캔들 복구 상태를 조회하고 있어요.'),
    live: { ...unknown(), received: '미확인' }, recovery: unknown(), rows: [] as RecoveryRow[], connection,
    checkedAt: collectionTime(state.payload?.recovery.generatedAt), previous: false }
  if (!state.payload || state.receivedAt === null) {
    if (state.error) result.summary = label(state.error === 'AUTH' ? '로그인 필요' : '수집 상태 조회 실패', 'error', '상태를 확인하지 못했어요. 정상으로 판단하지 않아요.')
    return result
  }
  const elapsed = Math.max(0, now - state.receivedAt)
  const serverNow = instant(state.payload.recovery.generatedAt)! + elapsed
  const history = recoveryView(state.payload.recovery, provider, symbol, serverNow)
  result.live = liveView(state.payload, provider, symbol, serverNow)
  result.recovery = history.summary; result.rows = history.rows
  if (state.error || elapsed > RESPONSE_STALE_MS) {
    result.summary = label(state.error === 'AUTH' ? '로그인 필요' : state.error ? '수집 상태 조회 실패' : '상태 갱신 지연', 'error',
      '아래 시각·진행 위치는 마지막 성공 조회의 참고 기록이에요. 현재 정상 여부는 확인하지 못했어요.')
    result.previous = true
    result.live = { ...result.live, ...label('이전 시세 상태 · 현재 미확인', 'warning', '마지막 성공 조회의 참고 기록이에요.') }
    result.recovery = label('이전 복구 기록 · 현재 미확인', 'warning', '새 상태를 조회하지 못했어요.')
    result.rows = result.rows.map(row => ({ ...row, ...label('이전 기록 · 현재 미확인', 'warning', '마지막 성공 조회의 참고 기록이에요.') }))
  } else if ([result.live, result.recovery, connection].every(v => v.tone === 'healthy'))
    result.summary = label('시세·캔들 수집 정상', 'healthy', '선택 시장의 최근 시세와 기록된 캔들 검사 범위 기준이에요.')
  else result.summary = [result.live, result.recovery, connection].find(v => v.tone === 'error')
    ?? [result.recovery, result.live, connection].find(v => v.tone === 'warning')
    ?? [result.recovery, result.live, connection].find(v => v.tone === 'waiting') ?? unknown()
  return result
}

/** Read-only requests, bounded wait, and generation protection against logout/unmount races. */
export function createCollectionLoader(fetcher: typeof fetch, publish: (value: CollectionLoadState) => void,
  expired: () => void, now: () => number = Date.now, timeoutMs = 12_000) {
  let state: CollectionLoadState = { payload: null, receivedAt: null, loading: false, error: null }
  let generation = 0, disposed = false, locked = false
  let controller: AbortController | null = null
  const emit = () => publish({ ...state })
  async function load() {
    if (disposed || locked || state.loading) return
    const epoch = ++generation
    const active = () => !disposed && epoch === generation
    controller = new AbortController()
    const signal = controller.signal
    state = { ...state, loading: true }; emit()
    let timedOut = false
    let timeout: ReturnType<typeof setTimeout> | undefined
    const deadline = new Promise<never>((_, reject) => {
      timeout = setTimeout(() => { timedOut = true; controller?.abort(); reject(new Error('TIMEOUT')) }, timeoutMs)
    })
    try {
      async function get(url: string) {
        const response = await fetcher(url, { signal, credentials: 'same-origin', cache: 'no-store' })
        if (!active()) throw new Error('CANCELLED')
        if (response.status === 401) throw new Error('AUTH')
        if (!response.ok) throw new Error('HTTP')
        try { return await response.json() as unknown } catch { throw new Error('FORMAT') }
      }
      const [r, o] = await Promise.race([deadline, Promise.all([get('/api/v1/market/candles/recovery'), get('/api/v1/market/overview')])])
      if (!active()) return
      const payload = readCollectionPayload(r, o)
      if (!payload) throw new Error('FORMAT')
      if (state.payload && instant(payload.recovery.generatedAt)! < instant(state.payload.recovery.generatedAt)!) throw new Error('FORMAT')
      state = { payload, receivedAt: now(), loading: false, error: null }; emit()
    } catch (failure) {
      if (!active()) return
      const message = failure instanceof Error ? failure.message : ''
      const error = message === 'AUTH' ? 'AUTH' : timedOut ? 'TIMEOUT' : message === 'FORMAT' ? 'FORMAT' : 'HTTP'
      controller.abort()
      state = { ...state, payload: error === 'AUTH' ? null : state.payload, receivedAt: error === 'AUTH' ? null : state.receivedAt, loading: false, error }
      if (error === 'AUTH') locked = true
      emit()
      if (error === 'AUTH') expired()
    } finally { clearTimeout(timeout); if (active()) controller = null }
  }
  return { load, dispose() { disposed = true; generation++; controller?.abort(); controller = null } }
}
