import { publicationTime } from './publicationHistory.ts'

export const legacyCollectionIds = ['FRED_VIX', 'FRED_YIELD', 'COINGECKO', 'COINMETRICS', 'BINANCE_FUTURES', 'BYBIT'] as const
export const collectionIds = [...legacyCollectionIds, 'BINANCE_FUNDING_QUOTE', 'BYBIT_FUNDING_QUOTE'] as const
export interface CollectionFailure {
  id: string; attemptedAt: string; completedAt: string; status: 'SOURCE_ERROR' | 'STORAGE_ERROR'
  followingSuccess: { id: string; attemptedAt: string; completedAt: string } | null
}
export interface CollectionFailureDetails { total: number; limit: 5; omitted: number; items: CollectionFailure[] }
export interface CollectionQualityRow {
  collector: string; label: string; recordedRuns: number; successes: number; sourceFailures: number; storageFailures: number
  firstAttemptAt: string | null; lastAttemptAt: string | null; lastSuccessAt: string | null; lastRecordedStatus: string
  longestGap: { from: string; to: string; seconds: number } | null; runtimeStorageError: boolean
  failureDetails?: CollectionFailureDetails
}
export type CollectionQualityWindow = 24 | 168
export interface CollectionQualityReport { version: 'collection-quality-v1' | 'collection-quality-v2' | 'collection-quality-v3' | 'collection-quality-v4'; from: string; asOf: string; windowHours: CollectionQualityWindow; rows: CollectionQualityRow[]; notes: string[] }
export interface CollectionQualityState { data: CollectionQualityReport | null; loading: boolean; error: 'AUTH' | 'FORBIDDEN' | 'UNAVAILABLE' | 'FORMAT' | 'TIMEOUT' | null }
const object = (v: unknown): v is Record<string, unknown> => v !== null && typeof v === 'object' && !Array.isArray(v)
const timestamp = (v: unknown): v is string => typeof v === 'string' && /^\d{4}-\d\d-\d\dT.*(?:Z|[+-]\d\d:\d\d)$/.test(v) && Number.isFinite(Date.parse(v))
const count = (v: unknown): v is number => typeof v === 'number' && Number.isSafeInteger(v) && v >= 0
export function parseCollectionQuality(value: unknown): CollectionQualityReport {
  const invalid = () => { throw Error('Invalid collection quality response') }
  if (!object(value) || !['collection-quality-v1', 'collection-quality-v2', 'collection-quality-v3', 'collection-quality-v4'].includes(String(value.version))
    || (value.windowHours !== 24 && value.windowHours !== 168) || (value.version !== 'collection-quality-v4' && value.windowHours !== 24)
    || !timestamp(value.from) || !timestamp(value.asOf)
    || micros(value.asOf) - micros(value.from) !== BigInt(value.windowHours) * 3_600_000_000n || !Array.isArray(value.rows)
    || !Array.isArray(value.notes) || !value.notes.every(n => typeof n === 'string')) return invalid()
  const expectedIds: readonly string[] = value.version === 'collection-quality-v1' ? legacyCollectionIds : collectionIds
  if (value.rows.length !== expectedIds.length) return invalid()
  const from = micros(value.from), asOf = micros(value.asOf), ids = new Set<string>()
  for (const row of value.rows) {
    if (!object(row) || typeof row.collector !== 'string' || !expectedIds.includes(row.collector) || ids.has(row.collector)
      || typeof row.label !== 'string' || typeof row.runtimeStorageError !== 'boolean'
      || !count(row.recordedRuns) || !count(row.successes) || !count(row.sourceFailures) || !count(row.storageFailures)
      || row.recordedRuns !== row.successes + row.sourceFailures + row.storageFailures
      || !['SUCCESS', 'SOURCE_ERROR', 'STORAGE_ERROR', 'NO_RECORDS', 'MIXED'].includes(String(row.lastRecordedStatus))) return invalid()
    ids.add(row.collector)
    const inRange = (v: unknown, exclusive = false) => timestamp(v) && micros(v) >= from && (exclusive ? micros(v) < asOf : micros(v) <= asOf)
    if (row.recordedRuns === 0) {
      if (row.firstAttemptAt !== null || row.lastAttemptAt !== null || row.lastSuccessAt !== null || row.longestGap !== null || row.lastRecordedStatus !== 'NO_RECORDS') return invalid()
    } else {
      if (!inRange(row.firstAttemptAt, true) || !inRange(row.lastAttemptAt, true) || micros(row.firstAttemptAt) > micros(row.lastAttemptAt)
        || row.lastRecordedStatus === 'NO_RECORDS' || (row.successes === 0 ? row.lastSuccessAt !== null : !inRange(row.lastSuccessAt)
          || micros(row.lastSuccessAt) < micros(row.firstAttemptAt))) return invalid()
      if (row.longestGap !== null) {
        const gap = row.longestGap
        if (!object(gap) || !count(gap.seconds) || !inRange(gap.from, true) || !inRange(gap.to, true) || row.recordedRuns < 2
          || micros(gap.to) <= micros(gap.from) || micros(gap.from) < micros(row.firstAttemptAt)
          || micros(gap.to) > micros(row.lastAttemptAt)
          || BigInt(gap.seconds) !== (micros(gap.to) - micros(gap.from)) / 1_000_000n) return invalid()
      } else if (micros(row.firstAttemptAt) !== micros(row.lastAttemptAt)) return invalid()
    }
    if (['collection-quality-v3', 'collection-quality-v4'].includes(String(value.version)) || row.failureDetails !== undefined) validateFailureDetails(row, value.from, value.asOf)
  }
  return value as unknown as CollectionQualityReport
}

