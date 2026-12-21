export interface EnvironmentHelpMetric {
  value: number | null
  status: string
  periodEnd?: string | null
}

const labels: Record<string, string> = {
  VIX: 'VIX · 미국 증시 예상 변동성',
  MVRV: 'BTC MVRV · 시장가치/실현가치 비율',
}

export function environmentTerm(id: string) { return labels[id] }
export function domainHelpMetric(id: string) { return id === 'MACRO' ? 'VIX' : id === 'ONCHAIN' ? 'MVRV' : null }

export function environmentMetricHelp(id: string, metric?: EnvironmentHelpMetric) {
  const label = environmentTerm(id)
  if (!label) return null
  const value = metric?.value
  const valid = metric?.status === 'READY' && value != null && Number.isFinite(value)
    && (id === 'MVRV' ? value > 0 : value >= 0)
  const formatted = valid ? new Intl.NumberFormat('ko-KR', { maximumFractionDigits: 2 }).format(value) : ''
  const observation = metric?.periodEnd ? new Date(metric.periodEnd) : null
  const date = observation && Number.isFinite(observation.getTime())
    ? ` 관측 구간 종료 ${observation.toISOString().slice(0, 10)} UTC 기준이며 실시간 값은 아니에요.` : ''
  const unavailable = '정상적으로 사용할 수 있는 최신 값이 없어 현재 구간 해석을 보류해요. 아래 내용은 지표 자체의 설명이에요.'
  const sections = id === 'VIX' ? [
    { title: '어떤 지표인가요?', body: '미국 S&P 500 지수가 앞으로 30일 동안 얼마나 흔들릴 것으로 예상되는지 나타내요. 흔히 공포지수라고 부르지만, 상승·하락 방향이 아닌 변동성의 크기예요.' },
    { title: '어떻게 계산하나요?', body: 'Cboe가 S&P 500 옵션 가격을 종합해 산출해요. 향후 30일 예상 변동성을 연율로 표시하므로 VIX 20은 다음 달 20% 하락한다는 뜻이 아니에요.' },
    { title: '현재 값은 어떤 뜻인가요?', body: valid ? `VIX ${formatted}: ${value < 20 ? '앱의 20 미만 구간으로, 상대적으로 낮은 예상 변동성으로 분류해요.' : value < 30 ? '앱의 20 이상·30 미만 구간으로, 변동성 주의로 분류해요.' : '앱의 30 이상 구간으로, 높은 예상 변동성으로 분류해요.'}${date}` : unavailable },
    { title: 'BTC 분석에서 보는 이유', body: '미국 주식시장의 불안 정도를 거시 위험의 참고 자료로 봐요. BTC 자체의 변동성이나 BTC 하락 확률을 측정하는 지표는 아니에요.' },
    { title: '주의사항 · 데이터 출처', body: '20·30은 이 앱의 초기 구분 기준이며 매매 신호나 안전 보장이 아니에요. Cboe 일별 종가를 우선 사용하고, 조회 실패 시 FRED 자료로 전환해요.' },
  ] : [
    { title: '어떤 지표인가요?', body: '현재 BTC 시장가치가 온체인 이동 가격을 기준으로 평가한 가치의 몇 배인지 보여줘요. MVRV는 Market Value to Realized Value의 약자예요.' },
    { title: '어떻게 계산하나요?', body: 'MVRV = 시장 시가총액 ÷ 실현 시가총액. 실현 시가총액은 각 코인을 마지막으로 이동했을 당시 가격으로 평가해 합한 값이에요. 실제 매수 원가와는 다를 수 있어요.' },
    { title: '현재 값은 어떤 뜻인가요?', body: valid ? `MVRV ${formatted}배: 시장가치가 실현가치의 약 ${formatted}배예요. ${value < 1 ? '앱의 1 미만 구간으로, 시장가치가 실현가치보다 낮아요.' : value < 3 ? '앱의 1 이상·3 미만 구간이에요.' : '앱의 3 이상 구간으로, 두 가치의 차이가 커진 상태로 분류해요.'}${date}` : unavailable },
    { title: '숫자 예시와 활용', body: '예를 들어 2배는 시장가치가 실현가치의 두 배라는 뜻이에요. 모든 보유자의 수익률이 100%라는 뜻은 아니에요. BTC의 가치·사이클 환경을 살피는 참고 지표로 사용해요.' },
    { title: '주의사항 · 데이터 출처', body: '1·3은 이 앱의 초기 구분 기준이에요. 1 미만이어도 바닥·매수 기회가 확정되지 않고, 3 이상이어도 즉시 하락을 뜻하지 않아요. Coin Metrics의 일별 CapMVRVCur를 사용해요.' },
  ]
  return { label, sections, text: sections.map(section => `${section.title}\n${section.body}`).join('\n\n') }
}
