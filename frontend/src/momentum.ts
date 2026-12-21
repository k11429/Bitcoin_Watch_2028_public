type MomentumInput = { rsi14: number | null; macdHistogram: number | null }

export function describeMomentum(indicators?: MomentumInput | null) {
  if (!indicators) return { label: '계산 대기', tone: 'neutral', reason: '아직 지표 응답을 받지 못해 판단을 기다리고 있습니다.' }
  const { rsi14: rsi, macdHistogram: histogram } = indicators
  if (rsi !== null && rsi >= 70) return {
    label: 'RSI 과열 구간', tone: 'warning',
    reason: 'RSI 14가 70 이상입니다. 최근 하락폭에 비해 상승폭이 큰 상태이며, 곧 하락한다는 뜻은 아닙니다.',
  }
  if (rsi !== null && rsi <= 30) return {
    label: 'RSI 과매도 구간', tone: 'positive',
    reason: 'RSI 14가 30 이하입니다. 최근 상승폭에 비해 하락폭이 큰 상태이며, 반등이나 매수 기회를 보장하지 않습니다.',
  }
  if (histogram === null) return { label: '데이터 부족', tone: 'neutral', reason: 'MACD 히스토그램이 없어 방향을 판단할 수 없습니다. 데이터 부족은 중립이 아닙니다.' }
  if (histogram > 0) return {
    label: '상승 모멘텀', tone: 'positive',
    reason: 'MACD가 신호선 위에 있습니다. 가격 움직임이 최근 흐름보다 강한 쪽에 있지만, 가격이 하락 중일 때 하락 속도가 둔해져도 표시될 수 있습니다.',
  }
  if (histogram < 0) return {
    label: '하락 모멘텀', tone: 'negative',
    reason: 'MACD가 신호선 아래에 있습니다. 가격 움직임이 최근 흐름보다 약한 쪽에 있지만, 가격이 상승 중일 때 상승 속도가 둔해져도 표시될 수 있습니다.',
  }
  return { label: '중립 모멘텀', tone: 'neutral', reason: 'MACD와 신호선의 차이가 0입니다. 이 비교에서 방향이 구분되지 않는 것이지, 시장 전체가 횡보한다는 뜻은 아닙니다.' }
}

export function momentumPeriod(timeframe: string) {
  const periods: Record<string, { label: string; unit: string; count: number }> = {
    '1m': { label: '1분봉', unit: '분', count: 1 }, '5m': { label: '5분봉', unit: '분', count: 5 },
    '15m': { label: '15분봉', unit: '분', count: 15 }, '1h': { label: '1시간봉', unit: '시간', count: 1 },
    '4h': { label: '4시간봉', unit: '시간', count: 4 }, '1d': { label: '일봉', unit: '일', count: 1 },
    '1w': { label: '주봉', unit: '주', count: 1 }, '1M': { label: '월봉', unit: '개월', count: 1 },
  }
  const period = periods[timeframe]
  const span = (count: number) => period ? `${period.count * count}${period.unit}` : `${count}봉`
  return { label: period?.label ?? timeframe, fast: span(12), slow: span(26), signal: span(9), rsi: span(14) }
}
