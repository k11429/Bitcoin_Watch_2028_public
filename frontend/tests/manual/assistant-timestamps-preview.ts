import {computed,createApp,h,provide,ref,watch} from 'vue'
import '@fontsource-variable/noto-sans-kr'
import '../../src/style.css'
import AssistantLauncher from '../../src/components/AssistantLauncher.vue'
import {assistantAccountKey,parseAssistantView} from '../../src/assistant'
import {AssistantMemory,assistantMemoryKey} from '../../src/assistantMemory'

// Explicit test page: fixed fictional messages, no API, credentials, account lookup or paid provider call.
const id='236b2d06-3441-4a92-bfd8-7aa496eea6cc'
const requested='2026-09-13T14:59:55Z',completed='2026-09-13T15:00:08Z'
const sample={id,accountId:12,expiresAt:new Date(Date.now()+1800000).toISOString(),configured:true,provider:'OpenAI',model:'fixture',maxQuestions:10,
 context:{kind:'SIGNAL',title:'대화 날짜·시간 검수',market:'BINANCE_SPOT:BTCUSDT',timeframe:'4h',asOf:'2026-09-13T14:55:00Z',ruleVersion:'fixture',guides:['표시 확인을 위한 가상 대화예요.','실제 시장 판단이 아니에요.'],facts:[{id:'E1',label:'검수 근거',text:'날짜·시간 표시용 가상 자료'}]},
 turns:[{requestId:id,question:'이 답변은 언제의 분석을 기준으로 한 거야?',answer:'분석 기준 시각과 실제 대화 시각은 달라요. 위에 고정된 분석 자료를 설명한 답변이에요. [E1]',evidenceIds:['E1'],status:'COMPLETED',errorCode:'',createdAt:completed,requestedAt:requested,completedAt:completed}]}
const checked=parseAssistantView(sample,12,id)
const nextId='336b2d06-3441-4a92-bfd8-7aa496eea6cc'
const current=ref(id),mounted=ref(true),owner=ref<number|null>(12),calls=ref(0),unavailable=ref(false)
let pendingReply: (()=>void)|null=null
function finishReply(){
 const turn=checked.turns.find(t=>t.status==='PENDING')
 if(turn)Object.assign(turn,{answer:'닫힌 뒤 완료한 가상 답변이에요. [E1]',evidenceIds:['E1'],status:'COMPLETED',createdAt:completed,completedAt:completed})
 pendingReply?.();pendingReply=null
}
window.fetch=async(input,init)=>{
 calls.value++
 if(String(input)==='/api/v1/auth/csrf')return new Response(JSON.stringify({headerName:'X-CSRF-TOKEN',token:'fixture-only'}))
 if(String(input)===`/api/me/assistant/contexts/${id}/messages`&&init?.method==='POST'){
  const message=JSON.parse(String(init.body))
  checked.turns.push({requestId:message.requestId,question:message.question,answer:'',evidenceIds:[],status:'PENDING',errorCode:'',createdAt:requested,requestedAt:requested,completedAt:null})
  return new Promise<Response>((resolve,reject)=>{
   pendingReply=()=>resolve(new Response(JSON.stringify(checked),{status:200,headers:{'Content-Type':'application/json'}}))
   init.signal?.addEventListener('abort',()=>reject(new DOMException('fixture abort','AbortError')),{once:true})
  })
 }
 if(String(input).startsWith('/api/me/assistant/contexts/')&&(!init?.method||init.method==='GET')) {
  if(unavailable.value)return new Response(JSON.stringify({code:'CONTEXT_UNAVAILABLE',message:'검수용: 서버 연결 만료'}),{status:404,headers:{'Content-Type':'application/json'}})
  return new Response(JSON.stringify(String(input).endsWith(id)?checked:{...checked,id:nextId,turns:[]}),{status:200,headers:{'Content-Type':'application/json'}})
 }
 throw new Error('검수 화면에서는 실제 요청을 보내지 않아요.')
}
createApp({setup(){
 const memory=new AssistantMemory();provide(assistantAccountKey,computed(()=>owner.value));provide(assistantMemoryKey,memory)
 watch(owner,value=>memory.setAccount(value),{immediate:true,flush:'sync'})
 return()=>h('main',{style:'padding:20px'},[
 h('h1','AI 대화 날짜·시간 검수'),h('p','가상 대화 · 외부 요청 없음 · 자정 전 질문 / 자정 후 답변'),
 h('p',`가상 조회 ${calls.value}회 · 분석 ${current.value===id?'이전':'갱신'} · 계정 ${owner.value??'로그아웃'}`),
 h('button',{onClick:()=>current.value=nextId},'분석 갱신 재현'),
 h('button',{onClick:()=>mounted.value=!mounted.value},mounted.value?'상위 화면 닫기':'상위 화면 다시 열기'),
 h('button',{onClick:()=>owner.value=owner.value===12?null:12},owner.value===12?'검수 로그아웃':'검수 로그인'),
 h('button',{onClick:()=>unavailable.value=true},'서버 만료 재현'),
 h('button',{onClick:finishReply},'닫힌 동안 답변 완료 재현'),
 mounted.value?h(AssistantLauncher,{contextId:current.value,scopeKey:'fixture:signal'}):null,
])}}).mount('#app')
