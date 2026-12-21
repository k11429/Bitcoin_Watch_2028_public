import type { DynamicsReport } from './indicatorDynamics'
import type { ZoneEvent } from './zoneEvents'

export interface PublicationSummary {
  id: string; evaluatedAt: string; publishedAt: string; summary: string; quality: string
  ruleVersion: string; market: string; schemaVersion: string
}
export interface RecordedArea {
  id: string; label: string; role: string; quality: string; coveragePercent: number; summary: string
  reasons: { id: string; text: string }[]
}
export interface PublicationRecord {
  id: string; schemaVersion: string; kind: string; evaluatedAt: string; publishedAt: string
  market: string; snapshotId: string; configurationVersion: string; ruleVersions: Record<string, unknown>
  regime: {
    asOf: string; summary: string; ruleVersion: string; direction: string; risk: string; cycle: string
    quality: string; coveragePercent: number; areas: RecordedArea[]; conflicts: string[]; warnings: string[]
    inputs: Record<string, unknown>
  }
  dynamics: DynamicsReport
  inputs: {
    candles: Record<string, unknown>[]
    zoneEvents: { scope: unknown; status: string; ledgerEvaluatedAt: string | null; events: ZoneEvent[]; note: string }[]
    collectionRunIds: string[]; observationVersionIds: string[]
  }
  settings: Record<string, unknown>; notes: string[]
}

export const publicationScopeNote = '서버가 정기 발행한 공용 판단 기록이에요. 실시간 조회 결과나 내가 읽은 기록이 아니며, 저장된 설명·상태를 당시 모습 그대로 보여줘요. 현재 조건으로 다시 계산하지 않아요.'
export const publicationSchema = 'analysis-publication-v1'
export interface PublicationCaptureStatus {
  enabled: boolean; status: string; attemptedAt: string | null; succeededAt: string | null
  lastPublicationId: string | null; intervalSeconds: number
}
export function publicationCaptureText(capture: PublicationCaptureStatus): string {
  return ({ WAITING: '첫 정기 발행 대기', SUCCESS: '최근 발행 저장 성공', STORAGE_ERROR: '최근 발행 저장 실패 · 이전 기록과 구분해서 확인해 주세요',
    DISABLED: '정기 발행 꺼짐' } as Record<string, string>)[capture.status] ?? '정기 발행 상태 확인 필요'
}
export type PublicationFailure = 'AUTH' | 'NOT_FOUND' | 'UNSUPPORTED' | 'ERROR' | null
export function publicationErrorText(error: PublicationFailure): string {
  return ({ AUTH: '로그인 세션을 확인해 주세요. 기록을 보려면 다시 로그인해야 해요.',
    NOT_FOUND: '이 기록을 찾을 수 없어요. 목록을 새로 확인해 주세요.',
    UNSUPPORTED: '현재 화면에서 읽을 수 없는 기록 형식이에요. 현재 값으로 대신 표시하지 않아요.',
    ERROR: '당시 판단 기록을 가져오지 못했어요. 잠시 후 다시 확인해 주세요.' } as const)[error ?? 'ERROR']
}
export function publicationTime(value: string | null | undefined): string {
  if (!value || !Number.isFinite(Date.parse(value))) return '미확인'
  return new Intl.DateTimeFormat('ko-KR', { year: 'numeric', month: '2-digit', day: '2-digit',
    hour: '2-digit', minute: '2-digit', second: '2-digit', timeZone: 'Asia/Seoul', hourCycle: 'h23' }).format(new Date(value)) + ' KST'
}
export function recordedNumber(value: number | null | undefined): string {
  if (value === null || value === undefined || !Number.isFinite(value)) return '미제공'
  return new Intl.NumberFormat('ko-KR', value !== 0 && Math.abs(value) < .000001
    ? { notation: 'scientific', maximumSignificantDigits: 4 } : { maximumFractionDigits: 8 }).format(value)
}
export function recordedValue(value: unknown): string {
  if (value === null || value === undefined) return '미제공'
  if (typeof value === 'number') return recordedNumber(value)
  if (typeof value === 'string') return value
  return JSON.stringify(value)
}

export interface PublicationHistoryState {
  entries: PublicationSummary[]; selectedId: string | null; record: PublicationRecord | null
  listLoading: boolean; detailLoading: boolean; listError: PublicationFailure; detailError: PublicationFailure
  capture: PublicationCaptureStatus | null; captureLoading: boolean; captureError: boolean
  moreLoading: boolean; moreError: PublicationFailure; hasMore: boolean
}
type Fetcher = (input: string, init?: RequestInit) => Promise<Pick<Response, 'ok' | 'status' | 'json'>>
const initialState = (): PublicationHistoryState => ({ entries: [], selectedId: null, record: null,
  listLoading: false, detailLoading: false, listError: null, detailError: null,
  capture: null, captureLoading: false, captureError: false, moreLoading: false, moreError: null, hasMore: false })
