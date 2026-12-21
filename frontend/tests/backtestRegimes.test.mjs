import test from 'node:test'
import assert from 'node:assert/strict'
import {validRegimes,regimeStates} from '../src/backtestRegimes.ts'
import {parseBacktestJob} from '../src/backtest.ts'
import {createServer} from 'vite'
import {createSSRApp} from 'vue'
import {renderToString} from 'vue/server-renderer'

const dates=Array.from({length:4},(_,i)=>`2026-01-0${i+1}T00:00:00Z`)
function fixture(){
 const request={provider:'UPBIT',symbol:'KRW-BTC',timeframe:'1d',from:'2026-01-01',through:'2026-01-04',feePercent:0,slippagePercent:0}
 const report={version:'btc-backtest-v1',timingVersion:'btc-timing-v1',trendVersion:'trend-v2.1',inputHash:'a'.repeat(64),status:'RESEARCH_ONLY',asOf:dates[3],request,evaluationFrom:dates[0],evaluationThrough:dates[3],evaluatedBars:3,heldSignals:0,coverage:[],notes:[],outcomes:[7,30].map(days=>({days,eligibleSignals:0,completed:0,profitable:0,skippedOverlap:0,unfinished:0,observedRate:null,assessment:'SMALL_SAMPLE'}))}
 report.strategies=['timing','trend','hold'].map(id=>{
  const hold=id==='hold',values=hold?[1,1.1,1,1.2]:[1,1.1,1.05,1.05]
  return {id,title:id,returnPercent:hold?20:5,maxDrawdownPercent:10,entries:1,completedTrades:hold?0:1,wins:hold?0:1,losses:0,breakevens:0,winRate:hold?null:100,openPosition:hold,openReturnPercent:hold?20:0,exposurePercent:hold?100:200/3,
   trades:[{signalAt:dates[0],entryAt:dates[0],entryPrice:100,exitSignalAt:hold?null:dates[2],exitAt:hold?null:dates[2],exitPrice:hold?null:105,netReturnPercent:hold?20:5,closed:!hold,exitReason:hold?'OPEN':'REDUCE_REVIEW'}],equity:values.map((value,i)=>({at:dates[i],value}))}
 })
 report.regimeAnalysis={version:'btc-backtest-regimes-v1',classifier:'btc-price-regime-ma60-slope5-v1',timeframe:'1d',averageBars:60,slopeBars:5,
  segments:['UP','DOWN','MIXED'].map((state,i)=>({state,startIndex:i,endIndex:i+1,from:dates[i],through:dates[i+1],evidence:{asOf:dates[i],price:i===1?90:110,ma60:100,previousMa60:i===0?99:i===1?101:100}})),
  strategies:report.strategies.map(s=>({id:s.id,groups:regimeStates.map((state,i)=>{
   const hasPeriod=i<3,entry=i===0,hold=s.id==='hold'
   return {state,bars:hasPeriod?1:0,episodes:hasPeriod?1:0,heldBars:hasPeriod&&(hold||i<2)?1:0,contributionPp:hasPeriod?(s.equity[i+1].value-s.equity[i].value)*100:0,
    entries:entry?1:0,completedTrades:entry&&!hold?1:0,wins:entry&&!hold?1:0,losses:0,breakevens:0,openTrades:entry&&hold?1:0,winRate:entry&&!hold?100:null,
    assessment:!hasPeriod?'NO_PERIOD':!entry?'NO_ENTRY':'SMALL_SAMPLE'}
  })}))}
 return report
}

test('common period attribution reconciles while entry cohort stays separate across regimes',()=>{
 const r=fixture();assert.equal(validRegimes(r),true)
 const groups=r.regimeAnalysis.strategies[0].groups
 assert.ok(Math.abs(groups[0].contributionPp-10)<1e-8);assert.ok(Math.abs(groups[1].contributionPp+5)<1e-8)
 assert.equal(groups[0].wins,1);assert.equal(groups[1].entries,0)
 const job={id:'00000000-0000-4000-8000-000000000001',status:'COMPLETED',requestedAt:r.asOf,request:r.request,result:r,error:null}
 assert.equal(parseBacktestJob(job,r.request).result,r)
})

