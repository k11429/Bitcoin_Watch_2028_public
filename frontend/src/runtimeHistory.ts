import { publicationTime } from './publicationHistory.ts'

export type RuntimeWindow = 24 | 168
export type RuntimeState = 'STARTING' | 'READY' | 'STOPPED_GRACEFULLY' | 'STARTUP_FAILED' | 'INTERRUPTION_UNCONFIRMED'
export type RuntimeGapKind = 'GRACEFUL_STOP_INTERVAL' | 'STARTUP_FAILURE_INTERVAL' | 'UNCONFIRMED_INTERRUPTION'
export interface RuntimeSession {
  id: string; startedAt: string; readyAt: string | null; lastHeartbeatAt: string; stoppedAt: string | null
  interruptionDetectedAt: string | null; state: RuntimeState; current: boolean
}
export interface RuntimeGap {
  kind: RuntimeGapKind; from: string; to: string; seconds: number; previousSessionId: string; nextSessionId: string
}
export interface RuntimeHistoryReport {
  version: 'runtime-history-v1'; from: string; asOf: string; windowHours: RuntimeWindow; heartbeatSeconds: 60
  runtimeStorageError: boolean; sessions: RuntimeSession[]; gaps: RuntimeGap[]; notes: string[]
}
export interface RuntimeHistoryState {
  data: RuntimeHistoryReport | null; loading: boolean
  error: 'AUTH' | 'FORBIDDEN' | 'UNAVAILABLE' | 'FORMAT' | 'TIMEOUT' | null
}
const object = (value: unknown): value is Record<string, unknown> => value !== null && typeof value === 'object' && !Array.isArray(value)
const timestamp = (value: unknown): value is string => typeof value === 'string' && /^\d{4}-\d\d-\d\dT.*(?:Z|[+-]\d\d:\d\d)$/.test(value) && Number.isFinite(Date.parse(value))
const uuid = (value: unknown): value is string => typeof value === 'string' && /^[0-9a-f]{8}-(?:[0-9a-f]{4}-){3}[0-9a-f]{12}$/i.test(value)
const count = (value: unknown): value is number => typeof value === 'number' && Number.isSafeInteger(value) && value >= 0
const micros = (value: unknown): bigint => {
  if (!timestamp(value)) throw Error('Invalid runtime timestamp')
  const fraction = value.match(/\.(\d+)(?:Z|[+-]\d\d:\d\d)$/)?.[1] ?? ''
  if (fraction.length > 6) throw Error('Unsupported runtime timestamp precision')
  return BigInt(Date.parse(value)) * 1000n + BigInt(fraction.padEnd(6, '0').slice(3, 6))
}

