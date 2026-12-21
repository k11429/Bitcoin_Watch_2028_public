import test from 'node:test'
import assert from 'node:assert/strict'
import {parseTimingFeed,timingReady,timingTone,timingTitles} from '../src/timing.ts'
import {createServer} from 'vite'
import {createSSRApp} from 'vue'
import {renderToString} from 'vue/server-renderer'
const at='2026-09-12T04:10:00Z'
export function fixture(){
 const ids=['location','confirmation','momentum','volume','room','breakdown','exhaustion']
 const through={'4h':'2026-09-12T04:00:00Z','1d':'2026-09-12T00:00:00Z','1w':'2026-09-07T00:00:00Z'}
 const periods=['4h','1d','1w'].map(timeframe=>({
   ruleVersion:'btc-timing-v1',timeframe,asOf:at,candleThrough:through[timeframe],inputHash:'a'.repeat(64),
   quality:'READY',state:'WAIT',title:'시점 확인 대기',score:63,entryScore:25,exitScore:0,rawEntryScore:25,
   context:{timeframe:timeframe==='4h'?'1d':'1w',status:'READY',score:75,candleThrough:through[timeframe==='4h'?'1d':'1w']},
   metrics:{price:100,ema20:100,rsi:55,previousRsi:50,macdHistogram:1,previousMacdHistogram:0,atr:10,volumeRatio:1,extensionAtr:0,priorLow:90,priorHigh:110,entryInvalidation:85},
   parts:ids.map((id,i)=>({id,label:id,entry:i===0?25:0,exit:0,detail:'검증용 가상 조건'})),blockers:['회복 마감 대기'],notes:['수익 확률이 아니에요.']
 }))
 return {ruleVersion:'btc-timing-v1',validationStatus:'RESEARCH_NOT_PROVEN',asOf:at,provider:'UPBIT',symbol:'KRW-BTC',periods,
 trendState:{asOf:at,ruleVersion:'trend-v2.1',candlePolicy:'CLOSED_ONLY',timeframes:periods.map(p=>({timeframe:p.timeframe,asOf:p.candleThrough,status:'READY',score:75,warnings:[],contributions:[]}))}}
}
test('timing accepts separate entry/exit evidence and never treats old trend as timing',()=>{
 const f=fixture(),parsed=parseTimingFeed(f,'UPBIT')
 assert.equal(parsed.periods[0].score,63);assert.equal(parsed.trendState.timeframes[0].score,75)
 assert.equal(timingTitles[parsed.periods[0].state],'시점 확인 대기');assert.equal(timingTone('CHASE_WAIT'),'neutral')
 assert.throws(()=>parseTimingFeed({...f,periods:undefined},'UPBIT'))
})
test('rejects mismatched market/version/clock, bad evidence and optimistic label without conditions',()=>{
 const mutations=[
 f=>f.symbol='BTCUSDT',f=>f.ruleVersion='trend-v2.1',f=>f.validationStatus='PROVEN',
 f=>f.periods[0].asOf='2026-09-12T04:11:00Z',f=>f.periods[1].timeframe='4h',
 f=>f.periods[0].score=90,f=>f.periods[0].state='BUY_REVIEW',f=>f.periods[0].context.timeframe='1w',
 f=>f.periods[0].metrics.atr=0,f=>f.periods[0].metrics.rsi=Infinity,
 f=>f.periods[0].parts[1].id='location',f=>f.periods[0].inputHash='old',
 f=>f.periods[0].candleThrough='2026-09-12T08:00:00Z'
 ]
 for(const change of mutations){const f=fixture();change(f);assert.throws(()=>parseTimingFeed(f,'UPBIT'))}
 assert.throws(()=>parseTimingFeed(fixture(),'BINANCE_SPOT'))
})
test('missing input is held with no score and remains distinct from zero',()=>{
 const f=fixture();Object.assign(f.periods[0],{quality:'HELD',state:'HELD',score:null,entryScore:null,exitScore:null,rawEntryScore:null,metrics:null,parts:[]})
 assert.equal(parseTimingFeed(f,'UPBIT').periods[0].score,null)
 assert.equal(timingReady(f.periods[0],at,Date.parse(at)),false)
 f.periods[0].score=0;assert.throws(()=>parseTimingFeed(f,'UPBIT'))
})
test('response expiry and next close deadlines hide timing even when past direction was ready',()=>{
 const f=fixture(),p=f.periods[0],now=Date.parse(at)
 assert.equal(timingReady(p,at,now),true);assert.equal(timingReady(p,at,now+90001),false)
 assert.equal(timingReady(p,at,now-5001),false)
 const later='2026-09-12T08:04:00Z';assert.equal(timingReady({...p,asOf:later},later,Date.parse(later)),false)
 assert.equal(timingReady(f.periods[2],at,now),true)
 const monday='2026-09-14T00:31:00Z';assert.equal(timingReady({...f.periods[2],asOf:monday},monday,Date.parse(monday)),false)
})
test('gauge state overrides right-leaning score and held rendering removes needle',async()=>{
 const server=await createServer({server:{middlewareMode:true,hmr:false},appType:'custom',logLevel:'error'})
 try{
 const {default:Gauge}=await server.ssrLoadModule('/src/components/InvestmentGauge.vue')
 const html=await renderToString(createSSRApp(Gauge,{title:'일간 매매 시점',score:70,detail:'수익 확률이 아니에요.',verdict:'추격 매수 대기',verdictTone:'neutral',leftLabel:'축소 근거',rightLabel:'진입 근거',valueLabel:'시점 균형'}))
 assert.match(html,/추격 매수 대기/);assert.match(html,/축소 근거/);assert.match(html,/시점 균형 70/);assert.doesNotMatch(html,/상승 조건 우세/)
 const {default:Overview}=await server.ssrLoadModule('/src/components/InvestmentMarketOverview.vue')
 const page=await renderToString(createSSRApp(Overview,{provider:'UPBIT'}))
 for(const word of ['일간 매매 시점','진입 근거','축소 근거','과거 성과 비교 단계','시점 균형','세 규칙 비교','전체 추세 점수'])assert.ok(page.includes(word),word)
 assert.doesNotMatch(page,/기존 추세 점수 그대로/)
 }finally{await server.close()}
})
