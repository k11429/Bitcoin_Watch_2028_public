import {createApp,h,ref} from 'vue'
import '@fontsource-variable/noto-sans-kr'
import '../../src/style.css'
import '../../src/investment.css'
import '../../src/researchWorkspace.css'
import InvestmentMarketOverview from '../../src/components/InvestmentMarketOverview.vue'
import {rangeFixture,rangeBacktestFixture} from '../fixtures/range-rebound.mjs'
import {solUpbit} from '../fixtures/alt-backtest.mjs'
import {parseTimingFeed} from '../../src/timing'
import {parseBacktestJob} from '../../src/backtest'
import type {RuleView} from '../../src/ruleComparison'

// Isolated UI fixture: every request is intercepted locally; no account, exchange, server writes or AI calls.
const mode=ref<RuleView>('comparison'),scenario=ref('ready'),revision=ref(0),requests=ref(0)
window.fetch=async(input,init)=>{
 const url=String(input);requests.value++
 if(url.startsWith('/api/v1/market/timing?')){
  const feed=rangeFixture(solUpbit,new Date().toISOString())
  if(scenario.value==='old')delete feed.rangePeriods
  else if(scenario.value==='held')for(const p of feed.rangePeriods)Object.assign(p,{quality:'HELD',state:'HELD',metrics:null,checks:[],blockers:['연속 마감봉 61개 · 최소 62개가 필요해요.']})
  else if(scenario.value==='break')for(const p of feed.rangePeriods){p.state='RANGE_BREAK';p.checks[4].passed=false;p.checks[4].detail='True Range 3.1 ATR > 2.5 ATR';p.blockers=['현재 변동폭이 기준 2.5 ATR를 넘었어요.']}
  else if(scenario.value==='wait')for(const p of feed.rangePeriods){p.state='WAIT';p.checks[5].passed=false;p.checks[5].detail='직전 종가가 고정 밴드 하단보다 낮지 않아요.';p.blockers=['하단 이탈 후 회복 마감 대기']}
  return Response.json(parseTimingFeed(feed,solUpbit.provider,solUpbit.symbol,12))
 }
 if(url==='/api/v1/auth/csrf')return Response.json({headerName:'X-CSRF-TOKEN',token:'fixture-only'})
 if(url==='/api/v1/market/backtests'&&init?.method==='POST'){
  const job=rangeBacktestFixture(JSON.parse(String(init.body)))
  if(scenario.value==='old'){job.result.version='btc-backtest-v1';delete job.result.rangeVersion;job.result.strategies.pop();job.result.regimeAnalysis.strategies.pop()}
  return Response.json(parseBacktestJob(job,job.request,12))
 }
 throw new Error('검수 페이지는 실제 서버·AI 요청을 차단해요.')
}
createApp({setup(){return()=>h('main',{style:'padding:18px;max-width:1500px;margin:auto;min-width:0'},[
 h('h1',{style:'font-size:22px'},'횡보장 반등·네 방식 검수'),h('p','실제 Vue 화면 · 검수용 가상 SOL / Upbit · 실제 시장·계정·AI 요청 없음'),
 h('p',{role:'status'},`가상 요청 ${requests.value}회 · ${scenario.value==='old'?'구형 v1 세 방식':'신형 v2 네 방식'}`),
 h('div',{style:'display:flex;gap:10px;flex-wrap:wrap;margin:16px 0'},[
 ...(['legacy','timing','range','comparison'] as RuleView[]).map(key=>h('button',{type:'button','aria-pressed':mode.value===key,onClick:()=>mode.value=key},({legacy:'추세 방향 규칙',timing:'매매 시점 규칙',range:'횡보장 반등 규칙',comparison:'세 규칙 비교'})[key])),
 h('label',['검수 상태 ',h('select',{value:scenario.value,onChange:(event:Event)=>{scenario.value=(event.target as HTMLSelectElement).value;revision.value++}},[['ready','반등 검토'],['wait','회복 대기'],['break','범위 이탈'],['held','61봉 자료 부족'],['old','구형 서버 새 필드 없음']].map(([value,label])=>h('option',{value},label)))])]),
 h(InvestmentMarketOverview,{key:revision.value,provider:solUpbit.provider,market:solUpbit,accountId:12,mode:mode.value}),
 ])}}).mount('#app')