export function parseRuntimeHistory(value: unknown): RuntimeHistoryReport {
  const invalid = () => { throw Error('Invalid runtime history response') }
  if (!object(value) || value.version !== 'runtime-history-v1' || (value.windowHours !== 24 && value.windowHours !== 168)
    || value.heartbeatSeconds !== 60 || typeof value.runtimeStorageError !== 'boolean'
    || !timestamp(value.from) || !timestamp(value.asOf)
    || micros(value.asOf) - micros(value.from) !== BigInt(value.windowHours) * 3_600_000_000n
    || !Array.isArray(value.sessions) || value.sessions.length > 500 || !Array.isArray(value.gaps)
    || !Array.isArray(value.notes) || !value.notes.every(note => typeof note === 'string')) return invalid()
  const asOf = micros(value.asOf), from = micros(value.from), ids = new Set<string>(), sessions: RuntimeSession[] = []
  let currentCount = 0
  for (const item of value.sessions) {
    if (!object(item) || !uuid(item.id) || ids.has(item.id) || !timestamp(item.startedAt) || !timestamp(item.lastHeartbeatAt)
      || !['STARTING', 'READY', 'STOPPED_GRACEFULLY', 'STARTUP_FAILED', 'INTERRUPTION_UNCONFIRMED'].includes(String(item.state))
      || typeof item.current !== 'boolean') return invalid()
    ids.add(item.id); if (item.current) currentCount++
    const started = micros(item.startedAt), heartbeat = micros(item.lastHeartbeatAt)
    const ready = item.readyAt === null ? null : timestamp(item.readyAt) ? micros(item.readyAt) : null
    const stopped = item.stoppedAt === null ? null : timestamp(item.stoppedAt) ? micros(item.stoppedAt) : null
    const detected = item.interruptionDetectedAt === null ? null : timestamp(item.interruptionDetectedAt) ? micros(item.interruptionDetectedAt) : null
    if (started > heartbeat || started > asOf || heartbeat > asOf || (ready !== null && (ready < started || ready > asOf))
      || (stopped !== null && (stopped < started || stopped > asOf)) || (detected !== null && (detected < heartbeat || detected > asOf))) return invalid()
    const state = item.state as RuntimeState
    if ((state === 'STARTING' && (ready !== null || stopped !== null || detected !== null))
      || (state === 'READY' && (ready === null || stopped !== null || detected !== null))
      || (['STOPPED_GRACEFULLY', 'STARTUP_FAILED'].includes(state) && (stopped === null || detected !== null))
      || (state === 'INTERRUPTION_UNCONFIRMED' && (stopped !== null || detected === null))
      || (item.current && !['STARTING', 'READY'].includes(state))) return invalid()
    sessions.push(item as unknown as RuntimeSession)
  }
  if (currentCount > 1) return invalid()
  for (let index = 1; index < sessions.length; index++) {
    const previous = sessions[index - 1]!, current = sessions[index]!
    if (micros(previous.startedAt) < micros(current.startedAt)
      || (micros(previous.startedAt) === micros(current.startedAt) && previous.id < current.id)) return invalid()
  }
  const byId = new Map(sessions.map(session => [session.id, session])), pairs = new Set<string>()
  for (const item of value.gaps) {
    if (!object(item) || !['GRACEFUL_STOP_INTERVAL', 'STARTUP_FAILURE_INTERVAL', 'UNCONFIRMED_INTERRUPTION'].includes(String(item.kind))
      || !timestamp(item.from) || !timestamp(item.to) || !count(item.seconds) || !uuid(item.previousSessionId) || !uuid(item.nextSessionId)
      || item.previousSessionId === item.nextSessionId) return invalid()
    const previous = byId.get(item.previousSessionId), next = byId.get(item.nextSessionId)
    if (!previous || !next || pairs.has(`${item.previousSessionId}/${item.nextSessionId}`)) return invalid()
    pairs.add(`${item.previousSessionId}/${item.nextSessionId}`)
    const start = micros(item.from), end = micros(item.to)
    if (start >= end || end > asOf || end <= from || start >= asOf || end !== micros(next.startedAt)
      || BigInt(item.seconds) !== (end - start) / 1_000_000n) return invalid()
    if ((item.kind === 'UNCONFIRMED_INTERRUPTION' && (previous.state !== 'INTERRUPTION_UNCONFIRMED' || start !== micros(previous.lastHeartbeatAt)))
      || (item.kind === 'GRACEFUL_STOP_INTERVAL' && (previous.state !== 'STOPPED_GRACEFULLY' || start !== micros(previous.stoppedAt)))
      || (item.kind === 'STARTUP_FAILURE_INTERVAL' && (previous.state !== 'STARTUP_FAILED' || start !== micros(previous.stoppedAt)))) return invalid()
  }
  return value as unknown as RuntimeHistoryReport
}

export const runtimeStateLabel = (session: RuntimeSession) => ({ STARTING: '서버 준비 중', READY: session.current ? '현재 서버 실행 중' : '종료 기록 없는 실행',
  STOPPED_GRACEFULLY: '정상 종료 기록', STARTUP_FAILED: '준비 중 종료', INTERRUPTION_UNCONFIRMED: '원인 미확인 중단' } as const)[session.state]
export const runtimeStateTone = (session: RuntimeSession) => session.state === 'READY' && session.current ? 'healthy'
  : session.state === 'STOPPED_GRACEFULLY' ? 'muted' : session.state === 'STARTING' ? 'waiting' : 'warning'
