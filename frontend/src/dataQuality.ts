export function dataQualityLabel(status: string): string {
  return ({ READY: '데이터 정상', PARTIAL: '일부 데이터 부족', WAITING: '수집 대기', ERROR: '수집 오류',
    STALE: '데이터 지연', DISABLED: '수집 꺼짐', GAPPED: '봉 누락·중복', INSUFFICIENT_DATA: '데이터 부족' } as Record<string, string>)[status] ?? '상태 확인 필요'
}

export function dataQualityHelp(status: string): string {
  const detail = ({
    READY: '분석에 필요한 데이터가 있고, 해당 지표의 기간·신선도 기준을 통과한 상태예요. 값이 오르거나 내려도 데이터가 정상이면 이 표시는 유지돼요.',
    PARTIAL: '일부 데이터만 사용할 수 있어요. 누락되거나 오래된 항목은 제외하고, 가능한 범위만 분석해요.',
    WAITING: '아직 첫 수집 결과를 기다리고 있어요.',
    ERROR: '최근 수집이나 데이터 확인에 실패했어요. 남아 있는 이전 값은 참고용이며 정상 분석에서 제외해요.',
    STALE: '관측 날짜 또는 수신 시각이 허용 범위를 벗어났어요. 값이 보여도 최신 분석에 사용하지 않아요.',
    DISABLED: '설정에서 이 데이터의 수집을 꺼둔 상태예요.',
    GAPPED: '필요한 봉에 누락이나 중복이 있어 정상적인 계산에 사용할 수 없어요.',
    INSUFFICIENT_DATA: '필요한 데이터 양이나 유효한 관측이 부족해 판단을 보류해요.',
  } as Record<string, string>)[status] ?? '현재 데이터 상태를 확인할 수 없어요.'
  return `${detail} 데이터 상태 표시이며 상승·하락 전망이나 매수·매도 신호가 아니에요.`
}

export const environmentCoverageHelp = '데이터 확보율은 이 영역의 지표 중 정상적으로 사용할 수 있는 지표의 비율이에요. 예: 거시 지표 2개 중 2개 정상이면 100%, 1개 정상이면 50%예요. 분석 정확도나 상승 확률이 아니에요.'
export const trendCoverageHelp = '추세 데이터 확보율은 계산 가능한 항목의 배점 비중이에요. 주기별로 사용할 수 있는 항목의 최대 배점 합 ÷ 전체 최대 배점 50 × 100으로 계산해요. 전체 값은 4시간·일봉·주봉에 각각 25%·45%·30%를 반영해요. 단순한 봉 개수 비율이나 방향 점수, 분석 정확도, 상승 확률이 아니에요. 방향 조건의 자료 충분성과 실제 변화값의 계산 가능 여부는 별도로 확인해요.'

export function helpPosition(anchor: { left: number; top: number; bottom: number }, width: number, height: number, viewportWidth: number, viewportHeight: number) {
  return {
    left: Math.max(8, Math.min(anchor.left, viewportWidth - width - 8)),
    top: Math.max(8, Math.min(anchor.bottom + 8 + height <= viewportHeight - 8 ? anchor.bottom + 8 : anchor.top - height - 8, viewportHeight - height - 8)),
  }
}
