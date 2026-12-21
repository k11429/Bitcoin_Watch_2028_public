import { computed, createApp, h, provide, ref } from 'vue'
import '@fontsource-variable/noto-sans-kr'
import '../../src/style.css'
import '../../src/researchWorkspace.css'
import SignalPanel from '../../src/components/SignalPanel.vue'
import { assistantAccountKey } from '../../src/assistant'
import { AssistantMemory, assistantMemoryKey } from '../../src/assistantMemory'
import { altSignalFixture, signalAltMarket, signalFixture } from '../fixtures/signal-explanation.mjs'

// All requests are handled in memory. No authentication, live market access, AI call, or API mutation.
type Scenario = 'risk95' | 'normal' | 'zero' | 'held' | 'legacy' | 'alt' | 'stale'
const scenario = ref<Scenario>('risk95'), revision = ref(0), calls = ref(0), blocked = ref(0)
const lastSnapshot = ref('대기'), lastAt = ref('대기')
const options: [Scenario, string][] = [['risk95', '95% · 공동 59점 상한'], ['normal', '100% · 제한 없음'], ['zero', '위험 경고 · 감소 0'], ['held', '판단 보류'], ['legacy', '세부 근거 없는 옛 응답'], ['alt', 'SOL 자체 제한 추가'], ['stale', '유효 시간 경과']]
window.fetch = async (input, init) => {
  const url = new URL(String(input), location.origin), isAlt = scenario.value === 'alt'
  const expected = isAlt ? '/api/me/watchlist/signal' : '/api/v1/market/signal'
  if ((init?.method && init.method !== 'GET') || url.pathname !== expected
    || isAlt && (url.searchParams.get('provider') !== signalAltMarket.provider || url.searchParams.get('symbol') !== signalAltMarket.symbol)) {
    blocked.value++
    throw new Error('격리 검수에서는 실제 API·AI 요청을 보내지 않아요.')
  }
  const count = ++calls.value, at = new Date(Date.now() - (scenario.value === 'stale' ? 120_000 : 0)).toISOString()
  const value = isAlt ? altSignalFixture(at, count) : signalFixture(scenario.value === 'stale' ? 'risk95' : scenario.value, at, count)
  const result = isAlt ? value.analysis.result : value
  lastSnapshot.value = result.regimeSnapshotId; lastAt.value = result.asOf
  return Response.json(value)
}
createApp({ setup() {
  provide(assistantAccountKey, computed(() => 12))
  provide(assistantMemoryKey, new AssistantMemory())
  function start(value: Scenario) { scenario.value = value; calls.value = blocked.value = 0; revision.value++ }
  return () => h('main', { style: 'max-width:1280px;margin:auto;padding:14px' }, [
    h('h1', { style: 'font-size:21px' }, 'Signal 상세 근거 검수'),
    h('p', '모든 수치가 가상 예시예요. 실제 SignalPanel을 사용하되 실제 API·AI 호출은 전부 차단해요.'),
    h('p', { id: 'signal-fixture-status', role: 'status', style: 'font-size:12px;overflow-wrap:anywhere' }, `가상 조회 ${calls.value}회 · ${lastSnapshot.value} · ${lastAt.value} · 차단 ${blocked.value}회`),
    h('p', { style: 'font-size:13px' }, '느낌표를 누르면 해당 항목을 열어요. 자동 조회는 유지하되 열린 팝업은 열었던 분석에 고정돼요. 창을 닫고 다시 열면 최신 응답을 읽어요. X 또는 ESC로만 닫혀요.'),
    h('div', { style: 'display:flex;flex-wrap:wrap;gap:8px;margin:14px 0', 'aria-label': '가상 Signal 시나리오' }, options.map(([value, label]) => h('button', { type: 'button', 'aria-pressed': scenario.value === value, onClick: () => start(value) }, label))),
    h(SignalPanel, { key: revision.value, ...(scenario.value === 'alt' ? { market: signalAltMarket, accountId: 12 } : {}) }),
  ])
} }).mount('#app')