export const runtimeGapLabel = (gap: RuntimeGap) => ({ GRACEFUL_STOP_INTERVAL: '정상 종료 뒤 재시작까지', STARTUP_FAILURE_INTERVAL: '준비 실패 뒤 재시작까지',
  UNCONFIRMED_INTERRUPTION: '연속 확인이 끊긴 구간' } as const)[gap.kind]
export function runtimeDuration(seconds: number): string {
  if (seconds < 60) return `${seconds}초`
  if (seconds < 3600) return `${Math.floor(seconds / 60)}분 ${seconds % 60}초`
  if (seconds < 86400) return `${Math.floor(seconds / 3600)}시간 ${Math.floor(seconds % 3600 / 60)}분`
  return `${Math.floor(seconds / 86400)}일 ${Math.floor(seconds % 86400 / 3600)}시간`
}
export const runtimeGapHelp = (gap: RuntimeGap) => gap.kind === 'UNCONFIRMED_INTERRUPTION'
  ? `${publicationTime(gap.from)}의 마지막 생존 확인부터 ${publicationTime(gap.to)}의 다음 시작까지예요. 실제 중단 시작은 이 안의 어느 시점일 수 있어 정확한 장애 시간이나 원인을 뜻하지 않아요.`
  : `${publicationTime(gap.from)}의 기록된 종료부터 ${publicationTime(gap.to)}의 다음 시작까지 서버가 실행되지 않은 구간이에요.`
export const runtimeError = (error: RuntimeHistoryState['error']) => ({ AUTH: '로그인이 만료되었어요. 다시 로그인해 주세요.', FORBIDDEN: '서버 실행 기록을 조회할 권한을 확인하지 못했어요.',
  FORMAT: '실행 기록 응답의 형식을 확인하지 못했어요.', TIMEOUT: '실행 기록 조회 시간이 초과됐어요.', UNAVAILABLE: '서버 실행 기록을 읽지 못했어요.' } as const)[error ?? 'UNAVAILABLE']

type Fetcher = (url: string, init?: RequestInit) => Promise<Pick<Response, 'ok' | 'status' | 'json'>>
export function createRuntimeHistoryLoader(fetcher: Fetcher, changed: (state: RuntimeHistoryState) => void,
  expired: () => void = () => {}, timeoutMs = 12_000) {
  let active = true, generation = 0, controller: AbortController | undefined
  const emit = (state: RuntimeHistoryState, id: number) => { if (active && id === generation) changed(state) }
  return {
    async load(windowHours: RuntimeWindow = 24) {
      if (!active) return
      const id = ++generation; controller?.abort(); const request = new AbortController(); controller = request
      let timedOut = false, timer: ReturnType<typeof setTimeout> | undefined
      emit({ data: null, loading: true, error: null }, id)
      try {
        const work = async (): Promise<RuntimeHistoryState> => {
          const suffix = windowHours === 168 ? '?hours=168' : ''
          const response = await fetcher(`/api/v1/system/runtime-history${suffix}`, { credentials: 'same-origin', signal: request.signal })
          if (response.status === 401) return { data: null, loading: false, error: 'AUTH' }
          if (!response.ok) return { data: null, loading: false, error: response.status === 403 ? 'FORBIDDEN' : 'UNAVAILABLE' }
          try { return { data: parseRuntimeHistory(await response.json()), loading: false, error: null } }
          catch { return { data: null, loading: false, error: 'FORMAT' } }
        }
        const result = await Promise.race([work(), new Promise<never>((_, reject) => {
          timer = setTimeout(() => { timedOut = true; request.abort(); reject(Error('Timeout')) }, timeoutMs)
        })])
        if (!active || id !== generation) return
        emit(result, id); if (result.error === 'AUTH') expired()
      } catch { emit({ data: null, loading: false, error: timedOut ? 'TIMEOUT' : 'UNAVAILABLE' }, id) }
      finally { clearTimeout(timer) }
    },
    dispose() { active = false; generation++; controller?.abort() },
  }
}