// Preserve database microseconds when deciding whether a new attempt began strictly after a failure.
const micros = (value: unknown): bigint => {
  if (!timestamp(value)) throw Error('Invalid collection failure time')
  const fraction = value.match(/\.(\d+)(?:Z|[+-]\d\d:\d\d)$/)?.[1] ?? ''
  if (fraction.length > 6) throw Error('Unsupported collection failure precision')
  return BigInt(Date.parse(value)) * 1000n + BigInt(fraction.padEnd(6, '0').slice(3, 6))
}
const runId = (value: unknown): value is string => typeof value === 'string' && /^[0-9a-f]{8}-(?:[0-9a-f]{4}-){3}[0-9a-f]{12}$/i.test(value)
function validateFailureDetails(row: Record<string, unknown>, from: string, asOf: string) {
  const invalid = () => { throw Error('Invalid collection failure details') }
  const detail = row.failureDetails
  if (!object(detail) || !count(detail.total) || detail.total !== Number(row.sourceFailures) + Number(row.storageFailures) || detail.limit !== 5
    || !count(detail.omitted) || !Array.isArray(detail.items) || detail.items.length !== Math.min(detail.total, 5) || detail.omitted !== detail.total - detail.items.length) return invalid()
  const start = micros(from), end = micros(asOf), seen = new Set<string>(), failures: CollectionFailure[] = []
  let sourceFailures = 0, storageFailures = 0
  for (const item of detail.items) {
    if (!object(item) || !runId(item.id) || seen.has(item.id) || !['SOURCE_ERROR', 'STORAGE_ERROR'].includes(String(item.status))) return invalid()
    seen.add(item.id)
    const attempted = micros(item.attemptedAt), completed = micros(item.completedAt)
    if (attempted < start || attempted >= end || completed < attempted || completed > end
      || attempted < micros(row.firstAttemptAt) || attempted > micros(row.lastAttemptAt)) return invalid()
    if (item.status === 'SOURCE_ERROR') sourceFailures++; else storageFailures++
    const following = item.followingSuccess
    if (following !== null) {
      if (!object(following) || !runId(following.id) || following.id === item.id || Number(row.successes) < 1) return invalid()
      const nextStart = micros(following.attemptedAt), nextEnd = micros(following.completedAt)
      if (nextStart <= completed || nextStart >= end || nextEnd < nextStart || nextEnd > end
        || nextStart > micros(row.lastAttemptAt) || nextEnd > micros(row.lastSuccessAt)) return invalid()
    }
    failures.push(item as unknown as CollectionFailure)
  }
  if (sourceFailures > Number(row.sourceFailures) || storageFailures > Number(row.storageFailures)) return invalid()
  const followingIds = new Map<string, string>()
  for (let i = 0; i < failures.length; i++) {
    const item = failures[i]!
    if (item.followingSuccess && seen.has(item.followingSuccess.id)) return invalid()
    if (item.followingSuccess) {
      const next = item.followingSuccess, times = `${micros(next.attemptedAt)}/${micros(next.completedAt)}`
      if (followingIds.has(next.id) && followingIds.get(next.id) !== times) return invalid()
      followingIds.set(next.id, times)
      if (failures.some(f => micros(f.attemptedAt) === micros(next.attemptedAt) && micros(f.completedAt) === micros(next.completedAt))) return invalid()
    }
    if (i > 0) {
      const previous = failures[i - 1]!
      const endOrder = micros(previous.completedAt) - micros(item.completedAt), startOrder = micros(previous.attemptedAt) - micros(item.attemptedAt)
      if (endOrder < 0n || (endOrder === 0n && (startOrder < 0n || (startOrder === 0n && previous.id > item.id)))) return invalid()
    }
  }
}

