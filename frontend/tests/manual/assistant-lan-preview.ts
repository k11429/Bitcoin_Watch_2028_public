import { computed, createApp, h, provide, ref } from 'vue'
import '@fontsource-variable/noto-sans-kr'
import '../../src/style.css'
import AssistantLauncher from '../../src/components/AssistantLauncher.vue'
import { assistantAccountKey, type AssistantView } from '../../src/assistant'
import { AssistantMemory, assistantMemoryKey } from '../../src/assistantMemory'

// Dedicated fixture: every fetch is handled locally, including unexpected URLs.
// No real account, session lookup, market request, or paid AI request is used.
const id = '236b2d06-3441-4a92-bfd8-7aa496eea6cc'
const nativeGetRandomValues = window.crypto?.getRandomValues
const originalDescriptor = Object.getOwnPropertyDescriptor(window.crypto, 'getRandomValues')
const failed = ref(false), failureNotice = ref(''), revision = ref(0)
const gets = ref(0), csrf = ref(0), posts = ref(0), blocked = ref(0), lastId = ref('없음')
const requestIds = ref<string[]>([])
function sample(): AssistantView {
  return { id, accountId: 12, expiresAt: new Date(Date.now() + 1800000).toISOString(), configured: true,
    provider: 'OpenAI', model: 'fixture-only', maxQuestions: 10, turns: [],
    context: { kind: 'RULE_COMPARISON', title: 'LAN AI 질문 검수', market: 'BINANCE_SPOT:BTCUSDT', timeframe: '1d',
      asOf: new Date().toISOString(), ruleVersion: 'fixture-only', guides: ['검수용 가상 분석이에요.', '모든 답변은 이 페이지에서 즉시 만들어져요.'],
      facts: [{ id: 'E1', label: 'LAN 검수용 가상 근거', text: '질문 준비와 근거 연결을 확인하는 고정 자료예요. 실제 시장 데이터가 아니에요.' }] } }
}
let current = sample()
function restoreCrypto() {
  if (originalDescriptor) Object.defineProperty(window.crypto, 'getRandomValues', originalDescriptor)
  else delete (window.crypto as unknown as { getRandomValues?: unknown }).getRandomValues
  failed.value = false
  failureNotice.value = ''
}
function breakCrypto() {
  try {
    Object.defineProperty(window.crypto, 'getRandomValues', { configurable: true, writable: true,
      value: () => { throw new Error('fixture-only simulated CSPRNG failure') } })
    failed.value = true
    failureNotice.value = ''
  } catch { failureNotice.value = '이 브라우저에서는 검수용 난수 실패 재현을 지원하지 않아요.' }
}
window.addEventListener('pagehide', restoreCrypto, { once: true })
window.fetch = async (input, init) => {
  const url = String(input)
  if (url === '/api/v1/auth/csrf' && (!init?.method || init.method === 'GET')) {
    csrf.value++
    return Response.json({ headerName: 'X-CSRF-TOKEN', token: 'fixture-only' })
  }
  if (url === `/api/me/assistant/contexts/${id}` && (!init?.method || init.method === 'GET')) {
    gets.value++
    return Response.json(current)
  }
  if (url === `/api/me/assistant/contexts/${id}/messages` && init?.method === 'POST') {
    posts.value++
    const message = JSON.parse(String(init.body))
    lastId.value = message.requestId
    requestIds.value = [...requestIds.value, message.requestId]
    if (!message.consent || !/^[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/.test(message.requestId)) {
      return Response.json({ code: 'FIXTURE_INVALID_MESSAGE', message: '검수용 질문 형식 오류' }, { status: 400 })
    }
    const at = new Date().toISOString()
    current.turns.push({ requestId: message.requestId, question: message.question,
      answer: 'LAN 환경에서 질문이 정상적으로 준비되었어요. 이 답변은 페이지 내부에서 즉시 생성한 가상 답변이에요. [E1]',
      evidenceIds: ['E1'], status: 'COMPLETED', errorCode: '', createdAt: at, requestedAt: at, completedAt: at })
    return Response.json(current)
  }
  blocked.value++
  throw new Error('검수 페이지에서는 실제 네트워크 요청을 보내지 않아요.')
}
createApp({ setup() {
  provide(assistantAccountKey, computed(() => 12))
  provide(assistantMemoryKey, new AssistantMemory())
  return () => h('main', { style: 'max-width:720px;padding:24px;line-height:1.7' }, [
    h('h1', 'AI LAN 전송 검수'),
    h('p', '실제 AssistantLauncher · 가상 계정 12 · fetch 전체 대체 · 실제 API·AI 호출 0회'),
    h('dl', { 'aria-label': '브라우저 보안 API 상태' }, [
      h('dt', 'isSecureContext'), h('dd', { id: 'secure-context' }, String(window.isSecureContext)),
      h('dt', 'crypto.randomUUID'), h('dd', { id: 'random-uuid' }, typeof window.crypto?.randomUUID),
      h('dt', 'crypto.getRandomValues (native)'), h('dd', { id: 'random-values' }, typeof nativeGetRandomValues),
      h('dt', 'CSPRNG 검수 모드'), h('dd', { id: 'crypto-mode' }, failed.value ? '실패 재현' : '정상'),
    ]),
    h('p', { id: 'request-counts', role: 'status' }, `가상 GET ${gets.value}회 · 가상 CSRF ${csrf.value}회 · 가상 POST ${posts.value}회 · 차단 요청 ${blocked.value}회`),
    h('p', { id: 'unique-count' }, `서로 다른 전송 번호 ${new Set(requestIds.value).size}개`),
    h('p', { id: 'last-request-id', style: 'overflow-wrap:anywhere' }, `최근 전송 번호: ${lastId.value}`),
    h('p', '질문 창에서 동의 후 전송하면 즉시 가상 답변과 [E1] 근거가 표시돼요. 난수 실패를 확인하려면 질문 창을 닫고 아래 버튼을 누른 뒤 다시 열어 보내세요. 초안이 유지되고 POST 횟수가 늘지 않아야 해요.'),
    h('div', { style: 'display:flex;gap:10px;flex-wrap:wrap;margin:16px 0' }, [
      h('button', { type: 'button', onClick: breakCrypto, disabled: failed.value }, '난수 실패 재현'),
      h('button', { type: 'button', onClick: restoreCrypto, disabled: !failed.value }, '난수 기능 복구'),
      h('button', { type: 'button', onClick: () => { restoreCrypto(); current = sample(); gets.value = csrf.value = posts.value = blocked.value = 0; lastId.value = '없음'; requestIds.value = []; revision.value++ } }, '검수 초기화'),
    ]),
    failureNotice.value ? h('p', { role: 'alert' }, failureNotice.value) : null,
    h(AssistantLauncher, { key: revision.value, contextId: id, scopeKey: `fixture:lan:${revision.value}` }),
  ])
} }).mount('#app')
