import test from 'node:test'
import assert from 'node:assert/strict'
import { describeZone, zoneStateHelp, zoneStateLabel, zoneHelpSections } from '../src/zoneHelp.ts'

const context = { timeframe: '1h', unit: 'USDT', referencePrice: 100, asOf: '2026-09-08T13:00:00Z' }
const zone = { lower: 98, upper: 99, score: 65, distancePercent: 1, state: 'APPROACH', touchCount: 3 }
test('색은 종류이고 매매 신호가 아니며 마지막 마감된 캔들 기준을 명시한다', () => {
  for (const [type, color] of [['SUPPORT', '초록색'], ['RESISTANCE', '붉은색']]) {
    const help = describeZone(type, zone, context)
    assert.match(help, new RegExp(`${color} =`))
    assert.match(help, /강도나 매수·매도 신호가 아니/)
    assert.match(help, /마지막 마감된 캔들 종가 100 USDT/)
    assert.match(help, /실시간 체결가와 다를/)
    assert.match(help, /KST/)
  }
})
test('가까운 후보 선정은 중심, 표시 거리는 경계 기준임을 구분한다', () => {
  const help = describeZone('SUPPORT', zone, context)
  assert.match(help, /중심 가격이 가장 가까운/)
  assert.match(help, /거리 1.00%.*구간 경계/)
  assert.match(help, /65\/100/)
  assert.match(help, /확정 Pivot 3회는 단순 접촉 횟수가 아니/)
  assert.match(help, /성공 확률이 아니/)
})
test('저항의 하락 반응과 돌파를 지지 반등·이탈과 구분한다', () => {
  assert.equal(zoneStateLabel('BOUNCE', 'RESISTANCE'), '하락 반응')
  assert.equal(zoneStateLabel('CONFIRMED', 'SUPPORT'), '지지 이탈 확인')
  assert.equal(zoneStateLabel('CONFIRMED', 'RESISTANCE'), '저항 돌파 확인')
  assert.match(zoneStateHelp('RESISTANCE', 'CONFIRMED'), /연속으로 마감된 두 캔들.*상단 위/)
  assert.match(zoneStateHelp('SUPPORT', 'BREAK'), /하단 아래/)
  assert.match(zoneStateHelp('RESISTANCE', 'BOUNCE'), /아래쪽.*0.5 ATR보다/)
})
test('6개 상태와 미확인 상태를 설명하고 범위 안 거리는 0으로 유지한다', () => {
  for (const state of ['WATCH', 'APPROACH', 'TOUCH', 'BOUNCE', 'BREAK', 'CONFIRMED']) {
    assert.doesNotMatch(zoneStateHelp('SUPPORT', state), /상태 확인 필요/)
  }
  assert.match(zoneStateHelp('SUPPORT', 'UNKNOWN'), /상태 확인 필요/)
  assert.match(describeZone('SUPPORT', { ...zone, distancePercent: 0, state: 'TOUCH' }, context), /거리 0.00%/)
  assert.match(zoneStateHelp('SUPPORT', 'TOUCH'), /장중에 한 번 닿았다는 뜻과는 달라/)
})
test('후보 없음과 조회 실패를 정상 관측처럼 설명하지 않는다', () => {
  assert.match(describeZone('RESISTANCE', null, context), /저항이 전혀 없다는 뜻은 아니/)
  assert.match(describeZone('SUPPORT', zone, { ...context, failed: true, unit: 'KRW', timeframe: '1M' }), /최근 조회 실패/)
  assert.match(describeZone('SUPPORT', zone, { ...context, unit: 'KRW', timeframe: '1M' }), /1M · 범위 98 ~ 99 KRW/)
})
test('긴 Zone 설명을 제목이 있는 문단으로 나누고 핵심 숫자를 유지한다', () => {
  const sections = zoneHelpSections(describeZone('SUPPORT', zone, context))
  assert.equal(sections.length, 7)
  assert.equal(sections[0].title, '색상 의미')
  assert.equal(sections[1].title, '현재 가격 구간')
  assert.match(sections[1].body, /98 ~ 99 USDT/)
  assert.match(sections[4].body, /65\/100/)
  assert.match(sections[6].body, /성공 확률이 아니/)
  assert.equal(zoneHelpSections(describeZone('SUPPORT', null, context)).length, 3)
})