export const collectionFailureLabel = (failure: CollectionFailure) => failure.status === 'SOURCE_ERROR' ? '원천 조회 실패' : '저장 실패'
export const collectionFailureHelp = (failure: CollectionFailure) => failure.status === 'SOURCE_ERROR'
  ? '원천 응답을 가져오거나 해석·검증하는 과정에서 실패한 기록이에요. 이 장부만으로 통신 장애·호출 제한 등 세부 원인을 구분할 수는 없어요.'
  : '수집 결과를 저장하는 과정에서 실패한 기록이에요. DB 연결 등 세부 원인을 이 장부만으로 단정하지 않아요.'
export const followingSuccessLabel = (failure: CollectionFailure) => failure.followingSuccess ? '이후 저장 성공 확인' : '집계 구간 내 후속 성공 미확인'
export function qualityOutcome(row: CollectionQualityRow): string {
  if (row.runtimeStorageError) return '현재 프로세스에서 저장 오류 미해결'
  if (!row.recordedRuns) return '집계 구간의 실행 기록 없음'
  return ({ SUCCESS: '최근 기록: 저장 성공', SOURCE_ERROR: '최근 기록: 원천 조회 실패', STORAGE_ERROR: '최근 기록: 저장 실패', MIXED: '최근 기록: 같은 시각의 결과 혼재' } as Record<string, string>)[row.lastRecordedStatus] ?? '최근 결과 미확인'
}
export function qualityGap(row: CollectionQualityRow): string {
  const gap = row.longestGap
  if (!gap) return '비교할 시도 시각 부족'
  if (gap.seconds < 60) return `${gap.seconds}초`
  if (gap.seconds < 3600) return `${Math.floor(gap.seconds / 60)}분 ${gap.seconds % 60}초`
  return `${Math.floor(gap.seconds / 3600)}시간 ${Math.floor(gap.seconds % 3600 / 60)}분`
}
export function qualityGapHelp(row: CollectionQualityRow): string {
  return row.longestGap ? `${publicationTime(row.longestGap.from)} → ${publicationTime(row.longestGap.to)}. 집계 안의 기록 간격이며 서버 중단 시간이나 누락 횟수가 아니에요.`
    : '서로 다른 시도 시각이 두 개 이상 있어야 계산해요. 기록이 없다고 수집이 정상이거나 변화가 없었던 것은 아니에요.'
}
export const qualityError = (error: CollectionQualityState['error']) => ({ AUTH: '로그인이 만료되었어요. 다시 로그인해 주세요.', FORBIDDEN: '수집 이력을 조회할 권한을 확인하지 못했어요.',
  FORMAT: '집계 응답의 형식을 확인하지 못했어요. 정상으로 표시하지 않아요.', TIMEOUT: '집계 조회 시간이 초과됐어요. 이전 결과를 현재 상태로 표시하지 않아요.',
  UNAVAILABLE: '수집 이력을 집계하지 못했어요. 기록이 없다는 뜻은 아니에요.' } as const)[error ?? 'UNAVAILABLE']

type Fetcher = (url: string, init?: RequestInit) => Promise<Pick<Response, 'ok' | 'status' | 'json'>>
export function createCollectionQualityLoader(fetcher: Fetcher, changed: (state: CollectionQualityState) => void, expired: () => void = () => {}, timeoutMs = 12_000) {
  let active = true, generation = 0, controller: AbortController | undefined
  const emit = (state: CollectionQualityState, id: number) => { if (active && id === generation) changed(state) }
  return {
    async load(windowHours: CollectionQualityWindow = 24) {
      if (!active) return
      const id = ++generation; controller?.abort(); const request = new AbortController(); controller = request
      let timedOut = false, timer: ReturnType<typeof setTimeout> | undefined
      emit({ data: null, loading: true, error: null }, id)
      try {
        const work = async (): Promise<CollectionQualityState> => {
          const suffix = windowHours === 168 ? '?hours=168' : ''
          const response = await fetcher(`/api/v1/market/history/collection-quality${suffix}`, { credentials: 'same-origin', signal: request.signal })
          if (response.status === 401) return { data: null, loading: false, error: 'AUTH' }
          if (!response.ok) return { data: null, loading: false, error: response.status === 403 ? 'FORBIDDEN' : 'UNAVAILABLE' }
          try { return { data: parseCollectionQuality(await response.json()), loading: false, error: null } }
          catch { return { data: null, loading: false, error: 'FORMAT' } }
        }
        const result = await Promise.race([work(),
          new Promise<never>((_, reject) => { timer = setTimeout(() => { timedOut = true; request.abort(); reject(Error('Timeout')) }, timeoutMs) })])
        if (!active || id !== generation) return
        emit(result, id)
        if (result.error === 'AUTH') expired()
      } catch { emit({ data: null, loading: false, error: timedOut ? 'TIMEOUT' : 'UNAVAILABLE' }, id) }
      finally { clearTimeout(timer) }
    },
    dispose() { active = false; generation++; controller?.abort() },
  }
}
