const marketFields = [
  { id: 'BTC_DOMINANCE', label: 'BTC 도미넌스', unit: '%' },
  { id: 'ETH_DOMINANCE', label: 'ETH 도미넌스', unit: '%' },
  { id: 'MARKET_CAP', label: '전체 시가총액', unit: 'USD' },
  { id: 'VOLUME_24H', label: '전체 24시간 거래대금', unit: 'USD' },
] as const
const ids = new Set<string>(marketFields.map(field => field.id))
const object = (value: unknown): value is Record<string, unknown> => value !== null && typeof value === 'object' && !Array.isArray(value)
const nonemptyText = (value: unknown): value is string => typeof value === 'string' && value.trim().length > 0
const numberFormat = new Intl.NumberFormat('en-US', { useGrouping: true, minimumFractionDigits: 2, maximumFractionDigits: 2 })
const timeFormat = new Intl.DateTimeFormat('ko-KR', { year: 'numeric', month: '2-digit', day: '2-digit',
  hour: '2-digit', minute: '2-digit', second: '2-digit', timeZone: 'Asia/Seoul', hourCycle: 'h23' })

export interface MarketEvidenceRow {
  id: string; label: string; unit: string; provider: string; status: string; statusLabel: string
  value: number | null; valueText: string; valueNote: string
  observedAt: string; receivedAt: string; attemptedAt: string; warnings: string[]
}
export interface MarketEvidenceView {
  inputProvided: boolean; summary: string; note: string; rows: MarketEvidenceRow[]
}

export function marketEvidenceNumber(value: unknown): string {
  return typeof value === 'number' && Number.isFinite(value) ? numberFormat.format(Object.is(value, -0) ? 0 : value) : '값 미제공'
}
export function marketEvidenceTime(value: unknown): string {
  // Missing values and numeric epoch sentinels must never turn into a 1970/2000 date.
  if (typeof value !== 'string' || !/^\d{4}-\d{2}-\d{2}T\d{2}:\d{2}:\d{2}(?:\.\d+)?(?:Z|[+-]\d{2}:\d{2})$/.test(value)) return '시각 미제공'
  const parsed = Date.parse(value)
  return Number.isFinite(parsed) ? timeFormat.format(new Date(parsed)) + ' KST' : '시각 미제공'
}
export function marketEvidenceStatus(status: string, historical = false): string {
  const label = ({ READY: '정상 관측', STALE: '관측 지연 · 정상 근거에서 제외', ERROR: '수집 실패 · 정상 근거에서 제외',
    WAITING: '첫 관측 수집 대기', DISABLED: '수집 비활성', INSUFFICIENT_DATA: '사용 가능한 관측값 부족',
    INPUT_NOT_PROVIDED: '지표 입력 미제공', AMBIGUOUS_INPUT: '중복 입력 · 상태 확인 필요' } as Record<string, string>)[status] ?? '관측 상태 미확인'
  return historical ? `당시 ${label}` : label
}

/** Extract only the saved environment input; absence is not replaced with a live response. */
export function recordedMarketDomains(regimeInputs: unknown): unknown {
  return object(regimeInputs) && object(regimeInputs.environment) ? regimeInputs.environment.domains : undefined
}

