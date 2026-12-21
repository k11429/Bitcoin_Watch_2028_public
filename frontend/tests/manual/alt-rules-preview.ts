import {compile,computed,createApp,provide,ref,watch} from 'vue/dist/vue.esm-bundler.js'
import '@fontsource-variable/noto-sans-kr'
import '../../src/style.css'
import '../../src/researchWorkspace.css'
import RuleWorkspace from '../../src/components/RuleWorkspace.vue'
import {assistantAccountKey} from '../../src/assistant'
import {AssistantMemory,assistantMemoryKey} from '../../src/assistantMemory'
import {defaultRuleMarkets,ruleMarketKey} from '../../src/ruleMarkets'
import {ethMarket,shibMarket,ruleFixture,holdRuleFixture} from '../fixtures/alt-rule-feed.mjs'
import source from '../../src/App.vue?raw'
// Test-only public-market fixtures. No real account, investment write, backtest or external AI call.
const nav='<label><input type="checkbox" v-model="failList">관심목록 조회 실패</label>'+source.match(/<nav class="workspace-nav"[\s\S]*?<\/nav>/)?.[0]
const shortcut=source.match(/<button type="button" class="trend-rule-chat-link"[\s\S]*?<\/button>/)?.[0]
const owner=ref(12),sourceState=ref('READY'),shortWeekly=ref(false),removed=ref(false),failList=ref(false),delayEth=ref(false),pending=ref(false),calls=ref(0),aiCalls=ref(0)
const markets=[...defaultRuleMarkets,ethMarket,shibMarket],contexts=new Map<string,unknown>()
let release:undefined|(()=>void)
const reply=(v:unknown,headers={})=>new Response(JSON.stringify(v),{headers:{'Content-Type':'application/json',...headers}})
function feed(m:typeof ethMarket){
 const f=ruleFixture(m,new Date().toISOString(),owner.value)
 if(m.asset!=='BTC'){
  if(sourceState.value!=='READY')holdRuleFixture(f,sourceState.value)
  else if(shortWeekly.value){
   const held=holdRuleFixture(ruleFixture(m,f.asOf,owner.value));f.periods[2]=held.periods[2];f.trendState.timeframes[2]=held.trendState.timeframes[2];f.source.candleCounts['1w']=85
   f.periods[2].blockers=['주봉 85개 · 시점 계산에 201개 마감 봉 필요']
   f.periods[1].context={timeframe:'1w',status:'INSUFFICIENT_DATA',score:null,candleThrough:null};f.periods[1].blockers=['같은 종목의 주간 방향 부족 · 새 진입 제한']
  }
 }
 return f
}
window.fetch=async(input,init)=>{
 if(init?.method&&init.method!=='GET')throw new Error('검수 페이지에서는 실제 전송·저장을 하지 않아요.')
 const url=String(input),at=new Date().toISOString()
 if(url==='/api/me/watchlist'){
  if(failList.value)return new Response('{}',{status:503})
  const items=owner.value===12?[...(removed.value?[]:[ethMarket]),shibMarket]:[]
  return reply({accountId:owner.value,limit:10,catalog:[],items:items.map(m=>({market:m,status:'LOADING',refreshing:false,retryAt:at,listingCheckedAt:null,historyFetchedAt:null,quote:null,sevenDays:{days:7,status:'WAITING',from:null,through:null,assetReturnPercent:null,btcReturnPercent:null,relativePercent:null},thirtyDays:{days:30,status:'WAITING',from:null,through:null,assetReturnPercent:null,btcReturnPercent:null,relativePercent:null}}))})
 }
 if(url.startsWith('/api/v1/market/timing?')){
  const p=new URL(url,location.origin).searchParams,m=markets.find(m=>m.provider===p.get('provider')&&m.symbol===p.get('symbol'))
  if(!m)throw new Error('Unknown fixture market')
  calls.value++;const f=feed(m),id=`236b2d06-3441-4a92-bfd8-7aa496eea6c${markets.indexOf(m)}`
  contexts.set(id,{id,accountId:owner.value,expiresAt:new Date(Date.now()+1800000).toISOString(),configured:true,provider:'OpenAI',model:'fixture',maxQuestions:10,turns:[],context:{kind:'RULE_COMPARISON',title:'두 규칙 비교와 AI 해설',market:ruleMarketKey(m),timeframe:'4h / 1d / 1w',asOf:f.asOf,ruleVersion:'fixture',facts:[{id:'E1',label:`${m.asset} 가상 분석`,text:'화면 검수용 · 실제 시장 분석 아님'}],guides:['가상 자료 · 유료 호출 없음']}})
  const result=reply(f,{'X-Explanation-Context':id})
  if(delayEth.value&&m.asset==='ETH'){pending.value=true;return new Promise<Response>(resolve=>{release=()=>{pending.value=false;release=undefined;resolve(result)}})}
  return result
 }
 const context=contexts.get(url.replace('/api/me/assistant/contexts/',''))
 if(context){aiCalls.value++;return reply(context)}
 throw new Error('검수 페이지는 실제 서버로 요청하지 않아요.')
}
createApp({components:{RuleWorkspace},setup(){
 const workspaceTab=ref('rule-comparison'),selectedRuleMarket=ref(null),selectedProvider=ref('BINANCE_SPOT')
 const memory=new AssistantMemory();provide(assistantAccountKey,computed(()=>owner.value));provide(assistantMemoryKey,memory)
 watch(owner,value=>{memory.setAccount(value);selectedRuleMarket.value=null},{immediate:true})
 return {workspaceTab,selectedRuleMarket,selectedProvider,owner,sourceState,shortWeekly,removed,delayEth,pending,calls,aiCalls,failList,releaseResponse:()=>release?.(),openBtcRules:()=>{selectedRuleMarket.value=null;workspaceTab.value='rule-comparison'}}
},render:compile(`<main style="padding:16px;max-width:1400px;margin:auto"><h1 style="font-size:20px">알트 규칙 검수 · 가상 자료만 사용</h1><p>시장 조회 {{calls}} · AI 근거 조회 {{aiCalls}}</p><div style="display:flex;flex-wrap:wrap;gap:10px"><label>원천 상태 <select v-model="sourceState"><option>READY</option><option>LOADING</option><option>CAUTION</option><option>SOURCE_UNAVAILABLE</option></select></label><label><input type="checkbox" v-model="shortWeekly">주봉 부족</label><label><input type="checkbox" v-model="removed">ETH 관심종목 삭제 재현</label><label><input type="checkbox" v-model="delayEth">ETH 응답 보류</label><button v-if="pending" @click="releaseResponse">이전 ETH 응답 도착</button><button @click="owner=owner===12?13:12">가상 계정 전환</button></div>${nav}<RuleWorkspace v-if="['trend-rule','timing-rule','rule-comparison'].includes(workspaceTab)" :key="owner" :account-id="owner" :provider="selectedProvider" :initial-market="selectedRuleMarket" :mode="workspaceTab==='trend-rule'?'legacy':workspaceTab==='timing-rule'?'timing':'comparison'" @market="selectedRuleMarket=$event" @watchlist="workspaceTab='watchlist'"/><section v-if="workspaceTab==='market'" class="panel" style="padding:18px;max-width:470px"><article class="regime-summary"><strong>BTC 메인 진입점 검수</strong>${shortcut}</article></section></main>`)}).mount('#app')
