import { createApp, h, ref } from 'vue'
import '@fontsource-variable/noto-sans-kr'
import '../../src/style.css'
import '../../src/investment.css'
import '../../src/researchWorkspace.css'
import InvestmentBacktest from '../../src/components/InvestmentBacktest.vue'
import { solUpbit, btcUpbit, jobFixture } from '../fixtures/alt-backtest.mjs'
import type { BacktestRequest } from '../../src/backtest'

// Every fetch is served locally, including CSRF. No real account, API mutation, exchange query, or AI call.
type Scenario = 'complete' | 'network' | 'paused' | 'range' | 'short' | 'late'
const market = ref(solUpbit), scenario = ref<Scenario>('complete'), revision = ref(0)
const posts = ref(0), gets = ref(0), csrf = ref(0), blocked = ref(0), last = ref('실행 전'), header = ref('없음')
const jobs = new Map<string, { request: BacktestRequest; stage: number; scenario: Scenario; failedOnce: boolean }>()
const options: [Scenario, string][] = [['complete', '수집 → 계산 → 완료'], ['network', '연결 오류 뒤 진행 다시 확인'],
  ['paused', '수집 중단 · 보관 자료 유지'], ['range', '기간 한도 400 안내'], ['short', '주봉 118개 · 계산 보류'], ['late', '늦은 응답 중 종목 전환']]
window.fetch = async (input, init) => {
  const url = String(input), method = init?.method ?? 'GET'
  header.value = new Headers(init?.headers).get('X-Watchlist-Account') ?? '없음'
  if (url === '/api/v1/auth/csrf' && method === 'GET') {
    csrf.value++
    return Response.json({ headerName: 'X-CSRF-TOKEN', token: 'fixture-only' })
  }
  if (url === '/api/v1/market/backtests' && method === 'POST') {
    posts.value++
    const request = JSON.parse(String(init?.body)) as BacktestRequest
    if (![solUpbit.symbol, btcUpbit.symbol].includes(request.symbol) || request.provider !== 'UPBIT') {
      blocked.value++
      throw new Error('검수용 시장만 허용해요.')
    }
    if (scenario.value === 'range') return Response.json({ detail: '준비 구간을 포함해 주기당 12,000개를 넘어요. 기간을 줄여 다시 실행해 주세요.' }, { status: 400 })
    const id = `00000000-0000-4000-8000-${String(posts.value).padStart(12, '0')}`
    jobs.set(id, { request, stage: 0, scenario: scenario.value, failedOnce: false })
    if (scenario.value === 'late') await new Promise(resolve => setTimeout(resolve, 2500))
    const status = request.symbol === 'KRW-BTC' ? 'RUNNING' : 'COLLECTING'
    last.value = `${request.symbol} · ${status}`
    return Response.json(jobFixture(request, status, { id, stage: 0 }))
  }
  const job = jobs.get(url.replace('/api/v1/market/backtests/', ''))
  if (url.startsWith('/api/v1/market/backtests/') && method === 'GET' && job) {
    gets.value++
    if (job.scenario === 'network' && !job.failedOnce) {
      job.failedOnce = true
      last.value = `${job.request.symbol} · 연결 오류 (보관 진행 유지)`
      throw new TypeError('가상 연결 오류예요. 진행 다시 확인으로 이어서 조회해 주세요.')
    }
    job.stage++
    const status = job.scenario === 'paused' ? 'FAILED' : job.stage === 1 && job.request.symbol !== 'KRW-BTC' ? 'COLLECTING' : job.stage < 3 ? 'RUNNING' : 'COMPLETED'
    const result = jobFixture(job.request, status, { id: url.split('/').at(-1), stage: Math.min(job.stage, 2) })
    if (job.scenario === 'short' && result.history) {
      const weekly = result.history.ranges.find((range: { timeframe: string }) => range.timeframe === '1w')
      if (weekly) weekly.candles = Math.min(118, weekly.candles)
      result.history.storedCandles = result.history.ranges.reduce((total: number, range: { candles: number }) => total + range.candles, 0)
      if (result.result) Object.assign(result.result, { status: 'INSUFFICIENT_DATA', evaluatedBars: 0, evaluationFrom: null, evaluationThrough: null,
        strategies: [], outcomes: [], notes: ['주간 이력 118개로 준비 봉 201개를 확보하지 못했어요. 수집은 끝났지만 계산은 보류해요.'] })
    }
    last.value = `${job.request.symbol} · ${status}`
    return Response.json(result)
  }
  blocked.value++
  throw new Error('검수 페이지에서는 실제 서버로 요청하지 않아요.')
}
createApp({ setup() {
  const reset = () => { revision.value++; posts.value = gets.value = csrf.value = blocked.value = 0; last.value = '실행 전'; header.value = '없음'; jobs.clear() }
  return () => h('main', { class: 'investment-page', style: 'padding:18px;max-width:1280px;margin:auto;min-width:0' }, [
    h('h1', { style: 'font-size:22px' }, '알트 장기 이력·백테스트 검수'),
    h('p', '실제 InvestmentBacktest · 가상 Upbit SOL/BTC · 가상 계정 12 · 실제 API·AI 요청 없음'),
    h('p', { id: 'backtest-fixture-counts', role: 'status' }, `가상 POST ${posts.value}회 · 작업 GET ${gets.value}회 · CSRF ${csrf.value}회 · 차단 ${blocked.value}회`),
    h('p', { id: 'backtest-fixture-phase' }, `최근 응답: ${last.value} · 계정 헤더: ${header.value}`),
    h('div', { style: 'display:flex;gap:10px;flex-wrap:wrap;margin:12px 0' }, [
      h('button', { type: 'button', onClick: () => { market.value = market.value.symbol === solUpbit.symbol ? btcUpbit : solUpbit; revision.value++ } }, market.value.symbol === solUpbit.symbol ? 'BTC로 전환' : 'SOL로 전환'),
      h('label', ['가상 시나리오 ', h('select', { value: scenario.value, onChange: (event: Event) => { scenario.value = (event.target as HTMLSelectElement).value as Scenario; reset() } }, options.map(([value, label]) => h('option', { value }, label)))]),
      h('button', { type: 'button', onClick: reset }, '검수 초기화'),
    ]),
    h('p', '아래 실행 버튼을 누르면 가상 작업을 시작해요. 제품의 2초 조회 간격을 그대로 사용해 수집·계산·완료 상태를 확인해요.'),
    h(InvestmentBacktest, { key: `${revision.value}:${market.value.symbol}`, provider: market.value.provider, market: market.value, accountId: 12 }),
  ])
} }).mount('#app')