const object = (value: unknown): value is Record<string, unknown> => value !== null && typeof value === 'object' && !Array.isArray(value)
const strings = (value: unknown): value is string[] => Array.isArray(value) && value.every(v => typeof v === 'string')
function validSummary(value: unknown): value is PublicationSummary {
  return object(value) && ['id', 'evaluatedAt', 'publishedAt', 'summary', 'quality', 'ruleVersion', 'market', 'schemaVersion']
    .every(key => typeof value[key] === 'string')
}
function validRecord(value: unknown): value is PublicationRecord {
  if (!object(value) || !object(value.regime) || !object(value.dynamics) || !object(value.inputs)) return false
  const { regime, dynamics, inputs } = value
  return ['id', 'schemaVersion', 'kind', 'evaluatedAt', 'publishedAt', 'market', 'snapshotId', 'configurationVersion'].every(key => typeof value[key] === 'string')
    && ['summary', 'asOf', 'ruleVersion', 'direction', 'risk', 'cycle', 'quality'].every(key => typeof regime[key] === 'string')
    && Array.isArray(regime.areas) && regime.areas.every(area => object(area) && typeof area.label === 'string'
      && Array.isArray(area.reasons) && area.reasons.every(reason => object(reason) && typeof reason.text === 'string'))
    && strings(regime.conflicts) && strings(regime.warnings) && object(regime.inputs)
    && typeof dynamics.asOf === 'string' && typeof dynamics.ruleVersion === 'string' && typeof dynamics.note === 'string'
    && Array.isArray(dynamics.metrics) && dynamics.metrics.every(metric => object(metric) && typeof metric.label === 'string'
      && Array.isArray(metric.changes) && metric.changes.every(change => object(change) && typeof change.interpretation === 'string' && strings(change.evidenceIds))
      && (metric.path == null || object(metric.path) && typeof metric.path.explanation === 'string' && strings(metric.path.evidenceIds)))
    && Array.isArray(inputs.candles) && Array.isArray(inputs.zoneEvents)
    && inputs.zoneEvents.every(zone => object(zone) && Array.isArray(zone.events) && zone.events.every(event => object(event) && typeof event.explanation === 'string'))
    && strings(inputs.collectionRunIds) && strings(inputs.observationVersionIds)
    && object(value.ruleVersions) && object(value.settings) && strings(value.notes)
}

