import test from 'node:test'
import assert from 'node:assert/strict'
import { emptyPlan, planPayload, planForm, parseInvestmentFeed, parseInvestmentDecision, decisionStale } from '../src/investment.ts'
import { createServer } from 'vite'
import { createSSRApp } from 'vue'
import { renderToString } from 'vue/server-renderer'
import { averageIds, componentGauge, gaugeLabel, technicalReady } from '../src/investmentOverview.ts'

const at = '2026-09-12T04:01:00Z'
const uuid = '00000000-0000-4000-8000-000000000001'
function fixture() {
  const plan = { ...planPayload({...emptyPlan(),coreQuantity:'0.00000001',tradingQuantity:'0.5'},0) }
  delete plan.revision
  const card = { state:'HELD',title:'판단 보류',reasons:['충분한 자료가 필요해요.'],nextCheck:'다음 마감 확인' }
  const capacity = { status:'HELD',portfolioValue:null,btcValue:null,btcWeightPercent:null,unrealizedPnl:null,existingTradingRisk:null,remainingRisk:null,maximumAdditionalQuantity:null,maximumAdditionalCash:null,reasons:['현금 미설정'] }
  return { accountId:12,decision:{ id:uuid,requestId:uuid,planRevision:1,planUpdatedAt:at,recordedAt:at,plan,changes:['첫 판단 기록'],result:{
    ruleVersion:'investment-decision-v1',market:'UPBIT:KRW-BTC',currency:'KRW',evaluatedAt:at,candleThrough:null,referencePrice:null,coreQuantity:0.00000001,tradingQuantity:0.5,
    core:structuredClone(card),buy:structuredClone(card),sell:structuredClone(card),allocation:structuredClone(card),capacity,notes:['실시간 주문이 아니에요.'],
    evidence:{ asOf:at,market:'UPBIT:KRW-BTC',daily:null,weekly:null,regimeQuality:'HELD',regimeRisk:'UNKNOWN',regimeSnapshotId:'fixture',priceInputHash:'fixture',trendVersion:'v1',regimeVersion:'v1',support:null,resistance:null,limitations:[] }
  }}}
}
test('empty amounts remain unknown; explicit zero and one satoshi round-trip exactly', () => {
  assert.throws(()=>planPayload(emptyPlan(),0))
  const form={...emptyPlan(),coreQuantity:'0.00000001',tradingQuantity:'0',cash:'0',feePercent:'0.05'}
  const payload=planPayload(form,0)
  assert.equal(payload.coreQuantity,'0.00000001'); assert.equal(payload.cash,'0'); assert.equal(payload.otherAssets,null)
  assert.deepEqual(planForm(payload),form)
  for(const value of ['1,000','1e-8','-1','0.000000001','NaN']) assert.throws(()=>planPayload({...form,coreQuantity:value},0))
})
test('feed is bound to account and exact decimal strings', () => {
  const values=fixture().decision.plan
  const feed={accountId:12,version:'investment-decision-v1',plan:{revision:1,updatedAt:at,values},history:[]}
  assert.equal(parseInvestmentFeed(feed,12).plan.values.coreQuantity,'0.00000001')
  assert.throws(()=>parseInvestmentFeed(feed,13))
  assert.throws(()=>parseInvestmentFeed({...feed,plan:{...feed.plan,values:{...values,coreQuantity:0.1}}},12))
})
test('decision rejects account, market, version, revision and malformed evidence', () => {
  assert.equal(parseInvestmentDecision(fixture(),12,1).result.capacity.maximumAdditionalCash,null)
  for(const change of [
    f=>f.accountId=13,
    f=>f.decision.result.currency='USDT',
    f=>f.decision.result.market='BINANCE_SPOT:BTCUSDT',
    f=>f.decision.result.ruleVersion='next',
    f=>f.decision.result.evidence.asOf='2026-09-13T00:00:00Z',
    f=>f.decision.result.capacity.maximumAdditionalCash=Infinity,
    f=>f.decision.result.evidence.daily={timeframe:'4h',quality:'READY',state:'UP',score:70,candleThrough:at},
  ]) { const f=fixture(); change(f); assert.throws(()=>parseInvestmentDecision(f,12,1)) }
  assert.throws(()=>parseInvestmentDecision(fixture(),12,2))
})
test('saved decisions become stale and future timestamps never imply freshness', () => {
  const d=fixture().decision,now=Date.parse(at)
  assert.equal(decisionStale(d,now),false)
  assert.equal(decisionStale(d,now+90001),true)
  assert.equal(decisionStale(d,now-5001),true)
})
test('gauge composition stays distinct from probability and missing input does not become neutral', () => {
  assert.equal(componentGauge(undefined,averageIds),null)
  const h={timeframe:'1d',status:'READY',score:80,asOf:at,contributions:averageIds.map(id=>({id,points:2,maximumPoints:2}))}
  assert.equal(componentGauge(h,averageIds),100)
  assert.equal(componentGauge({...h,contributions:h.contributions.map(p=>({...p,points:-2}))},averageIds),0)
  assert.equal(componentGauge({...h,contributions:[]},averageIds),null)
  assert.equal(technicalReady(h,at,Date.parse(at)+90001),false)
  assert.equal(technicalReady(h,at,Date.parse(at)),true)
  assert.equal(gaugeLabel(null),'판단 보류')
})
test('workspace renders manual inputs and history, result escapes private memo and shows held amounts', async () => {
  const server=await createServer({server:{middlewareMode:true,hmr:false},appType:'custom',logLevel:'error'})
  try {
    const {default:Workspace}=await server.ssrLoadModule('/src/components/InvestmentWorkspace.vue')
    const html=await renderToString(createSSRApp(Workspace,{accountId:12}))
    for(const word of ['내 투자 판단','장기 보유 수량','매매용 보유 수량','매매 물량 손실 한도','현재 기준으로 판단 저장','최근 판단 기록','4시간 마감 종가']) assert.ok(html.includes(word),word)
    const {default:View}=await server.ssrLoadModule('/src/components/InvestmentDecisionView.vue')
    const f=fixture();f.decision.plan.thesis='<script>alert(1)</script>'
    const rendered=await renderToString(createSSRApp(View,{decision:f.decision,historical:true}))
    assert.match(rendered,/과거 기록/);assert.match(rendered,/계산 보류/)
    assert.doesNotMatch(rendered,/<script>alert/);assert.match(rendered,/&lt;script&gt;/)
    assert.match(rendered,/0.5 BTC 한도/)
    assert.match(html,/‘추세 방향 규칙’·‘매매 시점 규칙’·‘두 규칙 비교’ 탭/)
    assert.doesNotMatch(html,/기간별 기술적 분석|id="legacy-rule-title"|id="timing-rule-title"|id="backtest-title"/)
    const {default:Gauge}=await server.ssrLoadModule('/src/components/InvestmentGauge.vue')
    const held=await renderToString(createSSRApp(Gauge,{title:'검수',score:null,detail:'자료 부족'}))
    assert.doesNotMatch(held,/<line/);assert.match(held,/판단 보류/)
    const active=await renderToString(createSSRApp(Gauge,{title:'검수',score:100,detail:'상승'}))
    assert.match(active,/<line/);assert.match(active,/x2="266"/)
    for(const [points,title] of [[-10,'고점·저점 함께 하락'],[0,'고점·저점 혼재 또는 동일'],[10,'고점·저점 함께 상승']]) {
      const categorical=await renderToString(createSSRApp(Gauge,{title:'고점·저점 구조',score:50+points*5,detail:'3단계 분류',structureMode:true,structureEvidence:{timeframe:'1d',status:'READY',contributions:[{id:'structure',points,maximumPoints:10,explanation:'검수용 고점 110 → 109 · 저점 100 → 99'}]}}))
      assert.match(categorical,new RegExp(title));assert.equal((categorical.match(/<path /g)??[]).length,3)
      assert.doesNotMatch(categorical,/방향값|우세 · 높음|x2="54"|x2="266"/)
      assert.match(categorical,/변화 강도 아님/);assert.match(categorical,/검수용 고점/)
    }
    for(const [score,points] of [[null,-10],[0,null],[25,-5],[50,-10]]) {
      const unavailable=await renderToString(createSSRApp(Gauge,{title:'고점·저점 구조',score,detail:'자료 확인',structureMode:true,structureEvidence:{timeframe:'1d',status:'READY',contributions:[{id:'structure',points,maximumPoints:10,explanation:'사용하면 안 되는 근거'}]}}))
      assert.match(unavailable,/판단 보류/);assert.doesNotMatch(unavailable,/<line|사용하면 안 되는 근거/)
    }
  } finally { await server.close() }
})
