import test from 'node:test'
import assert from 'node:assert/strict'
import { readFile } from 'node:fs/promises'
import { webcrypto } from 'node:crypto'
import { runInNewContext } from 'node:vm'
import ts from 'typescript'
import { computed, nextTick, ref, watch } from 'vue'
import * as assistant from '../src/assistant.ts'
import { AssistantMemory, assistantMemoryKey } from '../src/assistantMemory.ts'
import { createRequestId } from '../src/requestId.ts'

const id = '236b2d06-3441-4a92-bfd8-7aa496eea6cc'
const uuidV4 = /^[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/
const source = await readFile(new URL('../src/components/AssistantLauncher.vue', import.meta.url), 'utf8')
// Execute actual setup/send/load functions; only browser bindings and I/O are supplied.
const script = source.match(/<script setup lang="ts">([\s\S]*?)<\/script>/)[1].replace(/^import .*$/gm, '')
const compiled = ts.transpileModule(script, { compilerOptions: { target: ts.ScriptTarget.ES2022, module: ts.ModuleKind.ESNext } }).outputText
const noRandomUUID = { getRandomValues: bytes => webcrypto.getRandomValues(bytes) }

function fixture() {
  const at = new Date().toISOString()
  return { id, accountId: 12, expiresAt: new Date(Date.now() + 1800000).toISOString(), configured: true,
    provider: 'OpenAI', model: 'fixture', maxQuestions: 10, turns: [],
    context: { kind: 'RULE_COMPARISON', title: 'LAN 전송 검수', market: 'BINANCE_SPOT:BTCUSDT', timeframe: '1d',
      asOf: at, ruleVersion: 'fixture', guides: ['가상 분석', '외부 요청 없음'], facts: [{ id: 'E1', label: '가상 근거', text: '가상 규칙 판단' }] } }
}

async function harness({ crypto = noRandomUUID, holdPost = false, failPost = false, prepareQuestion = assistant.assistantQuestion } = {}) {
  const owner = ref(12), calls = [], response = fixture(), memory = new AssistantMemory()
  let finishPost
  const gate = holdPost ? new Promise(resolve => { finishPost = resolve }) : Promise.resolve()
  const fetcher = async (url, options = {}) => {
    calls.push({ url, options })
    if (url === '/api/v1/auth/csrf') return Response.json({ headerName: 'X-CSRF-TOKEN', token: 'fixture-only' })
    assert.ok(url === `/api/me/assistant/contexts/${id}` || url === `/api/me/assistant/contexts/${id}/messages`, 'only fixture URLs are permitted')
    if (options.method === 'POST') {
      await gate
      if (failPost) throw new TypeError('fixture response interrupted')
      const message = JSON.parse(options.body), at = new Date().toISOString()
      response.turns.push({ requestId: message.requestId, question: message.question, answer: '가상 답변 [E1]', evidenceIds: ['E1'],
        status: 'COMPLETED', errorCode: '', createdAt: at, requestedAt: at, completedAt: at })
    }
    return Response.json(response)
  }
  const bindings = {
    ...assistant, computed, nextTick, ref, watch, AssistantMemory, assistantMemoryKey, Error,
    AbortController, setTimeout, clearTimeout, useId: () => 'lan-test', onUnmounted: () => {}, defineExpose: () => {},
    defineProps: () => ({ contextId: id, scopeKey: 'lan-test' }),
    inject: key => key === assistant.assistantAccountKey ? owner : memory,
    assistantQuestion: prepareQuestion, createRequestId: () => createRequestId(crypto),
    requestAssistant: (account, context, signal, message) => assistant.requestAssistant(account, context, signal, message, fetcher),
  }
  const component = runInNewContext(`(() => { ${compiled}\nreturn { open, close, load, send, question, error, consent, busy, view, expired, frozenId, uncertainRequestId, submittedDraft }; })()`, bindings)
  await component.open()
  calls.length = 0
  component.question.value = '  두 규칙이 왜 달라?  '
  component.consent.value = true
  return { ...component, owner, calls, response, finishPost, posts: () => calls.filter(call => call.options.method === 'POST') }
}

test('실제 send()가 LAN의 getRandomValues로 UUID를 만들고 질문·동의를 한 번 POST한다', async () => {
  const app = await harness()
  await app.send()
  assert.equal(app.posts().length, 1)
  assert.equal(app.calls.filter(call => call.url.endsWith('/csrf')).length, 1)
  const post = app.posts()[0], message = JSON.parse(post.options.body)
  assert.match(message.requestId, uuidV4)
  assert.equal(message.question, assistant.assistantQuestion('두 규칙이 왜 달라?', 'RULE_COMPARISON', 'comparison', '1d'))
  assert.equal(message.consent, true)
  assert.equal(post.options.headers['X-Assistant-Account'], '12')
  assert.equal(post.options.headers['X-CSRF-TOKEN'], 'fixture-only')
  assert.equal(app.view.value.turns[0].answer, '가상 답변 [E1]')
  assert.equal(app.question.value, '')
  assert.equal(app.uncertainRequestId.value, null)
  assert.equal(app.submittedDraft.value, null)
  assert.equal(app.busy.value, false)
  assert.equal(app.error.value, '')
})

test('난수 API가 없거나 예외가 나도 send()는 실패를 표시하고 초안과 동의를 유지한다', async () => {
  for (const crypto of [{}, { getRandomValues() { throw new Error('private browser failure') } }]) {
    const app = await harness({ crypto }), draft = app.question.value
    await assert.doesNotReject(app.send())
    assert.equal(app.calls.length, 0, 'CSRF 요청과 POST 모두 준비 실패 후 실행하지 않는다')
    assert.equal(app.question.value, draft)
    assert.equal(app.consent.value, true)
    assert.match(app.error.value, /질문은 아직 전송되지 않았어요/)
    assert.doesNotMatch(app.error.value, /private browser failure/)
    assert.equal(app.uncertainRequestId.value, null)
    assert.equal(app.submittedDraft.value, null)
    assert.equal(app.busy.value, false)
    crypto.getRandomValues = noRandomUUID.getRandomValues
    await app.send()
    assert.equal(app.posts().length, 1, 'API 복구 뒤 사용자가 다시 보내면 정확히 한 번 전송한다')
    assert.equal(app.error.value, '')
  }
})

test('질문 준비 오류도 전송 전에 잡고 작성 내용을 유지한다', async () => {
  const app = await harness({ prepareQuestion() { throw new Error('질문 기준을 확인해 주세요.') } })
  const draft = app.question.value
  await assert.doesNotReject(app.send())
  assert.equal(app.error.value, '질문 기준을 확인해 주세요.')
  assert.equal(app.question.value, draft)
  assert.equal(app.calls.length, 0)
  assert.equal(app.uncertainRequestId.value, null)
})

test('동의·활성 대화·계정·기한·대기 상태 검사를 유지한다', async () => {
  const cases = [
    app => { app.consent.value = false },
    app => { app.close() },
    app => { app.owner.value = null },
    app => { app.frozenId.value = null },
    app => { app.view.value.configured = false },
    app => { app.expired.value = true },
    app => { app.view.value.expiresAt = '2020-01-01T00:00:00Z' },
    app => { app.view.value.turns.push({ status: 'PENDING' }) },
    app => { app.view.value.turns = Array.from({ length: 10 }, () => ({ status: 'COMPLETED' })) },
    app => { app.question.value = '가'.repeat(1201) },
  ]
  for (const change of cases) {
    const app = await harness()
    change(app)
    await app.send()
    assert.equal(app.calls.length, 0, change.toString())
    assert.equal(app.uncertainRequestId.value, null)
  }
})

test('중복 클릭은 대기 중 POST를 한 번만 실행한다', async () => {
  const app = await harness({ holdPost: true })
  const first = app.send()
  try {
    await app.send()
    await new Promise(setImmediate)
    assert.equal(app.posts().length, 1)
    assert.equal(app.busy.value, true)
    assert.match(app.uncertainRequestId.value, uuidV4)
  } finally { app.finishPost(); await first }
  assert.equal(app.posts().length, 1)
  assert.equal(app.view.value.turns.length, 1)
})

test('전송 뒤 수신 실패는 요청 번호와 초안을 보존하며 자동 재전송하지 않는다', async () => {
  const app = await harness({ failPost: true }), draft = app.question.value
  await app.send()
  const requestId = app.uncertainRequestId.value
  assert.match(requestId, uuidV4)
  assert.equal(app.submittedDraft.value, draft)
  assert.equal(app.question.value, draft)
  await app.send()
  assert.equal(app.posts().length, 1)
  const at = new Date().toISOString()
  app.response.turns.push({ requestId, question: draft, answer: '복구한 가상 답변 [E1]', evidenceIds: ['E1'],
    status: 'COMPLETED', errorCode: '', createdAt: at, requestedAt: at, completedAt: at })
  await app.load()
  assert.equal(app.posts().length, 1, '상태 확인은 GET만 실행한다')
  assert.equal(app.view.value.turns[0].requestId, requestId)
  assert.equal(app.uncertainRequestId.value, null)
  assert.equal(app.question.value, '')
})