/** Presentation only. Never re-evaluate freshness, rules, or historical results using today's clock. */
export function marketDataEvidence(input: { domains?: unknown; metrics?: unknown }, historical = false): MarketEvidenceView {
  let metrics: unknown[] | undefined
  if (Array.isArray(input.metrics)) metrics = input.metrics
  else if (Array.isArray(input.domains)) {
    const domains = input.domains.filter(object)
    const crypto = domains.filter(domain => domain.id === 'CRYPTO')
    if (crypto.length === 1 && Array.isArray(crypto[0]!.metrics)) metrics = crypto[0]!.metrics
    else if (crypto.length === 0) {
      // Some older response types omitted domain ids but retained the identified metrics.
      const identified = domains.flatMap(domain => Array.isArray(domain.metrics) ? domain.metrics : [])
        .filter(metric => object(metric) && typeof metric.id === 'string' && ids.has(metric.id))
      if (identified.length) metrics = identified
    }
  }
  const note = historical
    ? '이 기록에 저장된 값·상태·경고예요. 현재 자료로 보충하거나 지금 시각으로 지연 여부를 다시 판단하지 않아요. 마지막 값이 있어도 당시 정상 근거에 포함됐다는 뜻은 아니에요.'
    : '같은 평가 입력의 마지막 값과 상태예요. 값이 남아 있어도 지연·수집 실패 등으로 정상 근거에서 제외될 수 있어요. 현재 값 확보와 7일·30일 비교 이력 확보는 별개예요.'
  if (!metrics) return { inputProvided: false, summary: historical ? '당시 시장 입력 미제공 · 마지막 관측 확인 불가' : '시장 입력 미제공 · 마지막 관측 확인 불가',
    note: historical ? `${note} 이전 형식 또는 누락된 입력에서는 관측이 없었는지 판단할 수 없어요.` : `${note} 입력을 받지 못해 수집 대기·실패·지연 중 어느 상태인지 단정하지 않아요.`, rows: [] }
  const rows = marketFields.map(field => {
    const matches = metrics.filter(metric => object(metric) && metric.id === field.id)
    const metric = matches.length === 1 && object(matches[0]) ? matches[0] : undefined
    const status = matches.length > 1 ? 'AMBIGUOUS_INPUT' : !metric ? 'INPUT_NOT_PROVIDED' : nonemptyText(metric.status) ? metric.status : 'UNKNOWN'
    const value = metric && typeof metric.value === 'number' && Number.isFinite(metric.value) ? metric.value : null
    const valueNote = value === null ? '사용할 수 있는 마지막 값이 제공되지 않았어요. 0을 뜻하지 않아요.'
      : status === 'READY' ? '입력에 저장된 관측값이에요. 판단 반영 여부는 위 근거와 함께 확인해요.'
      : `마지막 관측 참고값이에요. ${historical ? '당시' : '현재'} 정상 값이나 사용된 판단 근거로 해석하지 않아요.`
    return { id: field.id, label: metric && nonemptyText(metric.label) ? metric.label : field.label,
      unit: metric && nonemptyText(metric.unit) ? metric.unit : field.unit,
      provider: metric && nonemptyText(metric.provider) ? metric.provider : '출처 미제공',
      status, statusLabel: marketEvidenceStatus(status, historical), value, valueText: marketEvidenceNumber(value), valueNote,
      observedAt: marketEvidenceTime(metric?.periodEnd), receivedAt: marketEvidenceTime(metric?.receivedAt), attemptedAt: marketEvidenceTime(metric?.lastAttemptAt),
      warnings: metric && Array.isArray(metric.warnings) ? metric.warnings.filter((warning): warning is string => typeof warning === 'string') : [] }
  })
  const available = rows.filter(row => row.value !== null).length
  const statuses = [...new Set(rows.map(row => row.status))]
  const retained = available > 0 ? `마지막 수집값 ${available}개 보존됨` : '마지막 수집값 미제공'
  const summary = statuses.length > 1 ? `시장 자료 상태 혼재 · ${retained} · 상태별 확인 필요`
    : ({ STALE: `시장 자료 지연 · ${retained}`, ERROR: `시장 자료 수집 실패 · ${retained}`,
      WAITING: `시장 자료 첫 수집 대기 · ${retained}`, DISABLED: `시장 자료 수집 비활성 · ${retained}`,
      INSUFFICIENT_DATA: `시장 관측값 부족 · ${retained}`, INPUT_NOT_PROVIDED: '시장 지표 입력 미제공 · 관측 상태 확인 불가',
      AMBIGUOUS_INPUT: '시장 중복 입력 · 상태 확인 필요', READY: `시장 마지막 관측값 ${available}개 · 판단 반영 여부는 상위 근거 확인`,
    } as Record<string, string>)[statuses[0]!] ?? `시장 자료 상태 미확인 · ${retained}`
  return { inputProvided: true, summary: `${historical ? '당시 ' : ''}${summary}`, note, rows }
}
