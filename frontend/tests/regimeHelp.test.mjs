import test from 'node:test'
import assert from 'node:assert/strict'
import { regimeTextParts, regimeTermHelp } from '../src/regimeHelp.ts'

test('거시 요약의 첫 VIX만 도움말로 남기고 다른 위치는 원문으로 유지한다', () => {
  const macro = 'VIX 20/30 기준, VIX 상태 참고'
  const other = 'Funding·OI, VIX 30 이상 · VIX 20 이상, MVRV'
  const first = regimeTextParts(macro, 'first')
  const none = regimeTextParts(other, 'none')
  assert.equal(first.map(part => part.text).join(''), macro)
  assert.equal(none.map(part => part.text).join(''), other)
  assert.equal(first.filter(part => part.term === 'VIX').length, 1)
  assert.equal(none.filter(part => part.term === 'VIX').length, 0)
  assert.deepEqual(none.filter(part => part.term).map(part => part.term), ['DERIVATIVES', 'MVRV'])
  assert.equal(regimeTextParts(macro, 'first').filter(part => part.term === 'VIX').length, 1)
})

test('문장·숫자·공백은 유지하고 요청한 용어만 설명 대상으로 분리한다', () => {
  const text = 'Funding·OI +1%, VIX 30 이상 · MVRV 1~3 구간, 가격 방향 횡보·방향 혼재'
  const parts = regimeTextParts(text)
  assert.equal(parts.map(p => p.text).join(''), text)
  assert.deepEqual(parts.filter(p => p.term).map(p => p.term), ['DERIVATIVES','VIX','MVRV','DIRECTION','DIRECTION'])
  assert.equal(parts.filter(p => p.text === 'Funding·OI').length, 1)
})
test('Funding과 OI 단독 표기 및 미결제약정은 같은 설명을 사용한다', () => {
  const parts = regimeTextParts('Funding / OI, Funding, OI, 미결제약정')
  assert.equal(parts.filter(p => p.term === 'DERIVATIVES').length, 4)
  assert.equal(regimeTextParts('COINMETRICS CapMVRVCur AVOID').filter(p => p.term).length, 0)
  assert.equal(regimeTextParts('').length, 0)
})
test('Funding·OI 설명은 확정치·정규화 단위·해석 한계를 명시한다', () => {
  const guide = regimeTermHelp('DERIVATIVES', '')
  const text = guide.sections.map(s=>s.body).join('\n')
  assert.equal(guide.sections.length, 5)
  for (const expected of [/미결제약정/, /미체결 주문 수와 달라/, /최근 확정 정산/, /BTC 수량/, /8시간/, /강제 청산과 자발적 종료/, /매매 신호를 확정하지/]) assert.match(text, expected)
  for (const expected of [/관측 연속성이 확인/, /환산·경고 판단만 보류/, /독립 Funding 경고/, /기존 기준을 유지/, /공존할 수 있어/]) assert.match(text, expected)
})
test('중립 설명은 40~60 미만 구간·기간 혼재·차트 주기와의 차이를 명시한다', () => {
  const guide = regimeTermHelp('DIRECTION', '중립·조건 혼재')
  const text = guide.sections.map(s=>s.body).join('\n')
  for (const expected of [/40 이상·60 미만/, /모든 기간이 횡보한다는 뜻은 아니/, /4시간봉·일봉·주봉/, /25%.*45%.*30%/, /선택한 분봉·월봉/, /상승 확률이나 수익률이 아니/]) assert.match(text, expected)
})
test('각 추세 구간과 판단 보류의 설명을 구분한다', () => {
  for (const [label, expected] of [['상승 조건 우세(높음)',/80 이상/], ['상승 조건 우세',/60 이상·80 미만/], ['하락 조건 우세',/20 이상·40 미만/], ['하락 조건 우세(높음)',/20 미만/], ['방향 판단 보류',/판단을 보류/]]) {
    assert.match(regimeTermHelp('DIRECTION', label).sections[0].body, expected)
    assert.equal(regimeTextParts(label)[0].term, 'DIRECTION')
  }
  assert.equal(regimeTermHelp('VIX', ''), null)
})

test('새 방향 설명은 점수·실제 변화·확보율과 서로 다른 10봉 기간을 구분한다', () => {
  for (const direction of ['상승 조건 우세(높음)', '하락 조건 우세(높음)']) {
    const text = regimeTermHelp('DIRECTION', direction).sections.map(s => s.body).join('\n')
    for (const expected of [/0이면 하락.*50이면 중립.*100이면 상승/, /단순히 찬성하는 지표 개수/, /거래량 보조와 ATR 급증 조정/, /실제 변화 크기/, /40시간.*10일.*10주/, /합산하지/, /배점 비중/]) assert.match(text, expected)
    const parts = regimeTextParts(direction)
    assert.equal(parts.length, 1)
    assert.equal(parts[0].text, direction)
  }
})

test('이전 저장 문장의 추세 표기는 원문을 보존하고 점수의 한계를 설명한다', () => {
  for (const legacy of ['강한 상승 추세', '상승 추세', '하락 추세', '강한 하락 추세', '횡보·방향 혼재']) {
    assert.equal(regimeTextParts(legacy).map(part => part.text).join(''), legacy)
    assert.match(regimeTermHelp('DIRECTION', legacy).sections[0].body, /방향 점수/)
  }
})
