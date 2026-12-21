import test from 'node:test'
import assert from 'node:assert/strict'
import { recoveryLabel, recoverySections } from '../src/historyRecovery.ts'
const report = { enabled: true, running: true, storageUnavailable: false, collectors: [], note: '과거 값 복구 미지원' }
test('복구 조회를 완전한 데이터 확보라고 표시하지 않는다', () => {
  assert.match(recoveryLabel(report), /일부 지표는 복구 미지원/)
  assert.match(recoveryLabel({ ...report, collectors: [{ status: 'SCANNED', unresolvedWindows: 2 }] }), /미확보 구간/)
})
test('진행·재시도·꺼짐·저장 실패를 구분한다', () => {
  assert.match(recoveryLabel({ ...report, collectors: [{ status: 'RECOVERING' }] }), /보충 중/)
  assert.match(recoveryLabel({ ...report, collectors: [{ status: 'RETRY_WAIT' }] }), /재시도 대기/)
  assert.match(recoveryLabel({ ...report, enabled: false }), /꺼짐/)
  assert.match(recoveryLabel({ ...report, storageUnavailable: true }), /연결 확인/)
})
test('보충 범위와 미지원 지표를 문단 도움말로 안내한다', () => {
  const sections = recoverySections({ ...report, collectors: [{ collector: 'COINGECKO', status: 'UNSUPPORTED', unresolvedWindows: 0 }] })
  assert.equal(sections.length, 4)
  assert.match(sections[1].body, /시장 비중·규모: 과거 조회 미지원/)
  assert.match(sections[2].body, /366일/)
  assert.match(sections[2].body, /7일 비교.*최근 8일/)
  assert.match(sections[2].body, /정산 전 Funding 예상치.*채워지지 않아요/)
})
