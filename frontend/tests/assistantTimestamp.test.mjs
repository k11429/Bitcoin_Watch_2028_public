import test from 'node:test'
import assert from 'node:assert/strict'
import {parseAssistantView,assistantTimestamp,assistantTurnTimestamp} from '../src/assistant.ts'
import {createServer} from 'vite'
import {createSSRApp} from 'vue'
import {renderToString} from 'vue/server-renderer'

const id='236b2d06-3441-4a92-bfd8-7aa496eea6cc'
const requested='2026-09-13T14:59:55Z',completed='2026-09-13T15:00:08Z'
const turn=()=>({requestId:id,question:'언제 분석한 거야?',answer:'고정 분석의 근거예요. [E1]',evidenceIds:['E1'],status:'COMPLETED',errorCode:'',createdAt:completed,requestedAt:requested,completedAt:completed})
function view(t=turn()){return {id,accountId:12,expiresAt:'2026-09-13T15:29:55Z',configured:true,provider:'OpenAI',model:'fixture',maxQuestions:10,
 context:{kind:'SIGNAL',title:'해설',market:'BINANCE_SPOT:BTCUSDT',timeframe:'4h',asOf:'2026-09-13T14:55:00Z',ruleVersion:'v1',guides:[],facts:[{id:'E1',label:'점수',text:'55'}]},turns:[t]}}

test('KST date and second-level time remain explicit across midnight and year boundaries',()=>{
 assert.equal(assistantTimestamp(requested),'2026. 09. 13. 23:59:55 KST')
 assert.equal(assistantTimestamp(completed),'2026. 09. 14. 00:00:08 KST')
 assert.equal(assistantTimestamp('2026-12-31T15:00:00Z'),'2027. 01. 01. 00:00:00 KST')
 assert.equal(assistantTimestamp('2026-09-14T00:00:08+09:00'),assistantTimestamp(completed))
 for(const invalid of [undefined,null,'','invalid','2026-09-14T00:00:08'])assert.equal(assistantTimestamp(invalid),'시각 기록 없음')
})

test('question, pending, completion and failure timestamps are not interchangeable',()=>{
 const t=turn();assert.equal(parseAssistantView(view(t),12,id).turns[0].requestedAt,requested)
 assert.equal(assistantTurnTimestamp(t,'question'),requested);assert.equal(assistantTurnTimestamp(t,'answer'),completed)
 Object.assign(t,{status:'PENDING',answer:'',evidenceIds:[],createdAt:requested,completedAt:null})
 assert.equal(parseAssistantView(view(t),12,id).turns[0].completedAt,null)
 assert.equal(assistantTurnTimestamp(t,'answer'),null)
 Object.assign(t,{status:'FAILED',answer:'실패',createdAt:completed,completedAt:completed})
 assert.equal(parseAssistantView(view(t),12,id).turns[0].completedAt,completed)
})

test('legacy status timestamp is not invented as a completed question timestamp',()=>{
 const t=turn();delete t.requestedAt;delete t.completedAt
 assert.equal(parseAssistantView(view(t),12,id).turns[0],t)
 assert.equal(assistantTurnTimestamp(t,'question'),null)
 assert.equal(assistantTurnTimestamp(t,'answer'),completed)
 for(const mutate of [t=>t.completedAt=requested,t=>t.requestedAt=completed,t=>t.completedAt=null,t=>delete t.requestedAt,t=>delete t.completedAt,t=>t.requestedAt='wrong',t=>t.completedAt='2026-09-13T14:00:00Z',t=>t.createdAt=requested]){
  const bad=turn();mutate(bad)
  // Equal request/finish times are valid, so use a later request for the reversed-order case.
  if(bad.requestedAt===completed&&bad.completedAt===completed)bad.requestedAt='2026-09-13T15:00:09Z'
  assert.throws(()=>parseAssistantView(view(bad),12,id))
 }
})

test('message metadata renders semantic time tags and distinct status labels without pending completion',async()=>{
 const server=await createServer({configFile:false,plugins:[(await import('@vitejs/plugin-vue')).default()],server:{middlewareMode:true,hmr:false},appType:'custom',logLevel:'error'})
 try{
  const {default:MessageTime}=await server.ssrLoadModule('/src/components/AssistantMessageTime.vue')
  const render=(t,side)=>renderToString(createSSRApp(MessageTime,{turn:t,side}))
  assert.match(await render(turn(),'question'),/질문 접수.*datetime="2026-09-13T14:59:55Z".*23:59:55 KST/)
  assert.match(await render(turn(),'answer'),/답변 완료.*00:00:08 KST/)
  assert.match(await render({...turn(),status:'FAILED'},'answer'),/오류 확인/)
  assert.doesNotMatch(await render({...turn(),status:'PENDING',completedAt:null},'answer'),/<time|답변 완료/)
  const legacy=turn();delete legacy.requestedAt;delete legacy.completedAt
  assert.match(await render(legacy,'question'),/질문 시각 기록 없음/)
 }finally{await server.close()}
})
