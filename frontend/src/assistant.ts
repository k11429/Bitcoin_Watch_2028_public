import type { ComputedRef, InjectionKey } from 'vue'

export const assistantAccountKey: InjectionKey<ComputedRef<number | null>> = Symbol('assistant-account')
export interface AssistantFact { id: string; label: string; text: string }
export interface AssistantTurn { requestId: string; question: string; answer: string; evidenceIds: string[]; status: 'PENDING' | 'COMPLETED' | 'FAILED'; errorCode: string; createdAt: string; requestedAt?: string; completedAt?: string | null }
export interface AssistantView {
  id: string; accountId: number; expiresAt: string; configured: boolean; provider: string; model: string; maxQuestions: number; turns: AssistantTurn[]
  context: { kind: string; title: string; market: string; timeframe: string; asOf: string; ruleVersion: string; facts: AssistantFact[]; guides: string[] }
}
const object = (v: unknown): v is Record<string, unknown> => !!v && typeof v === 'object' && !Array.isArray(v)
const text = (v: unknown): v is string => typeof v === 'string'
const strings = (v: unknown): v is string[] => Array.isArray(v) && v.every(text)
const time = (v: unknown) => text(v) && Number.isFinite(Date.parse(v))
const timestamp = (v: unknown): v is string => text(v) && /T.*(?:Z|[+-]\d{2}:\d{2})$/.test(v) && Number.isFinite(Date.parse(v))
function validTurnTimes(t: Record<string, unknown>) {
  // Older servers only know the current status timestamp. Do not invent a question time from an answer time.
  if (!('requestedAt' in t) && !('completedAt' in t)) return true
  if (!timestamp(t.requestedAt)) return false
  return t.status === 'PENDING' ? t.completedAt === null && t.createdAt === t.requestedAt
    : timestamp(t.completedAt) && Date.parse(t.completedAt) >= Date.parse(t.requestedAt) && t.createdAt === t.completedAt
}
const messageTimeFormat = new Intl.DateTimeFormat('ko-KR', { timeZone: 'Asia/Seoul', year: 'numeric', month: '2-digit', day: '2-digit', hour: '2-digit', minute: '2-digit', second: '2-digit', hourCycle: 'h23' })
export function assistantTimestamp(value: string | null | undefined) {
  return value && timestamp(value) ? messageTimeFormat.format(new Date(value)) + ' KST' : '시각 기록 없음'
}
export function assistantTurnTimestamp(turn: AssistantTurn, side: 'question' | 'answer') {
  if (side === 'question') return turn.requestedAt ?? (turn.status === 'PENDING' ? turn.createdAt : null)
  return turn.status === 'PENDING' ? null : turn.completedAt ?? turn.createdAt
}
export function explanationId(response: Response | null | undefined): string | null {
  const id = response?.headers.get('X-Explanation-Context')
  return id && /^[a-f0-9-]{36}$/.test(id) ? id : null
}
export function parseAssistantView(v: unknown, accountId: number, id: string): AssistantView {
  if (!object(v) || v.id !== id || v.accountId !== accountId || !time(v.expiresAt) || typeof v.configured !== 'boolean'
    || v.provider !== 'OpenAI' || !text(v.model) || v.maxQuestions !== 10 || !object(v.context)) throw new Error('INVALID_RESPONSE')
  const c = v.context
  if (!['SIGNAL', 'TREND', 'REGIME', 'INDICATORS', 'RULE_COMPARISON', 'MARKET_FLOW'].includes(String(c.kind)) || ![c.title, c.market, c.timeframe, c.ruleVersion].every(text)
    || !time(c.asOf) || !strings(c.guides) || !Array.isArray(c.facts) || c.facts.length > 80
    || !c.facts.every(f => object(f) && text(f.id) && /^E[1-9][0-9]*$/.test(f.id) && text(f.label) && text(f.text))) throw new Error('INVALID_RESPONSE')
  const ids = new Set((c.facts as AssistantFact[]).map(f => f.id))
  if (ids.size !== c.facts.length || !Array.isArray(v.turns) || v.turns.length > 10 || !v.turns.every(t => object(t)
    && [t.requestId, t.question, t.answer, t.errorCode].every(text) && time(t.createdAt) && validTurnTimes(t)
    && ['PENDING', 'COMPLETED', 'FAILED'].includes(String(t.status)) && strings(t.evidenceIds) && t.evidenceIds.every(e => ids.has(e))
    && (t.status !== 'COMPLETED' || (text(t.answer) && t.answer.length > 0 && t.evidenceIds.length > 0)))) throw new Error('INVALID_RESPONSE')
  if (new Set(v.turns.map(t => t.requestId)).size !== v.turns.length) throw new Error('INVALID_RESPONSE')
  return v as unknown as AssistantView
}
export type RuleFocus = 'comparison' | 'legacy' | 'timing' | 'range'
export type RuleTimeframe = '4h' | '1d' | '1w'
export const ruleFocusLabels: Record<RuleFocus, string> = { comparison: '규칙 비교', legacy: '추세 방향 규칙', timing: '매매 시점 규칙', range: '횡보장 반등 규칙' }
export const hasRangeContext = (context: Pick<AssistantView['context'], 'kind' | 'ruleVersion'> | null | undefined) => context?.kind === 'RULE_COMPARISON' && context.ruleVersion.split(' + ').includes('range-rebound-v1')
export const ruleTimeframeLabels: Record<RuleTimeframe, string> = { '4h': '4시간', '1d': '일간', '1w': '주간' }
/** This visible question prefix selects an explanation focus, never client-supplied analysis facts. */
export function ruleQuestionPrefix(focus: RuleFocus, timeframe: RuleTimeframe) {
  return `[질문 기준: ${ruleTimeframeLabels[timeframe]} (${timeframe}) · ${ruleFocusLabels[focus]}]\n`
}
export function assistantQuestion(question: string, kind: string, focus: RuleFocus, timeframe: RuleTimeframe) {
  const clean = question.trim()
  if (!clean) throw new Error('질문을 입력해 주세요.')
  const result = (kind === 'RULE_COMPARISON' ? ruleQuestionPrefix(focus, timeframe) : '') + clean
  if (result.length > 1200) throw new Error('질문 기준을 포함해 1,200자까지 전송할 수 있어요.')
  return result
}
export function starterQuestions(kind: string, focus: RuleFocus = 'comparison') {
  if (kind === 'MARKET_FLOW') return ['현재 국면의 근거와 반증은 무엇이야?', '가격 상승과 현물 수급이 다르게 보이는 이유는?', '수집 중인 자료가 채워지면 어떤 조건을 확인할 수 있어?']
  if (kind === 'RULE_COMPARISON') {
    if (focus === 'legacy') return ['전체 추세 점수는 어떤 근거로 나왔어?', '이 추세를 백테스트 매매 조건으로 바꾸면 어떤 상태야?', '이동평균과 고점·저점 방향이 다른 이유는?']
    if (focus === 'timing') return ['지금 시점 판단과 기다려야 할 조건을 설명해줘', '진입 조건 점수와 최종 진입 근거가 왜 달라?', '시점 균형 점수가 높으면 바로 매수 조건이야?']
    if (focus === 'range') return ['횡보장 반등은 어떤 조건을 충족했고 무엇을 기다려?', '박스 조건 아님과 자료 부족은 어떻게 달라?', '중심선·무효화 참고선과 10봉 제한은 어떤 의미야?']
    return ['제공된 규칙들의 판단과 적용 상황을 나란히 설명해줘', '규칙이 다르게 판단하는 근거는 뭐야?', '추세·매매 시점·횡보장 반등을 함께 볼 때 주의할 점은?']
  }
  if (kind === 'SIGNAL') return ['이 Signal 점수는 왜 이렇게 나왔어?', '제한 전 소계와 최종 점수가 왜 달라?', '추세 점수와 Signal 점수는 뭐가 달라?']
  if (kind === 'TREND') return ['추세 점수는 어떻게 계산됐어?', '차트 주기를 바꿔도 추세가 같은 이유는?', '데이터 부족과 중립은 어떻게 달라?']
  if (kind === 'REGIME') return ['지금 종합 판단을 쉽게 설명해줘', 'VIX와 MVRV는 각각 어떤 역할이야?', '현재 값만으로 방향을 판단해도 돼?']
  return ['이 지표들을 어떤 순서로 보면 좋을까?', 'MA120은 선택한 시간봉에서 무슨 의미야?', 'MACD와 RSI는 어떻게 달라?']
}