test('rejects gaps, overlapping segments, future evidence, changed classifier and wrong common clocks',()=>{
 for(const mutate of [
  r=>r.regimeAnalysis.segments[0].endIndex=2,r=>r.regimeAnalysis.segments[1].startIndex=2,
  r=>r.regimeAnalysis.segments.pop(),r=>r.regimeAnalysis.segments[0].evidence.asOf=dates[1],
  r=>r.regimeAnalysis.segments[0].evidence.previousMa60=120,r=>r.regimeAnalysis.segments[0].evidence.price=null,
  r=>r.regimeAnalysis.classifier='future',r=>r.regimeAnalysis.averageBars=120,
  r=>r.regimeAnalysis.timeframe='4h',r=>r.strategies[1].equity[1].at='2026-01-02T01:00:00Z',
  r=>r.regimeAnalysis.segments[0].state='NEUTRAL',r=>r.regimeAnalysis.strategies[1].id='timing',
 ]){const r=fixture();mutate(r);assert.equal(validRegimes(r),false)}
})

test('rejects forged contribution, position exposure and falsely confident trade samples',()=>{
 for(const mutate of [
  g=>g.contributionPp=99,g=>g.heldBars=0,g=>g.bars=4,g=>g.episodes=2,
  g=>g.entries=2,g=>g.wins=0,g=>g.winRate=50,g=>g.assessment='HISTORICAL_ONLY',g=>g.openTrades=1,
 ]){const r=fixture();mutate(r.regimeAnalysis.strategies[0].groups[0]);assert.equal(validRegimes(r),false)}
 const r=fixture();r.strategies[0].returnPercent=6;assert.equal(validRegimes(r),false)
})

test('legacy is absent, unknown is explicit, and no observation is not zero-win probability',()=>{
 const r=fixture();delete r.regimeAnalysis;assert.equal(validRegimes(r),true)
 r.regimeAnalysis={version:'btc-backtest-regimes-v1'};assert.equal(validRegimes(r),false)
 const unknown=fixture()
 unknown.regimeAnalysis.segments[2]={...unknown.regimeAnalysis.segments[2],state:'UNKNOWN',evidence:{asOf:dates[2],price:null,ma60:null,previousMa60:null}}
 for(const s of unknown.regimeAnalysis.strategies){const g=s.groups[2];s.groups[2]={...s.groups[3],state:'MIXED'};s.groups[3]={...g,state:'UNKNOWN'}}
 assert.equal(validRegimes(unknown),true)
 unknown.regimeAnalysis.segments[2].evidence.price=1;assert.equal(validRegimes(unknown),false)
})

test('UI explains price-only classification, additive contribution, samples and optional drilldown',async()=>{
 const server=await createServer({configFile:false,plugins:[(await import('@vitejs/plugin-vue')).default()],server:{middlewareMode:true,hmr:false},appType:'custom',logLevel:'error'})
 try{
  const {default:Panel}=await server.ssrLoadModule('/src/components/BacktestRegimes.vue')
  const r=fixture();const html=await renderToString(createSSRApp(Panel,{report:r}))
  for(const phrase of ['어떤 장세에서','횡보·혼재','종합 BTC Regime','전체 수익 기여','진입 당시 장세','표본 부족','장세 구간과 분류 근거','5봉 전','가격 기준을 고정'])assert.ok(html.includes(phrase),phrase)
  for(const phrase of ['추세 방향 규칙','매매 시점 규칙','단순 보유'])assert.ok(html.includes(phrase),phrase)
  assert.doesNotMatch(html,/<details[^>]*\sopen(?:\s|[=>])/)
  assert.match(html,/aria-pressed="true"/)
  delete r.regimeAnalysis
  assert.match(await renderToString(createSSRApp(Panel,{report:r})),/백테스트를 다시 실행/)
 }finally{await server.close()}
})
