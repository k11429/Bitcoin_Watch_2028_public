import { createApp, h, ref } from 'vue'
import '@fontsource-variable/noto-sans-kr'
import '../../src/style.css'
import CryptoSentimentPanel from '../../src/components/CryptoSentimentPanel.vue'
import type { SentimentReport } from '../../src/cryptoSentiment'

const mode = ref('READY'), revision = ref(0), narrow = ref(false)
window.fetch = async (input, init) => {
  if (String(input) !== '/api/v1/market/crypto-sentiment' || init?.method && init.method !== 'GET') throw new Error('Live request blocked')
  const at = '2026-09-21T00:00:00Z'
  const history = Array.from({length:31},(_,i)=>({at:new Date(Date.parse(at)-(30-i)*86400000).toISOString(),value:20+i,classification:'Neutral'}))
  const r: SentimentReport = { version:'crypto-sentiment-v1',asOf:at,status:mode.value === 'GAP' ? 'READY' : mode.value,provider:'ALTERNATIVE_ME',market:'BTC',includedInRegime:false,historicalReplayEligible:false,latest:history[30]!,receivedAt:at,lastAttemptAt:at,nextAttemptAt:null,error:null,availableDays:366,historyFrom:'2025-09-21T00:00:00Z',changes:[1,7,30].map(days=>({days,status:'READY',baselineAt:history[30-days]!.at,baselineValue:50-days,points:days})),average7d:47,average30d:35.5,history }
  if (mode.value === 'GAP') { r.changes[1]={days:7,status:'MISSING_BASELINE',baselineAt:null,baselineValue:null,points:null};r.history=r.history.filter(p=>p.at!==history[23]!.at);r.average30d=null }
  if(r.status!=='READY') { r.changes=r.changes.map(c=>({...c,status:r.status,baselineAt:null,baselineValue:null,points:null}));r.average7d=r.average30d=null }
  if(mode.value==='WAITING'||mode.value==='DISABLED') {r.latest=null;r.history=[];r.availableDays=0;r.historyFrom=r.receivedAt=r.lastAttemptAt=null}
  if(mode.value==='ERROR')r.error='검수용 원천 오류 · 이전 저장 자료 유지'
  return Response.json(r)
}
createApp({setup(){return()=>h('main',{style:`max-width:${narrow.value?'390px':'1100px'};margin:auto;padding:12px`},[
  h('h1',{style:'font-size:20px'},'공포·탐욕 검수 · 가상 자료'),h('p','운영 API·로그인·AI 호출 없이 실제 컴포넌트를 표시해요.'),
  h('div',{style:'display:flex;flex-wrap:wrap;gap:8px;margin-bottom:15px'},['READY','GAP','STALE','ERROR','WAITING','DISABLED'].map(value=>h('button',{onClick:()=>{mode.value=value;revision.value++}},value))),
  h('button',{onClick:()=>{narrow.value=!narrow.value}},'390px 요약 폭 전환'),h(CryptoSentimentPanel,{key:revision.value}),
])}}).mount('#app')