export class AssistantRequestError extends Error {
  readonly code: string
  constructor(code: string, message: string) { super(message); this.code = code }
}
/** Owns neither credentials nor current-market selection. Caller freezes id for a conversation. */
export async function requestAssistant(accountId: number, id: string, signal: AbortSignal,
  message?: { requestId: string; question: string; consent: boolean }, fetcher: typeof fetch = fetch): Promise<AssistantView> {
  async function check(response: Response) {
    if (response.status === 401 || response.status === 412) throw new AssistantRequestError('ACCOUNT_CHANGED', '로그인 상태가 바뀌었어요. 다시 로그인해 주세요.')
    if (!response.ok) {
      const body: unknown = await response.json().catch(() => null)
      throw new AssistantRequestError(object(body) && text(body.code) ? body.code : 'REQUEST_FAILED',
        object(body) && text(body.message) ? body.message : '해설을 확인하지 못했어요. 다시 시도해 주세요.')
    }
  }
  const headers: Record<string, string> = { 'X-Assistant-Account': String(accountId) }
  if (message) {
    const response = await fetcher('/api/v1/auth/csrf', { signal, cache: 'no-store' }); await check(response)
    const token: unknown = await response.json()
    if (!object(token) || token.headerName !== 'X-CSRF-TOKEN' || !text(token.token)) throw new Error('보안 토큰을 확인하지 못했어요.')
    headers[token.headerName] = token.token; headers['Content-Type'] = 'application/json'
  }
  const response = await fetcher(`/api/me/assistant/contexts/${encodeURIComponent(id)}${message ? '/messages' : ''}`,
    { method: message ? 'POST' : 'GET', headers, signal, cache: 'no-store', ...(message ? { body: JSON.stringify(message) } : {}) })
  await check(response)
  return parseAssistantView(await response.json(), accountId, id)
}
