type ZoneKind = 'SUPPORT' | 'RESISTANCE'
interface ZoneObservation {
  lower: number; upper: number; state: string; score: number; distancePercent: number; touchCount: number
}
export function zoneStateLabel(state: string, type: ZoneKind): string {
  return ({ WATCH: '관찰', APPROACH: '접근', TOUCH: '구간 진입', BOUNCE: type === 'SUPPORT' ? '상승 반응' : '하락 반응',
    BREAK: type === 'SUPPORT' ? '지지 이탈' : '저항 돌파', CONFIRMED: type === 'SUPPORT' ? '지지 이탈 확인' : '저항 돌파 확인' } as Record<string, string>)[state] ?? '상태 확인 필요'
}
export function zoneStateHelp(type: ZoneKind, state: string): string {
  const support = type === 'SUPPORT'
  return ({
    WATCH: '관찰: 접근·진입·반응·돌파 조건에 해당하지 않는 관찰 단계예요.',
    APPROACH: '접근: 마지막 마감된 캔들 종가에서 구간 경계까지 거리가 1% 이내예요.',
    TOUCH: '구간 진입: 마지막 마감된 캔들 종가가 가격 범위 안에 있어요. 장중에 한 번 닿았다는 뜻과는 달라요.',
    BOUNCE: `반응: 최근 Pivot 이후 5개 봉 이내이고, 마지막 마감된 캔들 종가가 구간 중심에서 ${support ? '위쪽' : '아래쪽'}으로 0.5 ATR보다 멀리 떨어져 있어요. ATR은 가격 변동폭 지표예요. ${support ? '상승 반응' : '하락 반응'} 조건이지 이후 방향을 보장하지 않아요.`,
    BREAK: `${support ? '지지 이탈' : '저항 돌파'}: 마지막 마감된 캔들 종가가 ${support ? '구간 하단 아래' : '구간 상단 위'}에 있어요.`,
    CONFIRMED: `${support ? '지지 이탈' : '저항 돌파'} 확인: 연속으로 마감된 두 캔들 종가가 ${support ? '구간 하단 아래' : '구간 상단 위'}에 있어요. 이후에도 계속 이어진다는 보장은 아니에요.`,
  } as Record<string, string>)[state] ?? '상태 확인 필요: 현재 조건을 해석할 수 없어요.'
}

export function describeZone(type: ZoneKind, zone: ZoneObservation | null | undefined, context: {
  timeframe: string; unit: string; referencePrice: number | null; asOf: string | null; failed?: boolean
}): string {
  const support = type === 'SUPPORT'
  const name = support ? '지지' : '저항'
  const number = (value: number) => new Intl.NumberFormat('ko-KR', { maximumFractionDigits: 2 }).format(value)
  const meaning = support
    ? '초록색 = 지지 후보. 과거 저점 주변에서 가격이 받쳐질 가능성을 살펴보는 구간이에요.'
    : '붉은색 = 저항 후보. 과거 고점 주변에서 가격 상승이 막힐 가능성을 살펴보는 구간이에요.'
  const warning = '색은 지지·저항의 종류를 구분할 뿐 강도나 매수·매도 신호가 아니에요. 반등·하락을 보장하지 않아요.'
  if (!zone) return `${meaning}\n\n${context.timeframe}에서 표시할 ${name} 후보가 아직 없어요. 데이터 부족 또는 조건에 맞는 확정 Pivot이 없을 수 있으며, ${name}${support ? '가' : '이'} 전혀 없다는 뜻은 아니에요.\n\n${warning}\n카드를 누르면 상세 계산 설명을 볼 수 있어요.`
  const date = context.asOf && !Number.isNaN(Date.parse(context.asOf))
    ? new Intl.DateTimeFormat('ko-KR', { month: '2-digit', day: '2-digit', hour: '2-digit', minute: '2-digit', timeZone: 'Asia/Seoul' }).format(new Date(context.asOf)) + ' KST' : '시각 미확인'
  return [meaning,
    `${context.failed ? '최근 조회 실패: 마지막 성공 자료를 참고로 표시해요.\n' : ''}${context.timeframe} · 범위 ${number(zone.lower)} ~ ${number(zone.upper)} ${context.unit}\n기준: 마지막 마감된 캔들 종가 ${context.referencePrice == null ? '미확인' : number(context.referencePrice) + ' ' + context.unit} · ${date}. 실시간 체결가와 다를 수 있어요.`,
    zoneStateHelp(type, zone.state),
    `가까운: ${support ? '기준 종가 이하' : '기준 종가 이상'}에 중심이 있는 후보 중 중심 가격이 가장 가까운 구간이에요.\n거리 ${zone.distancePercent.toFixed(2)}% = 기준 종가에서 가장 가까운 구간 경계까지의 간격 ÷ 기준 종가 × 100. 구간 안이면 0%예요.`,
    `점수 ${zone.score}/100: 확정 Pivot 수(최대 30)·거래량(20)·가격 반응(20)·최근성(15)·MA120/200 겹침(15)의 합이에요. 확정 Pivot ${zone.touchCount}회는 단순 접촉 횟수가 아니며, 점수도 성공 확률이 아니에요.`,
    '계산: 좌우 2개 봉과 비교한 고점·저점이 오른쪽 2개 봉 마감 후 확정돼요. 비슷한 가격의 Pivot을 묶고 변동성을 반영해 한 줄이 아닌 가격 범위로 표시해요.',
    `${warning}\n클릭하면 Zone 목록과 점수 내역을 볼 수 있어요.`,
  ].join('\n\n')
}

export function zoneHelpSections(text: string): { title: string; body: string }[] {
  const parts = text.split('\n\n')
  if (parts.length !== 7) return parts.map((body, index) => ({ title: ['색상 의미', '현재 상태', '주의사항'][index] ?? '설명', body }))
  return parts.map((body, index) => ({
    title: ['색상 의미', '현재 가격 구간', '현재 상태', '가까운 구간과 거리', 'Zone 점수', '구간을 만드는 방법', '주의사항'][index]!,
    body: index === 5 ? '좌우 2개 봉과 비교한 고점·저점을 확정하고, 비슷한 가격끼리 묶어요. 변동성을 반영한 가격 범위이며 단일 가격선이 아니에요.'
      : index === 6 ? '색과 점수는 매수·매도 신호나 성공 확률이 아니며 반등·하락을 보장하지 않아요. 클릭하면 전체 Zone과 점수 내역을 볼 수 있어요.'
      : body.replace('가까운:', '').replace(' = 기준 종가에서 가장 가까운 구간 경계까지의 간격 ÷ 기준 종가 × 100.', ' (경계까지의 간격 ÷ 기준 종가 × 100).')
          .replace('확정 Pivot 수(최대 30)·거래량(20)·가격 반응(20)·최근성(15)·MA120/200 겹침(15)의 합이에요.', 'Pivot 수·거래량·반응·최근성·이동평균 겹침을 합산한 점수예요.'),
  }))
}
