import test from 'node:test'
import assert from 'node:assert/strict'
import {readFile} from 'node:fs/promises'
import {hasRangeContext,assistantQuestion,starterQuestions} from '../src/assistant.ts'

test('고정 AI 근거의 새 규칙 버전이 있어야 횡보장 반등을 제공한 것으로 표시한다',()=>{
  const old={kind:'RULE_COMPARISON',ruleVersion:'trend-v2.1 + btc-timing-v1'}
  assert.equal(hasRangeContext(old),false)
  assert.equal(hasRangeContext(null),false)
  assert.equal(hasRangeContext({...old,ruleVersion:old.ruleVersion+' + range-rebound-v1'}),true)
  assert.equal(hasRangeContext({...old,ruleVersion:'unknown-range-rebound-v1'}),false)
  assert.equal(hasRangeContext({kind:'SIGNAL',ruleVersion:'range-rebound-v1'}),false)
})
test('반등 관점은 같은 RULE_COMPARISON 질문에 보이는 기간과 이름만 더한다',()=>{
  assert.equal(assistantQuestion('왜 대기야?','RULE_COMPARISON','range','4h'),'[질문 기준: 4시간 (4h) · 횡보장 반등 규칙]\n왜 대기야?')
  assert.equal(starterQuestions('RULE_COMPARISON','range').length,3)
  assert.ok(starterQuestions('RULE_COMPARISON','range').every(q=>!q.includes('점수')))
})
test('이전 대화에는 반등 근거 없음 안내를 남기며 새 근거 동의 범위도 표시한다',async()=>{
  const source=await readFile(new URL('../src/components/AssistantLauncher.vue',import.meta.url),'utf8')
  assert.match(source,/이 고정 대화에는 횡보장 반등 근거가 없어요/)
  assert.match(source,/key === 'range' && !rangeContext/)
  assert.match(source,/rangeContext\?'·횡보장 반등'/)
  assert.match(source,/Closing is not a new conversation/)
})
