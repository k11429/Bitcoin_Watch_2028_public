import test from 'node:test'
import assert from 'node:assert/strict'
import {parseBacktestJob,curvePoints,percent,backtestTime,backtestStrategyTitle} from '../src/backtest.ts'
import {createServer} from 'vite'
import {createSSRApp} from 'vue'
import {renderToString} from 'vue/server-renderer'
const request={provider:'UPBIT',symbol:'KRW-BTC',timeframe:'1d',from:'2022-01-01',through:'2026-09-11',feePercent:.05,slippagePercent:.02}
function fixture(){
 const from='2026-09-10T00:00:00Z',through='2026-09-11T00:00:00Z'
 return {id:'00000000-0000-4000-8000-000000000001',status:'COMPLETED',requestedAt:through,request,error:null,
 result:{version:'btc-backtest-v1',timingVersion:'btc-timing-v1',trendVersion:'trend-v2.1',inputHash:'a'.repeat(64),asOf:through,request,status:'RESEARCH_ONLY',evaluationFrom:from,evaluationThrough:through,evaluatedBars:1,heldSignals:0,coverage:[{timeframe:'1d',candles:202,from,through}],notes:['과거 관측값'],
 strategies:['timing','trend','hold'].map(id=>({id,title:id,returnPercent:0,maxDrawdownPercent:0,entries:0,completedTrades:0,wins:0,losses:0,breakevens:0,winRate:null,exposurePercent:0,openPosition:false,openReturnPercent:0,trades:[],equity:[{at:from,value:1},{at:through,value:1}]})),
 outcomes:[7,30].map(days=>({days,eligibleSignals:0,completed:0,profitable:0,skippedOverlap:0,unfinished:0,observedRate:null,assessment:'SMALL_SAMPLE'}))}}
}
test('backtest request binding and empty outcomes preserve unknown probability',()=>{
 const job=parseBacktestJob(fixture(),request)
 assert.equal(job.result.strategies[0].winRate,null);assert.equal(percent(null),'산출 불가')
 assert.throws(()=>parseBacktestJob(fixture(),{...request,feePercent:.1}))
 assert.throws(()=>parseBacktestJob(fixture(),{...request,provider:'BINANCE_SPOT'}))
})
test('invalid win denominators, future exits, duplicate rules, forged return rows are rejected',()=>{
 for(const change of [
 f=>f.result.strategies[0].winRate=100,f=>f.result.strategies[0].wins=1,
 f=>f.result.strategies[1].id='timing',f=>f.result.strategies[0].maxDrawdownPercent=-1,
 f=>f.result.strategies[0].equity[1].value=NaN,f=>f.result.strategies[0].equity[1].at='2026-09-09T00:00:00Z',
 f=>f.result.outcomes[0].observedRate=0,f=>f.result.outcomes[0].completed=1,
 f=>f.result.evaluationThrough='2027-01-01T00:00:00Z',
 ]){const f=fixture();change(f);assert.throws(()=>parseBacktestJob(f,request))}
})
test('held jobs cannot accidentally show a performance table',()=>{
 const f=fixture();Object.assign(f.result,{status:'INSUFFICIENT_DATA',evaluationFrom:null,evaluationThrough:null,evaluatedBars:0,strategies:[],outcomes:[]})
 assert.equal(parseBacktestJob(f,request).result.status,'INSUFFICIENT_DATA')
 f.result.strategies=fixture().result.strategies;assert.throws(()=>parseBacktestJob(f,request))
})
test('flat equity curve remains finite and includes its final value',()=>{
 assert.match(backtestTime('2022-01-01T00:00:00Z'),/2022/);assert.match(backtestTime('2026-09-11T00:00:00Z'),/2026/)
 const s=fixture().result.strategies[0];const points=curvePoints(s,1,1)
 assert.doesNotMatch(points,/NaN|Infinity/);assert.match(points,/980.0,/)
})
test('role-based rule labels leave saved report titles and rule identifiers unchanged',()=>{
 for(const [id,title,expected] of [['timing','새 시점 규칙','매매 시점 규칙'],['trend','기존 추세 비교 규칙','추세 방향 규칙'],['hold','단순 보유','단순 보유']]){
  const saved=Object.freeze({id,title})
  assert.equal(backtestStrategyTitle(saved),expected)
  assert.equal(saved.title,title);assert.equal(saved.id,id)
 }
 assert.equal(backtestStrategyTitle(undefined),'')
 assert.equal(backtestStrategyTitle({id:'other',title:'별도 방식'}),'별도 방식')
})
test('backtest panel exposes assumptions without claiming a tested probability',async()=>{
 const server=await createServer({server:{middlewareMode:true,hmr:false},appType:'custom',logLevel:'error'})
 try{const {default:Panel}=await server.ssrLoadModule('/src/components/InvestmentBacktest.vue');const html=await renderToString(createSSRApp(Panel,{provider:'UPBIT'}))
 for(const word of ['이 규칙은 과거에 어땠을까','백테스트 실행','편도 수수료','불리한 체결 차이','실제 평가 기간','비교 방식·표 읽는 법','네 방식은 어떻게 다른가요?','종료 거래 / 진입','누적 수익률','60점 이상','40점 미만','추세 방향 규칙','매매 시점 규칙','횡보장 반등 규칙','선택한 분석 봉의 추세 방향 점수'])assert.ok(html.includes(word),word)
 assert.doesNotMatch(html,/새 시점 규칙|기존 추세 비교 규칙|새 규칙의/)
 assert.match(html,/<button[^>]*aria-haspopup="dialog"/)
 assert.match(html,/<dialog[^>]*aria-labelledby=/)
 assert.doesNotMatch(html,/<dialog[^>]*\sopen(?:\s|[=>])/)
 assert.doesNotMatch(html,/승률 100/)}finally{await server.close()}
})
