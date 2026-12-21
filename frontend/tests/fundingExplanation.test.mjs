import test from 'node:test'
import assert from 'node:assert/strict'
import { createSSRApp } from 'vue'
import { renderToString } from 'vue/server-renderer'
import { createServer } from 'vite'
import { fundingExplanationView } from '../src/signalExplanation.ts'

const fixture = (patch={}) => ({ id:'DERIVATIVES:BINANCE_FUTURES:FUNDING',label:'Binance Futures Funding',status:'EXCLUDED',
  observed:'8시간 환산 미확인% · 원천 요율 0.01% · 정산 주기 미확인시간',
  criterion:'원천 정산 주기 1~24시간·8시간 환산율, 수신 3분 이내·정산 주기+30분 이내, 품질 READY 필요 · 파생 확보율 25%',
  detail:'미반영: Funding 품질 UNVERIFIED_INTERVAL, 정산 주기·연속 관측 인증 미완료 · 출처 https://fapi.binance.com · Funding 품질 UNVERIFIED_INTERVAL · 원천 안내: Funding 판단 보류 · 해당 정산 구간의 주기 적용 근거가 없어요. 현재 주기를 과거에 소급하지 않아요.',
  observedAt:'2026-09-21T08:00:00Z',receivedAt:'2026-09-21T13:40:00Z',...patch })

test('원천 요율 수집과 회차 주기 검증을 구분하고 누락 값에 단위를 붙이지 않는다',()=>{
  const view=fundingExplanationView(fixture())
  assert.equal(view.rawRate,'0.01');assert.equal(view.normalizedRate,null);assert.equal(view.intervalHours,null)
  assert.equal(view.statusLabel,'정산 주기 검증 대기');assert.match(view.reason,/정산 요율은 받았지만/)
  assert.match(view.reason,/점수 반영은 검증 후/)
})
test('주기 충돌은 단순 기록 축적 대기로 안내하지 않는다',()=>{
  const item=fixture();item.detail+=' 같은 적용 구간의 주기 정보가 충돌해 환산을 보류해요.'
  const view=fundingExplanationView(item)
  assert.equal(view.statusLabel,'정산 주기 기록 확인 필요');assert.match(view.reason,/서로 맞지 않아/)
})
test('다른 제외 원인이 우선하면 뒤쪽 UNVERIFIED_INTERVAL로 덮지 않는다',()=>{
  for (const reason of ['마지막 수신 후 3분 초과','원천 상태 ERROR','원천 상태 STALE','BTCUSDT 자료가 아님','수신 시각 누락 또는 평가 시각보다 미래']) {
    const view=fundingExplanationView(fixture({detail:`미반영: ${reason} · 출처 https://fapi.binance.com · Funding 품질 UNVERIFIED_INTERVAL`}))
    assert.equal(view.awaitingInterval,false);assert.doesNotMatch(view.reason,/정산 요율은 받았지만/)
  }
})
test('누락 원천 요율을 수집 성공이나 0으로 표시하지 않는다',()=>{
  const view=fundingExplanationView(fixture({observed:'8시간 환산 미확인% · 원천 요율 미확인% · 정산 주기 미확인시간'}))
  assert.equal(view.rawRate,null);assert.doesNotMatch(view.reason,/요율은 받았지만/)
})
test('실제 0·음수·미세한 값과 확인된 주기를 정밀 문자열 그대로 유지한다',()=>{
  for(const rate of ['0','-0.01','+0.01','0.000000000000001','1e-12']){
    const view=fundingExplanationView(fixture({status:'ELIGIBLE',observed:`8시간 환산 ${rate}% · 원천 요율 ${rate}% · 정산 주기 8시간`,detail:'반영 가능 · Funding 품질 READY'}))
    assert.equal(view.rawRate,rate);assert.equal(view.normalizedRate,rate);assert.equal(view.intervalHours,'8')
    assert.equal(view.statusLabel,'반영 가능');assert.match(view.reason,/검증을 통과/)
  }
})
test('가격OI·거시·위험 항목에는 적용하지 않고 입력을 수정하지 않는다',()=>{
  const item=fixture(),copy=structuredClone(item)
  assert.ok(fundingExplanationView(Object.freeze(item)));assert.deepEqual(item,copy)
  for(const id of ['DERIVATIVES:BINANCE_FUTURES:PRICE_OI','DERIVATIVES:BINANCE_FUTURES:POSITIVE_FUNDING_EXTREME','ENVIRONMENT:VIX','DERIVATIVES:OTHER:FUNDING'])assert.equal(fundingExplanationView({...item,id}),null)
  assert.ok(fundingExplanationView({...item,id:'DERIVATIVES:BYBIT:FUNDING'}))
})
test('Vue 기본 표시에는 쉬운 설명, 접은 상세에는 원래 기준·품질·출처를 보존한다',async()=>{
  const server=await createServer({server:{middlewareMode:true,hmr:false,ws:false}})
  try{
    const {default:component}=await server.ssrLoadModule('/src/components/SignalExplanationItem.vue')
    const html=await renderToString(createSSRApp(component,{item:fixture()}))
    const basic=html.split('<details')[0]
    assert.match(basic,/정산 주기 검증 대기/);assert.match(basic,/0.01% · 원천에서 받은 값/)
    assert.match(basic,/점수·근거 확보율에는 반영하지 않았어요/)
    assert.doesNotMatch(basic,/UNVERIFIED_INTERVAL|미확인%|미확인시간/)
    assert.match(html,/<details[^>]*>/);assert.doesNotMatch(html,/<details[^>]*\bopen\b/)
    assert.match(html,/세부 판단 기준·원천 기록/);assert.match(html,/UNVERIFIED_INTERVAL/);assert.match(html,/https:\/\/fapi.binance.com/)
    assert.match(html,/data-status="EXCLUDED"/)
    const other=await renderToString(createSSRApp(component,{item:fixture({id:'ENVIRONMENT:VIX',label:'VIX',observed:'19',detail:'다른 근거'})}))
    assert.match(other,/당시 관측/);assert.match(other,/다른 근거/);assert.doesNotMatch(other,/signal-funding-values/)
  } finally {await server.close()}
})