/** Read-only controller: past data is never merged with the live Regime/dynamics caches. */
export function createPublicationHistory(fetcher: Fetcher, changed: (state: PublicationHistoryState) => void) {
  let state = initialState()
  let active = true
  let listRequest = 0
  let detailRequest = 0
  let moreRequest = 0
  let olderCursor: string | null = null
  let listAbort: AbortController | undefined
  let detailAbort: AbortController | undefined
  let moreAbort: AbortController | undefined
  const emit = (patch: Partial<PublicationHistoryState>) => { state = { ...state, ...patch }; changed(state) }
  const failure = (status: number): PublicationFailure => status === 401 || status === 403 ? 'AUTH' : status === 404 ? 'NOT_FOUND' : 'ERROR'
  function clearAuth() {
    listRequest++; detailRequest++; moreRequest++; listAbort?.abort(); detailAbort?.abort(); moreAbort?.abort()
    emit({ ...initialState(), listError: 'AUTH' })
  }
  async function loadCapture(ticket: number, signal: AbortSignal) {
    try {
      const response = await fetcher('/api/v1/market/history/status', { signal })
      if (!active || ticket !== listRequest) return
      if (!response.ok) {
        if (failure(response.status) === 'AUTH') { clearAuth(); return }
        throw new Error('Capture status unavailable')
      }
      const value: unknown = await response.json()
      if (!active || ticket !== listRequest) return
      const capture = object(value) ? value.publicationCapture : null
      if (!object(capture) || typeof capture.enabled !== 'boolean' || typeof capture.status !== 'string'
        || typeof capture.intervalSeconds !== 'number'
        || !['attemptedAt', 'succeededAt', 'lastPublicationId'].every(key => capture[key] === null || typeof capture[key] === 'string')) throw new Error('Invalid capture status')
      emit({ capture: capture as unknown as PublicationCaptureStatus, captureLoading: false })
    } catch { if (active && ticket === listRequest) emit({ capture: null, captureLoading: false, captureError: true }) }
  }
  async function select(id: string) {
    if (!active) return
    const ticket = ++detailRequest
    detailAbort?.abort(); detailAbort = new AbortController()
    emit({ selectedId: id, record: null, detailLoading: true, detailError: null })
    try {
      const response = await fetcher(`/api/v1/market/history/publications/${encodeURIComponent(id)}`, { signal: detailAbort.signal })
      if (!active || ticket !== detailRequest) return
      if (!response.ok) {
        const error = failure(response.status)
        if (error === 'AUTH') clearAuth()
        else emit({ detailLoading: false, detailError: error })
        return
      }
      const value: unknown = await response.json()
      if (!active || ticket !== detailRequest) return
      if (!object(value) || value.schemaVersion !== publicationSchema || value.kind !== 'SCHEDULED_CAPTURE') {
        emit({ detailLoading: false, detailError: 'UNSUPPORTED' }); return
      }
      if (!validRecord(value) || value.id !== id) throw new Error('Invalid publication payload')
      emit({ record: value, detailLoading: false })
    } catch { if (active && ticket === detailRequest) emit({ record: null, detailLoading: false, detailError: 'ERROR' }) }
  }
  async function loadList() {
    if (!active) return
    const ticket = ++listRequest
    listAbort?.abort(); listAbort = new AbortController()
    detailRequest++; detailAbort?.abort()
    moreRequest++; moreAbort?.abort(); olderCursor = null
    const previousId = state.selectedId
    emit({ entries: [], record: null, selectedId: null, detailLoading: false, detailError: null, listLoading: true, listError: null,
      capture: null, captureLoading: true, captureError: false, moreLoading: false, moreError: null, hasMore: false })
    const captureTask = loadCapture(ticket, listAbort.signal)
    try {
      const response = await fetcher('/api/v1/market/history/publications?limit=20', { signal: listAbort.signal })
      if (!active || ticket !== listRequest) return
      if (!response.ok) {
        const error = failure(response.status)
        if (error === 'AUTH') clearAuth()
        else emit({ listLoading: false, listError: error })
        return
      }
      const value: unknown = await response.json()
      if (!active || ticket !== listRequest) return
      if (!Array.isArray(value) || !value.every(validSummary)) throw new Error('Invalid publication list')
      const entries = value.slice(0, 20)
      olderCursor = entries.at(-1)?.id ?? null
      emit({ entries: [...new Map(entries.map(entry => [entry.id, entry])).values()], listLoading: false, hasMore: entries.length === 20 })
      const id = entries.find(entry => entry.id === previousId)?.id ?? entries[0]?.id
      if (id) await select(id)
    } catch { if (active && ticket === listRequest) emit({ listLoading: false, listError: 'ERROR' }) }
    finally { await captureTask }
  }
  async function loadMore() {
    if (!active || state.listLoading || state.moreLoading || !state.hasMore || !olderCursor) return
    const ticket = ++moreRequest
    const cursor = olderCursor
    moreAbort?.abort(); moreAbort = new AbortController()
    emit({ moreLoading: true, moreError: null })
    try {
      const response = await fetcher(`/api/v1/market/history/publications?limit=20&before=${encodeURIComponent(cursor)}`, { signal: moreAbort.signal })
      if (!active || ticket !== moreRequest) return
      if (!response.ok) {
        const error = failure(response.status)
        if (error === 'AUTH') clearAuth()
        else emit({ moreLoading: false, moreError: error })
        return
      }
      const value: unknown = await response.json()
      if (!active || ticket !== moreRequest) return
      if (!Array.isArray(value) || !value.every(validSummary)) throw new Error('Invalid older publication list')
      const next = value.slice(0, 20)
      const known = new Set(state.entries.map(entry => entry.id))
      const additional = next.filter(entry => { if (known.has(entry.id)) return false; known.add(entry.id); return true })
      olderCursor = next.at(-1)?.id ?? cursor
      emit({ entries: [...state.entries, ...additional], moreLoading: false, hasMore: next.length === 20 && olderCursor !== cursor })
    } catch { if (active && ticket === moreRequest) emit({ moreLoading: false, moreError: 'ERROR' }) }
  }
  function cancel() {
    listRequest++; detailRequest++; moreRequest++; listAbort?.abort(); detailAbort?.abort(); moreAbort?.abort()
    emit({ listLoading: false, detailLoading: false, captureLoading: false, moreLoading: false })
  }
  return { loadList, loadMore, select, cancel, state: () => state, dispose: () => { active = false; cancel() } }
}
