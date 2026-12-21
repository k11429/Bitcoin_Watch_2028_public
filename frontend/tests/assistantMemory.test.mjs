import test from 'node:test'
import assert from 'node:assert/strict'
import {AssistantMemory} from '../src/assistantMemory.ts'

const draft=()=>({id:'old-context',view:null,question:'작성 중 질문',consent:true,uncertainRequestId:'pending-request',submittedDraft:'작성 중 질문',focus:'legacy',timeframe:'4h',expired:false})
test('닫기·재마운트는 같은 범위의 고정 분석·초안·동의·미확인 요청을 복원한다',()=>{
 const memory=new AssistantMemory();memory.setAccount(12)
 const saved=draft();memory.save(12,'trend:BTC:4h',saved)
 const restored=memory.read(12,'trend:BTC:4h')
 assert.deepEqual(restored,saved);assert.notEqual(restored,saved)
 assert.equal(memory.read(12,'indicator:BTC:4h'),null)
 assert.equal(memory.read(12,'trend:ETH:4h'),null)
 assert.equal(memory.read(12,'trend:BTC:1d'),null)
 memory.setAccount(12);assert.deepEqual(memory.read(12,'trend:BTC:4h'),saved)
})
test('로그아웃·계정 변경·재로그인 때 과거 계정의 화면 기록을 재사용하지 않는다',()=>{
 const memory=new AssistantMemory();memory.setAccount(12);memory.save(12,'scope',draft())
 assert.equal(memory.read(13,'scope'),null)
 memory.setAccount(null);memory.save(12,'scope',draft());memory.setAccount(12)
 assert.equal(memory.read(12,'scope'),null)
 memory.save(12,'scope',draft());memory.setAccount(13);memory.setAccount(12)
 assert.equal(memory.read(12,'scope'),null)
})
test('다른 계정·Context의 응답은 저장하지 않으며 인증 오류 시 모든 기록을 비운다',()=>{
 const memory=new AssistantMemory();memory.setAccount(12)
 memory.save(12,'scope',{...draft(),view:{accountId:13,id:'old-context'}})
 assert.equal(memory.read(12,'scope'),null)
 memory.save(12,'scope',{...draft(),view:{accountId:12,id:'other-context'}})
 assert.equal(memory.read(12,'scope'),null)
 memory.save(12,'scope',draft());memory.clear();assert.equal(memory.read(12,'scope'),null)
})
test('만료는 읽기 전용 화면 기록을 지우지 않고 새 페이지에는 자동 복원되지 않는다',()=>{
 const memory=new AssistantMemory();memory.setAccount(12)
 memory.save(12,'scope',{...draft(),expired:true})
 assert.equal(memory.read(12,'scope').expired,true)
 const reloaded=new AssistantMemory();reloaded.setAccount(12);assert.equal(reloaded.read(12,'scope'),null)
})
