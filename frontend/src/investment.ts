export const INVESTMENT_VERSION = 'investment-decision-v1'
export const decimalFields = ['coreQuantity', 'tradingQuantity', 'averageCost', 'cash', 'otherAssets', 'maxWeightPercent', 'lossBudget', 'feePercent', 'buyBelow', 'takeProfit', 'stopLoss'] as const
export type DecimalField = typeof decimalFields[number]
export type PlanValues = Record<DecimalField, string | null> & { provider: 'UPBIT' | 'BINANCE_SPOT'; thesis: string; reviewDate: string | null }
export type PlanForm = Record<DecimalField, string> & { provider: 'UPBIT' | 'BINANCE_SPOT'; thesis: string; reviewDate: string }
export interface SavedPlan { revision: number; updatedAt: string; values: PlanValues }
export interface DecisionCard { state: string; title: string; reasons: string[]; nextCheck: string }
export interface Horizon { timeframe: string; quality: string; state: string; score: number | null; candleThrough: string | null }
export interface Capacity { status: string; portfolioValue: number | null; btcValue: number | null; btcWeightPercent: number | null; unrealizedPnl: number | null; existingTradingRisk: number | null; remainingRisk: number | null; maximumAdditionalQuantity: number | null; maximumAdditionalCash: number | null; reasons: string[] }
export interface InvestmentResult {
  ruleVersion: string; market: string; currency: string; evaluatedAt: string; candleThrough: string | null; referencePrice: number | null
  coreQuantity: number; tradingQuantity: number; core: DecisionCard; buy: DecisionCard; sell: DecisionCard; allocation: DecisionCard
  capacity: Capacity; evidence: { asOf: string; market: string; daily: Horizon | null; weekly: Horizon | null; regimeQuality: string; regimeRisk: string; regimeSnapshotId: string; priceInputHash: string; trendVersion: string; regimeVersion: string; support: number | null; resistance: number | null; limitations: string[] }
  notes: string[]
}
export interface InvestmentDecision { id: string; requestId: string; planRevision: number; planUpdatedAt: string; recordedAt: string; plan: PlanValues; result: InvestmentResult; changes: string[] }
export interface DecisionSummary { id: string; planRevision: number; evaluatedAt: string; market: string; currency: string; core: string; buy: string; sell: string; changes: string[] }
export interface InvestmentFeed { accountId: number; version: string; plan: SavedPlan | null; history: DecisionSummary[] }
const object = (v: unknown): v is Record<string, unknown> => !!v && typeof v === 'object' && !Array.isArray(v)
const strings = (v: unknown): v is string[] => Array.isArray(v) && v.every(t => typeof t === 'string')
const time = (v: unknown) => typeof v === 'string' && Number.isFinite(Date.parse(v))
const maybeTime = (v: unknown) => v === null || time(v)
const numeric = (v: unknown): v is number => typeof v === 'number' && Number.isFinite(v)
const maybeNumber = (v: unknown) => v === null || numeric(v)
const revision = (v: unknown) => numeric(v) && Number.isSafeInteger(v) && v > 0
const uuid = (v: unknown) => typeof v === 'string' && /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/.test(v)
const validMarket = (market: unknown, currency: unknown) => market === 'UPBIT:KRW-BTC' && currency === 'KRW' || market === 'BINANCE_SPOT:BTCUSDT' && currency === 'USDT'
function plan(v: unknown): v is PlanValues {
  return object(v) && ['UPBIT', 'BINANCE_SPOT'].includes(String(v.provider)) && typeof v.thesis === 'string' && v.thesis.length <= 500
    && (v.reviewDate === null || typeof v.reviewDate === 'string' && /^\d{4}-\d{2}-\d{2}$/.test(v.reviewDate))
    && decimalFields.every(k => v[k] === null && !['coreQuantity', 'tradingQuantity'].includes(k) || typeof v[k] === 'string' && /^(0|[1-9]\d*)(\.\d{1,8})?$/.test(v[k] as string) && Number.isFinite(Number(v[k])))
}
function summary(v: unknown) {
  return object(v) && uuid(v.id) && revision(v.planRevision) && time(v.evaluatedAt) && validMarket(v.market, v.currency)
    && ['core', 'buy', 'sell'].every(k => typeof v[k] === 'string') && strings(v.changes)
}
export function parseInvestmentFeed(v: unknown, account: number): InvestmentFeed {
  if (!object(v) || v.accountId !== account || v.version !== INVESTMENT_VERSION || !Array.isArray(v.history) || v.history.length > 20
    || !v.history.every(summary) || new Set(v.history.map(x => x.id)).size !== v.history.length
    || !(v.plan === null || object(v.plan) && revision(v.plan.revision) && time(v.plan.updatedAt) && plan(v.plan.values))) throw new Error('투자 기준 응답을 확인하지 못했어요.')
  return v as unknown as InvestmentFeed
}
function card(v: unknown) {
  return object(v) && typeof v.state === 'string' && typeof v.title === 'string' && strings(v.reasons) && typeof v.nextCheck === 'string'
}
function horizon(v: unknown, timeframe: string) {
  return v === null || object(v) && v.timeframe === timeframe && typeof v.quality === 'string' && typeof v.state === 'string'
    && maybeNumber(v.score) && maybeTime(v.candleThrough)
}
export function parseInvestmentDecision(v: unknown, account: number, expectedRevision?: number): InvestmentDecision {
  if (!object(v) || v.accountId !== account || !object(v.decision)) throw new Error('판단 기록의 계정을 확인하지 못했어요.')
  const d = v.decision, r = d.result
  if (!uuid(d.id) || !uuid(d.requestId) || !revision(d.planRevision) || expectedRevision !== undefined && d.planRevision !== expectedRevision
    || !time(d.planUpdatedAt) || !time(d.recordedAt) || !plan(d.plan) || !strings(d.changes) || !object(r)
    || r.ruleVersion !== INVESTMENT_VERSION || !validMarket(r.market, r.currency)
    || r.market !== (d.plan.provider === 'UPBIT' ? 'UPBIT:KRW-BTC' : 'BINANCE_SPOT:BTCUSDT')
    || !time(r.evaluatedAt) || !maybeTime(r.candleThrough) || !maybeNumber(r.referencePrice) || !numeric(r.coreQuantity) || !numeric(r.tradingQuantity)
    || ![r.core, r.buy, r.sell, r.allocation].every(card) || !strings(r.notes) || !object(r.capacity) || !strings(r.capacity.reasons)
    || !['READY', 'HELD'].includes(String(r.capacity.status))
    || !['portfolioValue', 'btcValue', 'btcWeightPercent', 'unrealizedPnl', 'existingTradingRisk', 'remainingRisk', 'maximumAdditionalQuantity', 'maximumAdditionalCash'].every(k => maybeNumber((r.capacity as Record<string, unknown>)[k]))
    || !object(r.evidence) || r.evidence.market !== r.market || r.evidence.asOf !== r.evaluatedAt
    || !horizon(r.evidence.daily, '1d') || !horizon(r.evidence.weekly, '1w') || !strings(r.evidence.limitations)
    || !['regimeQuality', 'regimeRisk', 'regimeSnapshotId', 'priceInputHash', 'trendVersion', 'regimeVersion'].every(k => typeof (r.evidence as Record<string, unknown>)[k] === 'string')
    || !maybeNumber(r.evidence.support) || !maybeNumber(r.evidence.resistance)) throw new Error('판단 기록의 형식·시장·버전을 확인하지 못했어요.')
  return d as unknown as InvestmentDecision
}
export function emptyPlan(provider: PlanForm['provider'] = 'UPBIT'): PlanForm {
  return { provider, coreQuantity: '', tradingQuantity: '', averageCost: '', cash: '', otherAssets: '', maxWeightPercent: '', lossBudget: '', feePercent: '', buyBelow: '', takeProfit: '', stopLoss: '', thesis: '', reviewDate: '' }
}
export function planForm(values: PlanValues): PlanForm {
  const form = emptyPlan(values.provider)
  for (const key of decimalFields) form[key] = values[key] ?? ''
  form.thesis = values.thesis; form.reviewDate = values.reviewDate ?? ''
  return form
}
export function planPayload(form: PlanForm, revision: number) {
  const result: Record<string, unknown> = { revision, provider: form.provider, thesis: form.thesis.trim(), reviewDate: form.reviewDate || null }
  for (const key of decimalFields) {
    const value = form[key].trim()
    if (!value && ['coreQuantity', 'tradingQuantity'].includes(key)) throw new Error('장기·매매 수량을 각각 입력해 주세요. 미보유는 0이에요.')
    const places = ['maxWeightPercent', 'feePercent'].includes(key) ? 4 : 8
    if (value && !new RegExp('^(0|[1-9][0-9]*)(\\.[0-9]{1,' + places + '})?$').test(value)) throw new Error('숫자는 쉼표 없이 입력해 주세요. 수량·금액은 소수 8자리, 비율은 4자리까지 가능해요.')
    result[key] = value || null
  }
  return result
}
export function decisionStale(decision: InvestmentDecision, now: number) { const at = Date.parse(decision.result.evaluatedAt); return now - at > 90_000 || at > now + 5000 }
export function investmentNumber(n: number | null | undefined, digits = 2) { return n == null || !Number.isFinite(n) ? '—' : new Intl.NumberFormat('ko-KR', { maximumFractionDigits: digits }).format(n) }
