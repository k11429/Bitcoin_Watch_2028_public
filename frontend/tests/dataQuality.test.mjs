import test from 'node:test'
import assert from 'node:assert/strict'
import { dataQualityLabel, dataQualityHelp, environmentCoverageHelp, trendCoverageHelp, helpPosition } from '../src/dataQuality.ts'

test('정상은 매매 근거가 아니라 데이터 상태로 표시한다', () => {
  assert.equal(dataQualityLabel('READY'), '데이터 정상')
  assert.match(dataQualityHelp('READY'), /값이 오르거나 내려도/)
  assert.match(dataQualityHelp('READY'), /매수·매도 신호가 아니/)
})
test('부족·오류·지연·비활성 상태를 정상과 구분해 설명한다', () => {
  for (const status of ['PARTIAL', 'WAITING', 'ERROR', 'STALE', 'DISABLED', 'GAPPED', 'INSUFFICIENT_DATA']) {
    assert.notEqual(dataQualityLabel(status), '데이터 정상')
    assert.match(dataQualityHelp(status), /데이터 상태 표시/)
  }
  assert.match(dataQualityHelp('ERROR'), /이전 값은 참고용/)
  assert.match(dataQualityHelp('STALE'), /최신 분석에 사용하지/)
  assert.equal(dataQualityLabel('NEW_UNKNOWN_STATUS'), '상태 확인 필요')
})
test('환경 지표 개수 비율과 추세 배점 비중을 구분한다', () => {
  assert.match(environmentCoverageHelp, /2개 중 2개.*100%.*1개.*50%/)
  assert.match(trendCoverageHelp, /배점 비중/)
  assert.match(trendCoverageHelp, /4시간·일봉·주봉/)
  for (const text of [environmentCoverageHelp, trendCoverageHelp]) assert.match(text, /상승 확률이 아니/)
})
test('설명은 아래쪽에 배치하고 오른쪽 화면 경계를 넘지 않는다', () => {
  assert.deepEqual(helpPosition({ left: 800, top: 100, bottom: 124 }, 340, 100, 1000, 800), { left: 652, top: 132 })
})
test('화면 하단에서는 위에 배치하며 좁은 화면에서도 여백을 지킨다', () => {
  assert.deepEqual(helpPosition({ left: 2, top: 650, bottom: 680 }, 340, 160, 360, 720), { left: 8, top: 482 })
  assert.deepEqual(helpPosition({ left: 0, top: 0, bottom: 24 }, 304, 184, 320, 200), { left: 8, top: 8 })
})
