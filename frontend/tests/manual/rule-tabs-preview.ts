import {createApp,compile,computed,provide,ref} from 'vue/dist/vue.esm-bundler.js'
import '@fontsource-variable/noto-sans-kr'
import '../../src/style.css'
import '../../src/researchWorkspace.css'
import InvestmentMarketOverview from '../../src/components/InvestmentMarketOverview.vue'
import {assistantAccountKey} from '../../src/assistant'
import {assistantMemoryKey,AssistantMemory} from '../../src/assistantMemory'
import {parseTimingFeed} from '../../src/timing'
import source from '../../src/App.vue?raw'

// Test-only page: fake public-market data, no auth, personal data or paid requests.
const nav=source.match(/<nav class="workspace-nav"[\s\S]*?<\/nav>/)?.[0]
const shortcut=source.match(/<button type="button" class="trend-rule-chat-link"[\s\S]*?<\/button>/)?.[0]
if(!nav||!shortcut)throw new Error('Missing production navigation')
const id='236b2d06-3441-4a92-bfd8-7aa496eea6cc',calls=ref(0),aiCalls=ref(0),failMarket=ref(false)
function fixture(provider:string){
 const at=new Date().toISOString(),epoch=Date.parse(at)
 const close=(tf:string)=>{const period=tf==='4h'?14400000:tf==='1d'?86400000:604800000;const offset=tf==='1w'?345600000:0;return new Date(Math.floor((epoch-offset)/period)*period+offset).toISOString()}
 const ids=['location','confirmation','momentum','volume','room','breakdown','exhaustion']
 const parts=['가격 위치','회복 확인','모멘텀','거래량','상승 여유','지지 이탈','상승 약화']
 const periods=['4h','1d','1w'].map(timeframe=>({ruleVersion:'btc-timing-v1',timeframe,asOf:at,candleThrough:close(timeframe),inputHash:'a'.repeat(64),quality:'READY',state:'WAIT',title:'시점 확인 대기',score:63,entryScore:25,exitScore:0,rawEntryScore:25,
  context:{timeframe:timeframe==='4h'?'1d':'1w',status:'READY',score:75,candleThrough:close(timeframe==='4h'?'1d':'1w')},metrics:{price:100,ema20:100,rsi:55,previousRsi:50,macdHistogram:1,previousMacdHistogram:0,atr:10,volumeRatio:1,extensionAtr:0,priorLow:90,priorHigh:110,entryInvalidation:85},
  parts:ids.map((id,i)=>({id,label:parts[i],entry:i===0?25:0,exit:0,detail:'가상 데이터로 탭 배치 확인'})),blockers:['회복 마감 확인 대기'],notes:['수익 확률이 아니에요.']}))
 return parseTimingFeed({ruleVersion:'btc-timing-v1',validationStatus:'RESEARCH_NOT_PROVEN',asOf:at,provider,symbol:provider==='UPBIT'?'KRW-BTC':'BTCUSDT',periods,trendState:{asOf:at,ruleVersion:'trend-v2.1',candlePolicy:'CLOSED_ONLY',score:65,state:'UPTREND',quality:'READY',coveragePercent:100,summary:'가상 검수 자료',timeframes:periods.map((p,i)=>({timeframe:p.timeframe,weight:[25,45,30][i],asOf:p.candleThrough,receivedAt:at,status:'READY',state:'UPTREND',score:[60,65,70][i],coveragePercent:100,candleCount:250,excludedOpenCandles:0,warnings:[],contributions:[{id:'price-ma200',label:'가격 / MA200',points:9,maximumPoints:9,value:100,unit:'가격',explanation:'종가가 MA200 위인 가상 근거'}]}))}},provider)
}
window.fetch=async(input,init)=>{
 const url=String(input)
 if((!init?.method||init.method==='GET')&&url.startsWith('/api/v1/market/timing?')){
  if(failMarket.value)return new Response('{}',{status:503})
  calls.value++;const provider=new URL(url,location.origin).searchParams.get('provider')??'BINANCE_SPOT'
  return new Response(JSON.stringify(fixture(provider)),{headers:{'Content-Type':'application/json','X-Explanation-Context':id}})
 }
 if((!init?.method||init.method==='GET')&&url===`/api/me/assistant/contexts/${id}`){
  aiCalls.value++;return new Response(JSON.stringify({id,accountId:12,expiresAt:new Date(Date.now()+1800000).toISOString(),configured:true,provider:'OpenAI',model:'fixture',maxQuestions:10,turns:[],context:{kind:'RULE_COMPARISON',title:'기존 추세·신규 시점 비교 해설',market:'BINANCE_SPOT:BTCUSDT',timeframe:'4h / 1d / 1w',asOf:new Date().toISOString(),ruleVersion:'fixture',facts:[{id:'E1',label:'검수 자료',text:'화면 전용 가상 자료'}],guides:['검수용 가상 자료','유료 호출 없음']}}),{headers:{'Content-Type':'application/json'}})
 }
 throw new Error('검수 화면에서는 실제 요청·백테스트 실행·AI 전송을 하지 않아요.')
}
createApp({components:{InvestmentMarketOverview},setup(){
 const workspaceTab=ref('market'),selectedProvider=ref<'UPBIT'|'BINANCE_SPOT'>('BINANCE_SPOT')
 provide(assistantAccountKey,computed(()=>12));const memory=new AssistantMemory();memory.setAccount(12);provide(assistantMemoryKey,memory)
 return {workspaceTab,selectedProvider,calls,aiCalls,failMarket,openBtcRules:()=>workspaceTab.value='rule-comparison'}
},render:compile(`<main style="padding:18px;max-width:1500px;margin:auto"><h1 style="font-size:22px">독립 탭 검수 · 가상 자료</h1><p>실제 로그인/AI/투자 기준 저장 없음 · 시장 조회 {{calls}}회 · AI 근거 조회 {{aiCalls}}회</p><label><input type="checkbox" v-model="failMarket">다음 시장 조회 실패 재현</label>${nav}<section v-if="workspaceTab==='market'" class="panel" style="padding:18px;max-width:470px"><article class="regime-summary"><span>BTC 추세 상태 · 메인 진입 버튼</span><strong>중립·조건 혼재</strong>${shortcut}</article></section><InvestmentMarketOverview v-if="['trend-rule','timing-rule','rule-comparison'].includes(workspaceTab)" :key="selectedProvider" :provider="selectedProvider" :mode="workspaceTab==='trend-rule'?'legacy':workspaceTab==='timing-rule'?'timing':'comparison'" @venue="selectedProvider=$event"/><p v-if="['investment','watchlist','signal'].includes(workspaceTab)">이 검수 페이지에서는 개인 정보 화면을 열지 않아요.</p></main>`)}).mount('#app')
