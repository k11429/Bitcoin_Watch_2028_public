export interface RecoveryState {
  collector: string; cursorAt: string | null; nextAttemptAt: string | null; status: string
  recoveredPoints: number; unresolvedWindows: number
}
export interface RecoveryReport {
  enabled: boolean; running: boolean; storageUnavailable: boolean; collectors: RecoveryState[]; note: string
}
export function recoveryLabel(report: RecoveryReport): string {
  if (!report.enabled || !report.running) return '과거 자료 자동 보충 꺼짐'
  if (report.storageUnavailable) return '과거 자료 보충 · 저장소 연결 확인 필요'
  if (report.collectors.some(s => s.status === 'RETRY_WAIT')) return '과거 자료 보충 · 재시도 대기'
  if (report.collectors.some(s => s.status === 'RECOVERING' || s.status === 'PENDING')) return '과거 자료 보충 중'
  if (report.collectors.some(s => s.unresolvedWindows > 0)) return '과거 자료 조회 완료 · 미확보 구간 있음'
  return '과거 자료 조회 완료 · 일부 지표는 복구 미지원'
}
export function recoverySections(report: RecoveryReport) {
  const labels: Record<string, string> = { FRED_VIX: 'VIX', FRED_YIELD: '미국 금리', COINMETRICS: 'MVRV·온체인',
    COINGECKO: '시장 비중·규모', BINANCE_FUTURES: 'Binance 파생', BYBIT: 'Bybit 파생' }
  const states: Record<string, string> = { PENDING: '보충 대기', RECOVERING: '보충 중', SCANNED: '구간 조회 완료',
    RETRY_WAIT: '실패 · 자동 재시도 대기', UNSUPPORTED: '과거 조회 미지원', DISABLED: '수집 꺼짐' }
  return [
    { title: '자동으로 이어받기', body: '서버가 다시 연결되면 저장된 진행 위치부터 구간별로 조회해요. 실패한 구간은 재시도하고 기존 최신 시세는 덮어쓰지 않아요.' },
    { title: '지표별 진행 상태', body: report.collectors.map(s => `${labels[s.collector] ?? s.collector}: ${states[s.status] ?? s.status}${s.unresolvedWindows ? ` · 미확보 ${s.unresolvedWindows}구간` : ''}`).join('\n') },
    { title: '자동 조회 범위', body: 'OI는 7일 비교를 위해 최근 8일의 같은 원천·수량 기준 자료를 점검하고 빈 구간을 추가 수집해요. 중단 구간은 일별 자료 최근 366일, 파생 자료 최근 28일 안에서 보충해요. 정산 전 Funding 예상치의 과거 공백은 이 기능으로 채워지지 않아요. 원천에 없는 값은 만들지 않아요.' },
    { title: '복구할 수 없는 내용', body: report.note },
  ]
}
