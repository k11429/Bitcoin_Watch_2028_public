import test from 'node:test'
import assert from 'node:assert/strict'
import { explanationId, parseAssistantView, requestAssistant, starterQuestions, assistantQuestion, ruleQuestionPrefix, ruleFocusLabels, ruleTimeframeLabels } from '../src/assistant.ts'
const id = '236b2d06-3441-4a92-bfd8-7aa496eea6cc', at = '2026-09-10T05:00:00Z'
function view() { return { id, accountId: 12, expiresAt: at, configured: true, provider: 'OpenAI', model: 'gpt-5.6-terra', maxQuestions: 10,
  context: { kind: 'SIGNAL', title: 'Signal 점수 해설', market: 'BINANCE_SPOT:BTCUSDT', timeframe: '4h', asOf: at, ruleVersion: 'v1', guides: ['안내'], facts: [{ id: 'E1', label: '점수', text: '55점' }] },
  turns: [{ requestId: id, question: '왜?', answer: '근거 [E1]', evidenceIds: ['E1'], status: 'COMPLETED', errorCode: '', createdAt: at }] } }
test('응답 헤더와 계정·근거가 일치하는 AI 해설만 허용한다', () => {
  assert.equal(explanationId(new Response(null, { headers: { 'X-Explanation-Context': id } })), id)
  assert.equal(parseAssistantView(view(), 12, id).context.facts[0].id, 'E1')
  const wrong = view(); wrong.accountId = 13; assert.throws(() => parseAssistantView(wrong, 12, id))
  const invented = view(); invented.turns[0].evidenceIds = ['E99']; assert.throws(() => parseAssistantView(invented, 12, id))
  assert.equal(starterQuestions('TREND').length, 3)
})
test('시장 수급 고정 근거는 허용하되 계정·근거 검증은 유지한다',()=>{
  const flow=view();flow.context.kind='MARKET_FLOW';flow.context.ruleVersion='market-flow-v2.0';assert.equal(parseAssistantView(flow,12,id).context.kind,'MARKET_FLOW');assert.equal(starterQuestions('MARKET_FLOW').length,3)
  assert.throws(()=>parseAssistantView(flow,13,id));flow.turns[0].evidenceIds=['E999'];assert.throws(()=>parseAssistantView(flow,12,id))
})
test('POST 전에 CSRF를 받고 질문과 동의를 정확히 한 번 전송한다', async () => {
  const calls = []
  const fetcher = async (url, options) => {
    calls.push({ url, options })
    if (url.includes('/csrf')) return new Response(JSON.stringify({ headerName: 'X-CSRF-TOKEN', token: 'fixture' }), { status: 200, headers: { 'Content-Type': 'application/json' } })
    return new Response(JSON.stringify(view()), { status: 200, headers: { 'Content-Type': 'application/json' } })
  }
  const message = { requestId: id, question: '왜?', consent: true }
  await requestAssistant(12, id, new AbortController().signal, message, fetcher)
  assert.equal(calls.length, 2); assert.equal(calls[1].options.method, 'POST')
  assert.equal(calls[1].options.headers['X-Assistant-Account'], '12'); assert.equal(calls[1].options.headers['X-CSRF-TOKEN'], 'fixture')
  assert.deepEqual(JSON.parse(calls[1].options.body), message)
})
test('두 규칙 근거도 계정·근거 검증을 통과해야 하고 알 수 없는 분석은 거부한다', () => {
  const comparison = view(); comparison.context.kind = 'RULE_COMPARISON'
  assert.equal(parseAssistantView(comparison, 12, id).context.kind, 'RULE_COMPARISON')
  comparison.context.kind = 'UNKNOWN'; assert.throws(() => parseAssistantView(comparison, 12, id))
})
test('각 질문에 관점과 기간을 기록하고 접두어를 포함한 최대 길이를 지킨다', () => {
  assert.deepEqual(ruleFocusLabels, { comparison: '규칙 비교', legacy: '추세 방향 규칙', timing: '매매 시점 규칙', range: '횡보장 반등 규칙' })
  assert.equal(starterQuestions('RULE_COMPARISON')[0], '제공된 규칙들의 판단과 적용 상황을 나란히 설명해줘')
  for (const focus of Object.keys(ruleFocusLabels)) for (const timeframe of Object.keys(ruleTimeframeLabels)) {
    const prefix = ruleQuestionPrefix(focus, timeframe)
    assert.match(prefix, new RegExp(timeframe)); assert.ok(prefix.includes(ruleFocusLabels[focus]))
    assert.equal(assistantQuestion(' 왜 대기야? ', 'RULE_COMPARISON', focus, timeframe), prefix + '왜 대기야?')
    assert.equal(assistantQuestion('가'.repeat(1200-prefix.length), 'RULE_COMPARISON', focus, timeframe).length, 1200)
    assert.throws(() => assistantQuestion('가'.repeat(1201-prefix.length), 'RULE_COMPARISON', focus, timeframe))
    assert.equal(starterQuestions('RULE_COMPARISON', focus).length, 3)
  }
  assert.equal(assistantQuestion('종합 추세는?', 'TREND', 'comparison', '1d'), '종합 추세는?')
  assert.throws(() => assistantQuestion('  ', 'RULE_COMPARISON', 'comparison', '1d'))
})
test('역할 이름을 변경해도 저장된 질문과 답변 원문을 다시 쓰지 않는다', () => {
  const saved = view(); saved.context.kind = 'RULE_COMPARISON'
  saved.turns[0].question = '기존 규칙과 신규 규칙을 설명해줘'
  saved.turns[0].answer = '기존 추세와 신규 시점의 차이 [E1]'
  const accepted = parseAssistantView(saved, 12, id)
  assert.equal(accepted.turns[0].question, saved.turns[0].question)
  assert.equal(accepted.turns[0].answer, saved.turns[0].answer)
})
