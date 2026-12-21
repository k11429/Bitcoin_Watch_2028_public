export interface ZoneEvent {
  id: string; zoneId: string; zoneVersion: string; ruleVersion: string
  provider: string; symbol: string; timeframe: string; type: 'SUPPORT' | 'RESISTANCE'
  lower: number; upper: number; firstPivotTime: string; pivotConfirmedAt: string; zonePivotTimes?: string[]
  crossingCandleOpenTime: string; crossingClose: number; occurredAt: string
  evidenceAvailableAt: string; firstDetectedAt: string; historicalReconstruction: boolean
  state: 'BREAK' | 'CONFIRMED' | 'INVALIDATED' | 'EXPIRED'
  confirmedAt: string | null; invalidatedAt: string | null; expiredAt: string | null
  evaluatedThrough: string; quality: string; explanation: string
}

export function zoneEventLabel(event: Pick<ZoneEvent, 'type' | 'state' | 'quality'>): string {
  const action = event.type === 'SUPPORT' ? '지지 이탈' : '저항 돌파'
  if (event.state === 'EXPIRED') return `${action} · 추적 범위 종료`
  if (event.state === 'INVALIDATED') return `${action} · 경계 안쪽 복귀`
  if (event.quality === 'REVISED_CANDLE') return `${action} · 근거 정정 확인 필요`
  if (event.quality !== 'READY') return `${action} · 봉 누락 확인 필요`
  return `${action} · ${event.state === 'CONFIRMED' ? '2개 캔들 연속 확인' : '첫 마감 확인'}`
}

export function zoneEventExplanation(text: string): string {
  return text.replace(/미확정[ \t]*(?:봉|캔들)/g, '진행 중인 캔들')
    .replace(/확정(?:된)?[ \t]*(?:봉|캔들)|마감된 봉/g, '마감된 캔들')
}

export function visibleZoneEvents(events: ZoneEvent[], limit = 3): ZoneEvent[] {
  const active = (event: ZoneEvent) => event.state === 'BREAK' || event.state === 'CONFIRMED'
  return [...events].sort((left, right) => Number(active(right)) - Number(active(left))
    || Date.parse(right.occurredAt) - Date.parse(left.occurredAt) || left.id.localeCompare(right.id)).slice(0, limit)
}

export function zoneEventQualityLabel(quality: string): string {
  const labels: Record<string, string> = {
    READY: '최근 지지 이탈·저항 돌파', ERROR: '지지·저항 기록 확인 실패',
    INSUFFICIENT_DATA: '지지·저항 기록 · 분석 자료 부족', UNSUPPORTED: '지지·저항 기록 · 미지원',
    PARTIAL: '지지·저항 기록 · 일부 근거 확인 필요', NOT_EVALUATED: '지지·저항 기록 · 분석 대기',
  }
  return Object.hasOwn(labels, quality) ? labels[quality] ?? '지지·저항 기록 · 상태 확인 필요'
    : '지지·저항 기록 · 상태 확인 필요'
}
