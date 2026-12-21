import { trendScoreHelp } from './trend.ts'

export type RegimeTerm = 'DERIVATIVES' | 'VIX' | 'MVRV' | 'DIRECTION'
export interface RegimeTextPart { text: string; term?: RegimeTerm }

// Keep the original sentence intact; only known, standalone terms become help triggers.
export function regimeTextParts(text: string, vixHelp: 'all' | 'first' | 'none' = 'all'): RegimeTextPart[] {
  const pattern = /(?<![A-Za-z])(?:Funding\s*[·/]\s*OI|Funding|OI|VIX|MVRV)(?![A-Za-z])|미결제약정|가격 방향|(?:상승|하락) 조건 우세(?:\(높음\))?|중립·조건 혼재|강한 상승 추세|강한 하락 추세|상승 추세|하락 추세|횡보·방향 혼재|방향 판단 보류/g
  const parts: RegimeTextPart[] = []
  let start = 0
  let vixSeen = false
  for (const match of text.matchAll(pattern)) {
    const index = match.index!
    if (index > start) parts.push({ text: text.slice(start, index) })
    const token = match[0]
    const term: RegimeTerm = token === 'VIX' || token === 'MVRV' ? token
      : /Funding|OI|미결제약정/.test(token) ? 'DERIVATIVES' : 'DIRECTION'
    if (term === 'VIX') {
      parts.push(vixHelp === 'none' || vixHelp === 'first' && vixSeen ? { text: token } : { text: token, term })
      vixSeen = true
    } else parts.push({ text: token, term })
    start = index + token.length
  }
  if (start < text.length) parts.push({ text: text.slice(start) })
  return parts
}

export function regimeTermHelp(term: RegimeTerm, direction: string) {
  if (term === 'DERIVATIVES') return {
    label: 'Funding·OI · 선물 자금조달비율과 미결제약정',
    sections: [
      { title: 'Funding은 무엇인가요?', body: '무기한 선물 가격이 현물 가격과 크게 벌어지지 않도록 롱·숏 보유자 사이에서 주고받는 자금조달비율이에요. 양수이면 롱이 숏에게, 음수이면 숏이 롱에게 지급해요.' },
      { title: 'OI는 무엇인가요?', body: 'Open Interest(미결제약정)는 아직 종료되지 않은 선물 계약 규모예요. 거래량이나 미체결 주문 수와 달라요. OI 증가만으로 신규 롱 또는 숏 유입을 확정할 수 없어요.' },
      { title: '이 앱의 계산 방법', body: '주기와 관측 연속성이 확인된 최근 확정 정산 비율 × 100 × 8 ÷ 정산 간격(시간)으로 Funding을 8시간 기준 %로 비교해요. OI는 BTC 수량으로 맞추고, 같은 시각의 1시간 변화율 = (종료 수량 ÷ 시작 수량 − 1) × 100을 봐요. Funding 주기·관측이 미확인이면 환산·경고 판단만 보류해요.' },
      { title: '종합 Regime에서의 역할', body: '가격·OI 패턴과 독립 Funding 경고를 함께 표시해요. 초기 기준은 가격 ±0.5%, OI ±1%, Funding ±0.03%/8시간이며 기존 기준을 유지해요. 가격 상승·OI 증가와 음수 Funding 편향도 공존할 수 있어요. 유효한 경고 중 가장 높은 수준만 위험에 반영해요.' },
      { title: '주의사항', body: '다음 Funding 예측이나 개인 계정 포지션을 보는 것이 아니에요. OI 감소만으로 강제 청산과 자발적 종료를 구분할 수 없고, 쏠림도 가격 반전이나 매매 신호를 확정하지 않아요.' },
    ],
  }
  if (term !== 'DIRECTION') return null
  const meaning: Record<string, string> = {
    '중립·조건 혼재': '종합 방향 점수가 40 이상·60 미만인 중간 구간이에요. 방향 조건이 중립에 가깝거나 기간별 상승·하락 근거가 상쇄될 수 있어요. 가격이 움직이지 않거나 모든 기간이 횡보한다는 뜻은 아니에요.',
    '상승 조건 우세(높음)': '종합 방향 점수가 80 이상인 구간이에요. ‘높음’은 상승 방향의 조건이 우세한 점수 구간이지, 실제 상승폭이나 앞으로의 상승 확률이 높다는 뜻은 아니에요.',
    '상승 조건 우세': '종합 방향 점수가 60 이상·80 미만인 구간이에요. 상승 방향의 조건이 우세하지만 실제 상승폭이 크거나 조정·하락이 없다는 뜻은 아니에요.',
    '하락 조건 우세': '종합 방향 점수가 20 이상·40 미만인 구간이에요. 하락 방향의 조건이 우세하지만 실제 하락폭이 크다는 뜻은 아니며 반등 가능성을 배제하지 않아요.',
    '하락 조건 우세(높음)': '종합 방향 점수가 20 미만인 구간이에요. ‘높음’은 하락 방향의 조건이 우세한 점수 구간이지, 실제 하락폭이나 앞으로의 하락 확률이 높다는 뜻은 아니에요.',
  }
  // Older stored summaries keep their original words; explain their score without rewriting the snapshot.
  const legacy: Record<string, string> = { '횡보·방향 혼재': '중립·조건 혼재', '강한 상승 추세': '상승 조건 우세(높음)',
    '상승 추세': '상승 조건 우세', '하락 추세': '하락 조건 우세', '강한 하락 추세': '하락 조건 우세(높음)' }
  return {
    label: `가격 방향 · ${direction}`,
    sections: [
      { title: '현재 표시의 의미', body: meaning[legacy[direction] ?? direction] ?? '필수 추세 자료가 부족하거나 상태를 확인할 수 없어 방향 판단을 보류해요. 자료 부족을 횡보나 중립으로 간주하지 않아요.' },
      { title: '어떤 기간을 보나요?', body: 'Binance BTCUSDT의 4시간봉·일봉·주봉에서 마감된 캔들만 사용해요. 차트에서 선택한 분봉·월봉에 따라 이 종합 방향의 기준이 바뀌지는 않아요.' },
      { title: '어떻게 계산하나요?', body: `${trendScoreHelp} 각 주기는 50점에서 시작하고 4시간 25% + 일봉 45% + 주봉 30%로 합쳐요.` },
      { title: '실제 변화·자료 충분성과 다른 점', body: '가격 방향 · 주기별 근거에서 종가·MA120 변화율과 변동성 대비 기울기를 별도로 봐요. 10봉 비교는 4시간봉 40시간·일봉 10일·주봉 10주로 서로 달라 합산하지 않아요. 데이터 확보율은 계산 가능한 배점 비중이며 실제 변화 크기와도 달라요.' },
      { title: '주의사항', body: '점수는 상승 확률이나 수익률이 아니에요. 중립·조건 혼재에서도 급등락할 수 있어요. Funding·OI와 VIX는 위험 참고, MVRV는 가치 참고로 따로 보며 상승 조건 우세와 높은 위험이 공존할 수 있어요. 현재 분류는 매수·매도 Signal이 아니에요.' },
    ],
  }
}
