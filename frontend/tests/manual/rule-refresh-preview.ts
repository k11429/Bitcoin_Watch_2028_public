import { computed, createApp, h, provide, ref } from 'vue'
import '@fontsource-variable/noto-sans-kr'
import '../../src/style.css'
import '../../src/researchWorkspace.css'
import InvestmentMarketOverview from '../../src/components/InvestmentMarketOverview.vue'
import { assistantAccountKey } from '../../src/assistant'
import { AssistantMemory, assistantMemoryKey } from '../../src/assistantMemory'
import { ruleFixture, holdRuleFixture } from '../fixtures/alt-rule-feed.mjs'

// Dedicated UI fixture: all fetch calls are handled locally. No login, AI, API write, or real market query.
const market = { provider: 'BINANCE_SPOT' as const, symbol: 'LINKUSDT', asset: 'LINK', quote: 'USDT', name: '체인링크' }
type Scenario = 'collecting' | 'complete' | 'background' | 'paused' | 'error' | 'initial-error'
const scenario = ref<Scenario>('collecting'), revision = ref(0), calls = ref(0), blocked = ref(0)
const lastSource = ref('응답 대기'), lastRefreshing = ref('응답 대기')
const options: [Scenario, string][] = [
  ['collecting', '계속 수집 · 닫기와 진행 재보기'],
  ['complete', '다음 조회에서 수집 완료 · 주봉 118개'],
  ['background', 'READY 자료의 백그라운드 갱신'],
  ['paused', '다음 조회에서 수집 중단'],
  ['error', '다음 조회에서 오류'],
  ['initial-error', '최초 조회 오류'],
]
function readyFeed() {
  const feed = ruleFixture(market, new Date().toISOString(), 12)
  const held = holdRuleFixture(ruleFixture(market, feed.asOf, 12))
  feed.source.candleCounts['1w'] = 118
  feed.periods[2] = held.periods[2]
  feed.periods[2].blockers = ['주봉 118개 · 주간 시점 계산에 201개 마감 봉 필요']
  feed.trendState.timeframes[2] = held.trendState.timeframes[2]
  feed.trendState.timeframes[2].candleCount = 118
  feed.trendState.timeframes[2].warnings = ['주봉 118개 · 주간 추세 계산에 200개 마감 봉 필요']
  feed.periods[1].context = { timeframe: '1w', status: 'INSUFFICIENT_DATA', score: null, candleThrough: null }
  feed.periods[1].blockers = ['같은 종목의 주간 방향 부족 · 새 진입 제한']
  return feed
}
window.fetch = async (input, init) => {
  const url = new URL(String(input), location.origin)
  if ((init?.method && init.method !== 'GET') || url.pathname !== '/api/v1/market/timing'
    || url.searchParams.get('provider') !== market.provider || url.searchParams.get('symbol') !== market.symbol) {
    blocked.value++
    throw new Error('검수 페이지에서는 실제 요청을 보내지 않아요.')
  }
  const call = ++calls.value, selected = scenario.value, generation = revision.value
  // Gives the initial dialog enough time to inspect, without changing production polling timers.
  await new Promise<void>((resolve, reject) => {
    const delay = setTimeout(resolve, call === 1 ? 1800 : 80)
    init?.signal?.addEventListener('abort', () => { clearTimeout(delay); reject(new DOMException('fixture-only abort', 'AbortError')) }, { once: true })
  })
  if (selected === 'initial-error' || (selected === 'error' && call > 1)) {
    if (generation === revision.value) { lastSource.value = '오류 503'; lastRefreshing.value = 'false' }
    return Response.json({ message: '가상 원천 조회 오류' }, { status: 503 })
  }
  const feed = readyFeed()
  if (selected === 'background') feed.source.refreshing = call > 1
  else if (selected !== 'complete' || call === 1) {
    holdRuleFixture(feed)
    if (selected === 'paused' && call > 1) feed.source.refreshing = false
  }
  if (generation === revision.value) {
    lastSource.value = feed.source.status
    lastRefreshing.value = String(feed.source.refreshing)
  }
  return Response.json(feed)
}
createApp({ setup() {
  provide(assistantAccountKey, computed(() => 12))
  provide(assistantMemoryKey, new AssistantMemory())
  const start = (value: Scenario) => {
    scenario.value = value
    calls.value = blocked.value = 0
    lastSource.value = lastRefreshing.value = '응답 대기'
    revision.value++
  }
  return () => h('main', { style: 'max-width:1440px;margin:auto;padding:18px' }, [
    h('h1', { style: 'font-size:21px' }, '알트 규칙 갱신 안내 검수'),
    h('p', '실제 InvestmentMarketOverview · 가상 LINK 자료 · 실제 API·AI 호출 없음'),
    h('p', { id: 'refresh-fixture-state', role: 'status' }, `가상 조회 ${calls.value}회 · 원천 ${lastSource.value} · refreshing ${lastRefreshing.value} · 차단 ${blocked.value}회`),
    h('p', '최초 응답은 1.8초 지연해요. 수집 중에는 제품의 15초 상태 조회를 그대로 사용해요. 아래 시나리오를 바꾸려면 팝업을 닫으세요. 닫은 뒤 시장 분석 새로고침으로 다음 응답도 확인할 수 있어요.'),
    h('div', { style: 'display:flex;gap:8px;flex-wrap:wrap;margin:14px 0', 'aria-label': '가상 갱신 시나리오' }, options.map(([value, label]) =>
      h('button', { type: 'button', onClick: () => start(value), 'aria-pressed': scenario.value === value }, label))),
    h(InvestmentMarketOverview, { key: revision.value, provider: market.provider, market, accountId: 12, mode: 'comparison' }),
  ])
} }).mount('#app')
