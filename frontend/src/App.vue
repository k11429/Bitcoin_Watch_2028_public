<script setup lang="ts">
import { computed, nextTick, onMounted, onUnmounted, provide, reactive, ref, watch } from 'vue'
import AssistantLauncher from './components/AssistantLauncher.vue'
import { assistantAccountKey, explanationId } from './assistant'
import { AssistantMemory, assistantMemoryKey } from './assistantMemory'
import { describeMomentum, momentumPeriod } from './momentum'
import EnvironmentPanel from './components/EnvironmentPanel.vue'
import CompositeRegimePanel from './components/CompositeRegimePanel.vue'
import MarketUpdates from './components/MarketUpdates.vue'
import CandleCollectionStatus from './components/CandleCollectionStatus.vue'
import PersonalWatchlist from './components/PersonalWatchlist.vue'
import InvestmentWorkspace from './components/InvestmentWorkspace.vue'
import RuleWorkspace from './components/RuleWorkspace.vue'
import WatchlistRefreshBar from './components/WatchlistRefreshBar.vue'
import MarketFlowPanel from './components/MarketFlowPanel.vue'
import SignalPanel from './components/SignalWorkspace.vue'
import type { WatchMarket } from './researchWorkspace'
import './researchWorkspace.css'
import HelpHint from './components/HelpHint.vue'
import { dataQualityLabel, dataQualityHelp, trendCoverageHelp } from './dataQuality'
import { derivativesStateLabel, derivativesStatusLabel, derivativesNumber, derivativesPercent, derivativesView, derivativesFundingHelp, derivativesQualitySummary, derivativesCoverageHelp, createFundingHistoryLoader } from './derivatives'
import type { DerivativesContext, FundingHistoryResult } from './derivatives'
import FundingHistoryDetails from './components/FundingHistoryDetails.vue'
import DerivativesWindows from './components/DerivativesWindows.vue'
import { describeZone, zoneStateLabel, zoneHelpSections } from './zoneHelp'
import ZoneEvents from './components/ZoneEvents.vue'
import type { ZoneEvent } from './zoneEvents'
import TrendTimeframeEvidence from './components/TrendTimeframeEvidence.vue'
import { trendStateLabel, trendScore, trendScoreHelp, trendScoreBands, type TrendResult } from './trend'
import { describeLoginFailure } from './loginFailure'

interface CsrfToken { headerName: string; parameterName: string; token: string }
interface AuthUser {
  id: number; username: string; displayName: string; role: 'ADMIN' | 'USER'; status: string; mustChangePassword: boolean
}
type ProviderId = 'BINANCE_SPOT' | 'UPBIT'
type Timeframe = '1m' | '5m' | '15m' | '1h' | '4h' | '1d' | '1w' | '1M'
type ViewState = 'loading' | 'anonymous' | 'authenticated'
type StreamState = 'idle' | 'connecting' | 'live' | 'reconnecting' | 'offline'
type AnalysisState = 'idle' | 'loading' | 'ready' | 'error'

interface MarketTicker {
  provider: ProviderId; symbol: string; quoteAsset: 'USDT' | 'KRW'; price: number
  signedChangeRate24h: number; quoteVolume24h: number; eventTime: string; transport: 'REST' | 'WEBSOCKET'
}
interface ProviderStatus {
  provider: ProviderId; symbol: string; state: 'DISABLED' | 'STOPPED' | 'CONNECTING' | 'LIVE' | 'DEGRADED' | 'STALE'
  enabled: boolean; connected: boolean; stale: boolean; dataAgeMillis: number | null
  lastReceivedAt: string | null; lastEventAt: string | null; reconnectAttempts: number
  nextRetryAt: string | null; lastError: string | null
}
interface MarketOverview { generatedAt: string; tickers: MarketTicker[]; providers: ProviderStatus[] }
interface Candle {
  provider: ProviderId; symbol: string; timeframe: Timeframe; openTime: string; closeTime: string
  open: number; high: number; low: number; close: number; volume: number; quoteVolume: number
  closed: boolean; source: 'REST_BACKFILL' | 'WEBSOCKET'; eventTime: string; receivedAt: string
}
interface CandleGap { missingFrom: string; missingTo: string; missingCount: number }
interface CandleSeries {
  asOf: string; provider: ProviderId; symbol: string; timeframe: Timeframe; candles: Candle[]; gaps: CandleGap[]
}
interface TechnicalIndicators {
  ma20: number | null; ma60: number | null; ma120: number | null; ma200: number | null
  ema20: number | null; ema50: number | null; rsi14: number | null; macd: number | null
  macdSignal: number | null; macdHistogram: number | null; atr14: number | null
  bollingerMiddle: number | null; bollingerUpper: number | null; bollingerLower: number | null
  volume: number | null; volumeMa20: number | null
}
interface IndicatorResponse {
  asOf: string; provider: ProviderId; symbol: string; timeframe: Timeframe; candleCount: number
  latestCandleOpenTime: string | null; indicators: TechnicalIndicators
}
type ZoneType = 'SUPPORT' | 'RESISTANCE'
type ZoneState = 'WATCH' | 'APPROACH' | 'TOUCH' | 'BOUNCE' | 'BREAK' | 'CONFIRMED'
interface ZoneScoreBreakdown { touch: number; volume: number; bounce: number; recency: number; movingAverageConfluence: number; total: number }
interface PriceZone {
  type: ZoneType; lower: number; upper: number; midpoint: number; score: number; state: ZoneState
  distancePercent: number; touchCount: number; firstPivotTime: string; confirmedAt: string; lastTouchedAt: string
  breakdown: ZoneScoreBreakdown; evidence: string[]
}
interface MarketStructure {
  asOf: string; provider: ProviderId; symbol: string; timeframe: Timeframe
  zones: { asOf: string | null; currentPrice: number | null; supports: PriceZone[]; resistances: PriceZone[]
    recentEvents?: ZoneEvent[]; eventQuality?: string; eventWarnings?: string[] }
  trendState?: TrendResult
}
interface MarketOption { provider: ProviderId; symbol: string; pair: string; venue: string; description: string }
type IndicatorKey = keyof TechnicalIndicators
type IndicatorKind = 'price' | 'decimal' | 'volume'
type MovingAverageKey = 'ma20' | 'ma60' | 'ma120' | 'ma200'
interface IndicatorDefinition {
  key: IndicatorKey
  label: string
  group: '추세' | '모멘텀 · 변동성' | '밴드 · 거래량'
  kind: IndicatorKind
  meaning: string
  formula: string
  reading: string
}

const markets: MarketOption[] = [
  { provider: 'BINANCE_SPOT', symbol: 'BTCUSDT', pair: 'BTC / USDT', venue: 'BINANCE', description: '글로벌 달러 시장' },
  { provider: 'UPBIT', symbol: 'KRW-BTC', pair: 'BTC / KRW', venue: 'UPBIT', description: '국내 원화 시장' },
]
const timeframes: Timeframe[] = ['1m', '5m', '15m', '1h', '4h', '1d', '1w', '1M']
const movingAverageOptions: Array<{ key: MovingAverageKey; label: string; period: number; color: string }> = [
  { key: 'ma20', label: 'MA20', period: 20, color: '#65e6a4' },
  { key: 'ma60', label: 'MA60', period: 60, color: '#62c7ff' },
  { key: 'ma120', label: 'MA120', period: 120, color: '#f4c96b' },
  { key: 'ma200', label: 'MA200', period: 200, color: '#d58cff' },
]
const indicatorDefinitions: IndicatorDefinition[] = [
  { key: 'ma20', label: 'MA 20', group: '추세', kind: 'price', meaning: '단기 가격의 평균 방향을 보여주는 단순 이동평균입니다.', formula: '최근 20개 종가의 합 ÷ 20', reading: '현재가가 MA 위에 있으면 단기 흐름이 평균보다 강하고, 아래면 약한 상태로 봅니다.' },
  { key: 'ma60', label: 'MA 60', group: '추세', kind: 'price', meaning: '중단기 추세의 기준이 되는 60개 캔들 평균입니다.', formula: '최근 60개 종가의 합 ÷ 60', reading: 'MA 20과의 배열을 함께 보면 추세의 방향과 정렬 상태를 파악하기 쉽습니다.' },
  { key: 'ma120', label: 'MA 120', group: '추세', kind: 'price', meaning: '중장기 가격대와 추세를 완만하게 보여주는 평균선입니다.', formula: '최근 120개 종가의 합 ÷ 120', reading: '짧은 이동평균보다 반응은 느리지만 큰 흐름의 지지·저항 기준으로 활용됩니다.' },
  { key: 'ma200', label: 'MA 200', group: '추세', kind: 'price', meaning: '장기 상승·하락 추세를 구분할 때 널리 쓰는 기준선입니다.', formula: '최근 200개 종가의 합 ÷ 200', reading: '현재가가 장기간 MA 200 위인지 아래인지가 장기 추세 판단의 핵심입니다.' },
  { key: 'ema20', label: 'EMA 20', group: '추세', kind: 'price', meaning: '최근 가격에 더 큰 가중치를 주는 빠른 단기 이동평균입니다.', formula: '첫 20개는 SMA로 시작, 이후 EMA = 이전 EMA + (현재 종가 - 이전 EMA) × 2÷21', reading: 'MA 20보다 가격 변화에 빠르게 반응해 단기 방향 전환을 먼저 보여줍니다.' },
  { key: 'ema50', label: 'EMA 50', group: '추세', kind: 'price', meaning: '최근 가격을 강조하면서 중기 추세를 추적하는 이동평균입니다.', formula: '첫 50개는 SMA로 시작, 이후 EMA = 이전 EMA + (현재 종가 - 이전 EMA) × 2÷51', reading: 'EMA 20과 EMA 50의 위치와 교차로 단기·중기 추세 변화를 살펴봅니다.' },
  { key: 'rsi14', label: 'RSI 14', group: '모멘텀 · 변동성', kind: 'decimal', meaning: '최근 상승폭과 하락폭의 상대적 강도를 0~100으로 나타냅니다.', formula: 'Wilder 평균 상승폭·하락폭 14개로 RS를 구한 뒤 100 - 100÷(1+RS)', reading: '일반적으로 70 이상은 과열, 30 이하는 과매도로 보지만 추세와 함께 판단해야 합니다.' },
  { key: 'macd', label: 'MACD', group: '모멘텀 · 변동성', kind: 'price', meaning: '빠른 추세와 느린 추세의 간격으로 모멘텀 방향을 보여줍니다.', formula: '12기간 EMA - 26기간 EMA', reading: '0 위는 단기 추세가 장기 추세보다 강하고, 0 아래는 약하다는 뜻입니다.' },
  { key: 'macdSignal', label: 'MACD Signal', group: '모멘텀 · 변동성', kind: 'price', meaning: 'MACD 자체를 부드럽게 만든 신호선입니다.', formula: 'MACD 값의 9기간 EMA', reading: 'MACD가 Signal을 위로 통과하면 상승, 아래로 통과하면 하락 모멘텀 신호로 해석합니다.' },
  { key: 'macdHistogram', label: 'MACD Histogram', group: '모멘텀 · 변동성', kind: 'price', meaning: 'MACD와 신호선 사이의 거리로 모멘텀 변화를 보여줍니다.', formula: 'MACD - MACD Signal', reading: '양수 확대는 상승 모멘텀 강화, 음수 확대는 하락 모멘텀 강화를 뜻합니다.' },
  { key: 'atr14', label: 'ATR 14', group: '모멘텀 · 변동성', kind: 'price', meaning: '방향이 아니라 최근 가격 변동폭의 크기를 측정합니다.', formula: 'TR = max(고가-저가, |고가-이전종가|, |저가-이전종가|), 이후 Wilder 방식 14기간 평균', reading: '값이 커지면 변동성이 확대되고, 작아지면 가격 움직임이 잦아든 상태입니다.' },
  { key: 'bollingerUpper', label: 'BB Upper', group: '밴드 · 거래량', kind: 'price', meaning: '최근 평균 가격에서 위쪽으로 벌어진 변동성 경계입니다.', formula: '20기간 SMA + 2 × 최근 20개 종가의 모집단 표준편차', reading: '가격이 상단에 가까울수록 최근 평균 대비 높은 영역이지만 그 자체가 매도 신호는 아닙니다.' },
  { key: 'bollingerMiddle', label: 'BB Middle', group: '밴드 · 거래량', kind: 'price', meaning: '볼린저밴드의 중심이 되는 단기 평균 가격입니다.', formula: '최근 20개 종가의 합 ÷ 20 (MA 20과 동일)', reading: '가격이 중심선 위에 머무는지 아래에 머무는지로 단기 흐름을 확인합니다.' },
  { key: 'bollingerLower', label: 'BB Lower', group: '밴드 · 거래량', kind: 'price', meaning: '최근 평균 가격에서 아래쪽으로 벌어진 변동성 경계입니다.', formula: '20기간 SMA - 2 × 최근 20개 종가의 모집단 표준편차', reading: '가격이 하단에 가까울수록 최근 평균 대비 낮은 영역이지만 추세 지속 가능성도 함께 봐야 합니다.' },
  { key: 'volume', label: 'Volume', group: '밴드 · 거래량', kind: 'volume', meaning: '현재 선택한 캔들 한 개에서 거래된 BTC 수량입니다.', formula: '거래소가 제공한 최신 캔들의 기준자산 거래량', reading: '가격 움직임과 함께 거래량이 늘면 해당 움직임의 참여 강도가 커진 것으로 봅니다.' },
  { key: 'volumeMa20', label: 'Volume MA 20', group: '밴드 · 거래량', kind: 'volume', meaning: '최근 거래량의 평소 수준을 보여주는 기준선입니다.', formula: '최근 20개 캔들 거래량의 합 ÷ 20', reading: '현재 Volume이 이 값보다 크면 최근 평균보다 거래 참여가 활발한 상태입니다.' },
]

const viewState = ref<ViewState>('loading')
const workspaceTab = ref<'market' | 'market-flow' | 'watchlist' | 'signal' | 'investment' | 'trend-rule' | 'timing-rule' | 'range-rule' | 'rule-comparison'>('market')
const watchlistRefreshRevision = ref(0)
const selectedSignalMarket = ref<WatchMarket | null>(null)
const selectedRuleMarket = ref<WatchMarket | null>(null)
function openWatchlistSignal(market: WatchMarket) { selectedSignalMarket.value = market; workspaceTab.value = 'signal' }
function openWatchlistRules(market: WatchMarket) { selectedRuleMarket.value = market; workspaceTab.value = 'rule-comparison' }
function openBtcRules() { selectedRuleMarket.value = null; workspaceTab.value = 'rule-comparison' }
const csrf = ref<CsrfToken | null>(null)
const user = ref<AuthUser | null>(null)
const submitting = ref(false)
const message = ref('')
const marketMessage = ref('')
const marketOverview = ref<MarketOverview | null>(null)
const selectedProvider = ref<ProviderId>('BINANCE_SPOT')
const selectedTimeframe = ref<Timeframe>('1h')
const candleSeries = ref<CandleSeries | null>(null)
const indicatorResponse = ref<IndicatorResponse | null>(null)
const indicatorExplanationId = ref<string | null>(null)
const trendExplanationId = ref<string | null>(null)
const marketStructure = ref<MarketStructure | null>(null)
const analysisState = ref<AnalysisState>('idle')
const streamState = ref<StreamState>('idle')
const chartCanvas = ref<HTMLCanvasElement | null>(null)
const selectedMovingAverages = ref<MovingAverageKey[]>(['ma20', 'ma60', 'ma120'])
const selectedIndicatorKey = ref<IndicatorKey>('rsi14')
const indicatorDialogOpen = ref(false)
const momentumDialog = ref<HTMLDialogElement | null>(null)
const structureDialogOpen = ref(false)
const derivativesDialogOpen = ref(false)
const derivatives = ref<DerivativesContext | null>(null)
const derivativesError = ref(false)
let derivativesRequestId = 0
const fundingHistory = ref<FundingHistoryResult | { status: 'LOADING'; rows: null }>({ status: 'LOADING', rows: null })
const fundingHistoryLoader = createFundingHistoryLoader(fetch, result => {
  if (!user.value || user.value.mustChangePassword) return
  if (result.status === 'AUTH') { expireMarketSession(); return }
  fundingHistory.value = result
})
const loginForm = reactive({ username: '', password: '' })
const loginLocked = ref(false)
const passwordForm = reactive({ currentPassword: '', newPassword: '', confirmPassword: '' })

let marketSocket: WebSocket | null = null
let reconnectTimer: number | undefined
let fallbackPollTimer: number | undefined
let analysisRefreshTimer: number | undefined
let reconnectAttempt = 0
let analysisRequestId = 0
let streamWanted = false

const roleLabel = computed(() => user.value?.role === 'ADMIN' ? '관리자' : '사용자')
const marketTickers = computed(() => Object.fromEntries(
  (marketOverview.value?.tickers ?? []).map((ticker) => [ticker.provider, ticker]),
) as Partial<Record<ProviderId, MarketTicker>>)
const providerStatuses = computed(() => Object.fromEntries(
  (marketOverview.value?.providers ?? []).map((status) => [status.provider, status]),
) as Partial<Record<ProviderId, ProviderStatus>>)
const selectedMarket = computed(() => markets.find((market) => market.provider === selectedProvider.value) ?? markets[0])
const selectedTicker = computed(() => marketTickers.value[selectedProvider.value])
const selectedStatus = computed(() => providerStatuses.value[selectedProvider.value])
const latestCandle = computed(() => candleSeries.value?.candles.at(-1))
const nearestSupport = computed(() => {
  const zones = marketStructure.value?.zones
  return zones?.supports.find((zone) => zone.midpoint <= (zones.currentPrice ?? 0)) ?? zones?.supports[0]
})
const nearestResistance = computed(() => {
  const zones = marketStructure.value?.zones
  return zones?.resistances.find((zone) => zone.midpoint >= (zones.currentPrice ?? 0)) ?? zones?.resistances[0]
})
function zoneTooltip(type: ZoneType) {
  return describeZone(type, type === 'SUPPORT' ? nearestSupport.value : nearestResistance.value, {
    timeframe: selectedTimeframe.value, unit: selectedProvider.value === 'UPBIT' ? 'KRW' : 'USDT',
    referencePrice: marketStructure.value?.zones.currentPrice ?? null, asOf: marketStructure.value?.zones.asOf ?? null,
    failed: analysisState.value === 'error',
  })
}
const trendState = computed(() => marketStructure.value?.trendState)
provide(assistantAccountKey, computed(() => user.value?.id ?? null))
const assistantMemory = new AssistantMemory()
provide(assistantMemoryKey, assistantMemory)
watch(() => user.value?.id ?? null, owner => { assistantMemory.setAccount(owner); selectedRuleMarket.value = null }, { immediate: true, flush: 'sync' })
async function loadDerivatives() {
  if (!user.value || user.value.mustChangePassword) return
  const requestId = ++derivativesRequestId
  await Promise.allSettled([loadDerivativesContext(requestId), fundingHistoryLoader.load()])
}
function expireMarketSession() {
  stopMarketUpdates(); user.value = null; viewState.value = 'anonymous'
  message.value = '로그인 세션이 만료되었어요. 다시 로그인해 주세요.'
}
async function loadDerivativesContext(requestId: number) {
  try {
    const response = await fetch('/api/v1/market/derivatives')
    if (requestId !== derivativesRequestId) return
    if (response.status === 401) { expireMarketSession(); return }
    if (!response.ok) throw new Error('derivatives unavailable')
    const context = await response.json() as DerivativesContext
    if (requestId !== derivativesRequestId) return
    derivatives.value = context; derivativesError.value = false
  } catch {
    if (requestId === derivativesRequestId) { derivatives.value = null; derivativesError.value = true }
  }
}
const trendTone = computed(() => {
  const state = trendState.value?.state
  if (state === 'STRONG_UPTREND' || state === 'UPTREND') return 'positive'
  if (state === 'DOWNTREND' || state === 'STRONG_DOWNTREND') return 'negative'
  return 'neutral'
})
const connectionHealthy = computed(() => streamState.value === 'live' && selectedStatus.value?.state === 'LIVE' && !selectedStatus.value?.stale)
const chartDescription = computed(() => `${selectedMarket.value.pair} ${selectedTimeframe.value} 캔들 차트, ${candleSeries.value?.candles.length ?? 0}개 데이터`)
const momentumSummary = computed(() => describeMomentum(indicatorResponse.value?.indicators))
const momentumTime = computed(() => momentumPeriod(selectedTimeframe.value))
const momentumValues = computed(() => [
  { label: 'MACD', value: indicatorResponse.value?.indicators.macd, unit: selectedMarket.value.provider === 'UPBIT' ? 'KRW' : 'USDT' },
  { label: '신호선', value: indicatorResponse.value?.indicators.macdSignal, unit: selectedMarket.value.provider === 'UPBIT' ? 'KRW' : 'USDT' },
  { label: '히스토그램 · MACD − 신호선', value: indicatorResponse.value?.indicators.macdHistogram, unit: selectedMarket.value.provider === 'UPBIT' ? 'KRW' : 'USDT' },
  { label: 'RSI 14', value: indicatorResponse.value?.indicators.rsi14, unit: '/ 100' },
])
function formatMomentumValue(value?: number | null) {
  if (value == null) return '데이터 부족'
  if (value !== 0 && Math.abs(value) < 0.00000001) return value.toExponential(4)
  return new Intl.NumberFormat('ko-KR', { maximumFractionDigits: 8 }).format(value)
}
function openMomentumGuide() { momentumDialog.value?.showModal() }
function closeMomentumGuide() { momentumDialog.value?.close() }
function handleMomentumBackdrop(event: MouseEvent) {
  const dialog = momentumDialog.value
  if (!dialog || event.target !== dialog) return
  const rect = dialog.getBoundingClientRect()
  if (event.clientX < rect.left || event.clientX > rect.right || event.clientY < rect.top || event.clientY > rect.bottom) closeMomentumGuide()
}
const selectedIndicator = computed(() => indicatorDefinitions.find((definition) => definition.key === selectedIndicatorKey.value) ?? indicatorDefinitions[0])
const selectedIndicatorValue = computed(() => indicatorResponse.value?.indicators[selectedIndicator.value.key])
const indicatorGroups = computed(() => {
  const values = indicatorResponse.value?.indicators
  return (['추세', '모멘텀 · 변동성', '밴드 · 거래량'] as const).map((title) => ({
    title,
    items: indicatorDefinitions
      .filter((definition) => definition.group === title)
      .map((definition) => ({ ...definition, value: values?.[definition.key] })),
  }))
})

function formatPrice(ticker?: MarketTicker) {
  if (!ticker) return '수신 대기'
  return formatMarketNumber(ticker.price, ticker.quoteAsset)
}
function formatMarketNumber(value: number, quoteAsset: 'USDT' | 'KRW' = selectedTicker.value?.quoteAsset ?? 'USDT') {
  return new Intl.NumberFormat('ko-KR', {
    style: 'currency', currency: quoteAsset === 'KRW' ? 'KRW' : 'USD',
    maximumFractionDigits: quoteAsset === 'KRW' ? 0 : 2,
  }).format(value)
}
function formatRate(ticker?: MarketTicker) {
  if (!ticker) return '—'
  return new Intl.NumberFormat('ko-KR', {
    style: 'percent', minimumFractionDigits: 2, maximumFractionDigits: 2, signDisplay: 'always',
  }).format(ticker.signedChangeRate24h)
}
function formatCompact(value?: number | null) {
  if (value === undefined || value === null) return '—'
  return new Intl.NumberFormat('ko-KR', { notation: 'compact', maximumFractionDigits: 2 }).format(value)
}
function formatIndicator(value: number | null | undefined, kind: string) {
  if (value === undefined || value === null) return '데이터 부족'
  if (kind === 'decimal') return value.toFixed(2)
  if (kind === 'volume') return formatCompact(value)
  const digits = selectedTicker.value?.quoteAsset === 'KRW' ? 0 : 2
  return new Intl.NumberFormat('ko-KR', { maximumFractionDigits: digits }).format(value)
}
function formatDateTime(value?: string | null) {
  if (!value) return '—'
  return new Intl.DateTimeFormat('ko-KR', {
    month: '2-digit', day: '2-digit', hour: '2-digit', minute: '2-digit', second: '2-digit',
  }).format(new Date(value))
}
function formatAge(milliseconds?: number | null) {
  if (milliseconds === undefined || milliseconds === null) return '수신 대기'
  if (milliseconds < 1_000) return '방금 전'
  return `${Math.round(milliseconds / 1_000)}초 전`
}
function streamLabel() {
  if (streamState.value === 'live') return '브라우저 실시간 연결'
  if (streamState.value === 'connecting') return '실시간 연결 중'
  if (streamState.value === 'reconnecting') return '자동 재연결 중'
  if (streamState.value === 'offline') return 'REST 예비 연결'
  return '연결 준비'
}

async function loadMarketOverview() {
  if (!user.value || user.value.mustChangePassword) return
  try {
    const response = await fetch('/api/v1/market/overview')
    if (response.status === 401) {
      stopMarketUpdates(); user.value = null; viewState.value = 'anonymous'; return
    }
    if (!response.ok) throw new Error()
    marketOverview.value = await response.json() as MarketOverview
    marketMessage.value = ''
  } catch {
    marketMessage.value = '시장 데이터를 갱신하지 못했습니다. 자동으로 다시 시도합니다.'
  }
}

async function loadAnalysis() {
  if (!user.value || user.value.mustChangePassword) return
  const requestId = ++analysisRequestId
  analysisState.value = 'loading'
  const market = selectedMarket.value
  const params = new URLSearchParams({ provider: market.provider, symbol: market.symbol, timeframe: selectedTimeframe.value, limit: '250' })
  try {
    const [candleResponse, indicatorResult, structureResult] = await Promise.all([
      fetch(`/api/v1/market/candles?${params}`),
      fetch(`/api/v1/market/indicators?${params}`),
      fetch(`/api/v1/market/structure?${params}`).catch(() => null),
    ])
    if (!candleResponse.ok || !indicatorResult.ok) throw new Error()
    const [series, indicators, structure] = await Promise.all([
      candleResponse.json() as Promise<CandleSeries>,
      indicatorResult.json() as Promise<IndicatorResponse>,
      structureResult?.ok ? (structureResult.json() as Promise<MarketStructure>).catch(() => null) : Promise.resolve(null),
    ])
    if (requestId !== analysisRequestId) return
    candleSeries.value = series
    indicatorResponse.value = indicators
    indicatorExplanationId.value = explanationId(indicatorResult)
    trendExplanationId.value = structure ? explanationId(structureResult) : null
    marketStructure.value = structure
    analysisState.value = 'ready'
    await nextTick(); drawChart()
  } catch {
    if (requestId === analysisRequestId) { analysisState.value = 'error'; indicatorExplanationId.value = null; trendExplanationId.value = null }
  }
}

function connectMarketStream() {
  if (!streamWanted || !user.value || user.value.mustChangePassword) return
  if (marketSocket && (marketSocket.readyState === WebSocket.CONNECTING || marketSocket.readyState === WebSocket.OPEN)) return
  streamState.value = reconnectAttempt > 0 ? 'reconnecting' : 'connecting'
  const protocol = window.location.protocol === 'https:' ? 'wss:' : 'ws:'
  const socket = new WebSocket(`${protocol}//${window.location.host}/ws/v1/market`)
  marketSocket = socket
  socket.onopen = () => { reconnectAttempt = 0; streamState.value = 'live'; marketMessage.value = '' }
  socket.onmessage = (event) => {
    try { marketOverview.value = JSON.parse(event.data) as MarketOverview; marketMessage.value = '' }
    catch { marketMessage.value = '실시간 데이터 형식을 확인하지 못했습니다.' }
  }
  socket.onerror = () => socket.close()
  socket.onclose = () => {
    if (marketSocket === socket) marketSocket = null
    if (!streamWanted) { streamState.value = 'idle'; return }
    streamState.value = 'reconnecting'
    reconnectAttempt += 1
    const delay = Math.min(30_000, 1_000 * 2 ** Math.min(reconnectAttempt - 1, 5))
    window.clearTimeout(reconnectTimer)
    reconnectTimer = window.setTimeout(connectMarketStream, delay)
  }
}

function startMarketUpdates() {
  stopMarketUpdates(); streamWanted = true
  void loadMarketOverview(); void loadAnalysis(); void loadDerivatives(); connectMarketStream()
  fallbackPollTimer = window.setInterval(() => { if (streamState.value !== 'live') void loadMarketOverview() }, 10_000)
  analysisRefreshTimer = window.setInterval(() => { void loadAnalysis(); void loadDerivatives() }, 15_000)
}
function stopMarketUpdates() {
  closeMomentumGuide()
  derivativesRequestId += 1; derivatives.value = null; derivativesError.value = false; derivativesDialogOpen.value = false
  fundingHistoryLoader.invalidate(); fundingHistory.value = { status: 'LOADING', rows: null }
  streamWanted = false
  window.clearTimeout(reconnectTimer); window.clearInterval(fallbackPollTimer); window.clearInterval(analysisRefreshTimer)
  reconnectTimer = undefined; fallbackPollTimer = undefined; analysisRefreshTimer = undefined; reconnectAttempt = 0
  if (marketSocket) { marketSocket.onclose = null; marketSocket.close(1000, 'dashboard closed'); marketSocket = null }
  streamState.value = 'idle'
}

async function loadCsrf() {
  const response = await fetch('/api/v1/auth/csrf')
  if (!response.ok) throw new Error('보안 토큰을 가져오지 못했습니다.')
  csrf.value = await response.json() as CsrfToken
}
async function loadCurrentUser() {
  const response = await fetch('/api/v1/auth/me')
  if (response.status === 401) { user.value = null; viewState.value = 'anonymous'; return }
  if (!response.ok) throw new Error('사용자 정보를 확인하지 못했습니다.')
  user.value = await response.json() as AuthUser
  viewState.value = 'authenticated'
  if (!user.value.mustChangePassword) startMarketUpdates()
}
async function initialize() {
  message.value = ''
  try { await loadCsrf(); await loadCurrentUser() }
  catch (error) { message.value = error instanceof Error ? error.message : '서버 연결을 확인해 주세요.'; viewState.value = 'anonymous' }
}
async function login() {
  if (!csrf.value || submitting.value) return
  submitting.value = true; message.value = ''; loginLocked.value = false
  const body = new URLSearchParams({ username: loginForm.username, password: loginForm.password, [csrf.value.parameterName]: csrf.value.token })
  try {
    const response = await fetch('/api/v1/auth/login', { method: 'POST', headers: { 'Content-Type': 'application/x-www-form-urlencoded;charset=UTF-8' }, body })
    if (!response.ok) {
      const failure = describeLoginFailure(await response.json().catch(() => null))
      loginLocked.value = failure.locked; message.value = failure.message; loginForm.password = ''
      await loadCsrf(); return
    }
    loginForm.password = ''; loginLocked.value = false; await loadCsrf(); await loadCurrentUser()
  } catch { loginLocked.value = false; message.value = '로그인 서버에 연결할 수 없습니다.' }
  finally { submitting.value = false }
}
async function logout() {
  if (!csrf.value || submitting.value) return
  submitting.value = true
  try { await fetch('/api/v1/auth/logout', { method: 'POST', headers: { [csrf.value.headerName]: csrf.value.token } }) }
  finally {
    stopMarketUpdates(); marketOverview.value = null; candleSeries.value = null; indicatorResponse.value = null; marketStructure.value = null
    user.value = null; viewState.value = 'anonymous'; passwordForm.currentPassword = ''; passwordForm.newPassword = ''; passwordForm.confirmPassword = ''
    await loadCsrf(); submitting.value = false
  }
}
async function changePassword() {
  if (!csrf.value || !user.value || submitting.value) return
  message.value = ''
  if (passwordForm.newPassword !== passwordForm.confirmPassword) { message.value = '새 비밀번호가 서로 일치하지 않습니다.'; return }
  submitting.value = true
  try {
    const response = await fetch('/api/v1/auth/change-password', {
      method: 'POST', headers: { 'Content-Type': 'application/json', [csrf.value.headerName]: csrf.value.token },
      body: JSON.stringify({ currentPassword: passwordForm.currentPassword, newPassword: passwordForm.newPassword }),
    })
    if (!response.ok) {
      const error = await response.json().catch(() => null) as { message?: string } | null
      message.value = error?.message ?? '비밀번호를 변경하지 못했습니다.'; return
    }
    passwordForm.currentPassword = ''; passwordForm.newPassword = ''; passwordForm.confirmPassword = ''; await loadCurrentUser()
  } catch { message.value = '비밀번호 변경 중 연결 오류가 발생했습니다.' }
  finally { submitting.value = false }
}
function selectMarket(provider: ProviderId) { if (selectedProvider.value !== provider) selectedProvider.value = provider }
function toggleMovingAverage(key: MovingAverageKey) {
  if (selectedMovingAverages.value.includes(key)) {
    selectedMovingAverages.value = selectedMovingAverages.value.filter((selected) => selected !== key)
  } else if (selectedMovingAverages.value.length < 3) {
    selectedMovingAverages.value = [...selectedMovingAverages.value, key]
  }
  void nextTick(drawChart)
}
function movingAverageValue(key: MovingAverageKey) { return indicatorResponse.value?.indicators[key] }
function movingAverageWindowLabel(period: number) {
  if (selectedTimeframe.value === '1M') return `${period}개월`
  if (selectedTimeframe.value === '1w') return `${period}주`
  if (selectedTimeframe.value === '1d') return `${period}일`
  const timeframeMinutes = { '1m': 1, '5m': 5, '15m': 15, '1h': 60, '4h': 240 }[selectedTimeframe.value]
  const totalMinutes = period * (timeframeMinutes ?? 1)
  if (totalMinutes % 1_440 === 0) return `${totalMinutes / 1_440}일`
  if (totalMinutes % 60 === 0) return `${totalMinutes / 60}시간`
  return `${totalMinutes}분`
}
function openStructureDetails() { structureDialogOpen.value = true }
function closeStructureDetails() { structureDialogOpen.value = false }
function openIndicatorGuide(key: IndicatorKey) { selectedIndicatorKey.value = key; indicatorDialogOpen.value = true }
function closeIndicatorGuide() { indicatorDialogOpen.value = false }
function handleGlobalKeydown(event: KeyboardEvent) {
  if (event.key === 'Escape') { closeMomentumGuide(); closeIndicatorGuide(); closeStructureDetails(); derivativesDialogOpen.value = false }
}

function drawChart() {
  const canvas = chartCanvas.value
  const allCandles = candleSeries.value?.candles ?? []
  const visibleStart = Math.max(0, allCandles.length - 100)
  const candles = allCandles.slice(visibleStart)
  const movingAverageSeries = movingAverageOptions
    .filter((average) => selectedMovingAverages.value.includes(average.key))
    .map((average) => ({ ...average, values: calculateSimpleMovingAverage(allCandles, average.period).slice(visibleStart) }))
  const visibleZones = [nearestSupport.value, nearestResistance.value]
    .filter((zone): zone is PriceZone => zone != null && zone.distancePercent <= 8)
  if (!canvas) return
  const rect = canvas.getBoundingClientRect()
  const width = Math.max(320, rect.width); const height = Math.max(260, rect.height); const dpr = window.devicePixelRatio || 1
  canvas.width = Math.floor(width * dpr); canvas.height = Math.floor(height * dpr)
  const context = canvas.getContext('2d'); if (!context) return
  context.setTransform(dpr, 0, 0, dpr, 0, 0); context.clearRect(0, 0, width, height)
  if (candles.length === 0) return
  const padding = { top: 58, right: 88, bottom: 34, left: 10 }
  const chartWidth = width - padding.left - padding.right; const chartHeight = height - padding.top - padding.bottom
  const movingAveragePrices = movingAverageSeries.flatMap((average) => average.values.filter((value): value is number => value !== null))
  const zonePrices = visibleZones.flatMap((zone) => [zone.lower, zone.upper])
  const low = Math.min(...candles.map((candle) => candle.low), ...movingAveragePrices, ...zonePrices)
  const high = Math.max(...candles.map((candle) => candle.high), ...movingAveragePrices, ...zonePrices)
  const range = Math.max(high - low, high * 0.001); const min = low - range * 0.06; const max = high + range * 0.06
  const y = (price: number) => padding.top + ((max - price) / (max - min)) * chartHeight
  context.font = `500 13px ${getComputedStyle(canvas).fontFamily}`; context.textAlign = 'left'; context.textBaseline = 'middle'
  for (let index = 0; index <= 4; index += 1) {
    const ratio = index / 4; const lineY = padding.top + chartHeight * ratio; const value = max - (max - min) * ratio
    context.strokeStyle = 'rgba(179, 207, 191, 0.10)'; context.lineWidth = 1; context.beginPath()
    context.moveTo(padding.left, lineY); context.lineTo(width - padding.right, lineY); context.stroke()
    context.fillStyle = '#b8c9bf'; context.fillText(formatChartAxis(value), width - padding.right + 10, lineY)
  }
  visibleZones.forEach((zone) => {
    const support = zone.type === 'SUPPORT'
    const bandTop = y(zone.upper); const bandBottom = y(zone.lower)
    context.fillStyle = support ? 'rgba(101,230,164,.12)' : 'rgba(255,120,106,.12)'
    context.fillRect(padding.left, bandTop, chartWidth, Math.max(1, bandBottom - bandTop))
    context.setLineDash([4, 4]); context.strokeStyle = support ? 'rgba(101,230,164,.6)' : 'rgba(255,120,106,.6)'
    context.beginPath(); context.moveTo(padding.left, y(zone.midpoint)); context.lineTo(width - padding.right, y(zone.midpoint)); context.stroke(); context.setLineDash([])
    context.fillStyle = support ? '#65e6a4' : '#ff786a'; context.textAlign = 'left'
    context.fillText(`${support ? 'S' : 'R'} ${zone.score}`, padding.left + 5, y(zone.midpoint) - 8)
  })
  const step = chartWidth / candles.length; const bodyWidth = Math.max(1.5, Math.min(7, step * 0.62))
  candles.forEach((candle, index) => {
    const x = padding.left + step * index + step / 2; const color = candle.close >= candle.open ? '#70e5a7' : '#ff786a'
    context.strokeStyle = color; context.fillStyle = color; context.lineWidth = 1; context.beginPath()
    context.moveTo(x, y(candle.high)); context.lineTo(x, y(candle.low)); context.stroke()
    const bodyTop = Math.min(y(candle.open), y(candle.close)); const bodyHeight = Math.max(1.4, Math.abs(y(candle.open) - y(candle.close)))
    context.fillRect(x - bodyWidth / 2, bodyTop, bodyWidth, bodyHeight)
  })
  movingAverageSeries.forEach((average) => {
    context.strokeStyle = average.color; context.lineWidth = 2; context.lineJoin = 'round'; context.beginPath()
    let started = false
    average.values.forEach((value, index) => {
      if (value === null) return
      const x = padding.left + step * index + step / 2
      if (!started) { context.moveTo(x, y(value)); started = true }
      else context.lineTo(x, y(value))
    })
    if (started) context.stroke()
  })
  const last = candles.at(-1)
  if (last) {
    const lastY = y(last.close); context.setLineDash([4, 4]); context.strokeStyle = 'rgba(131, 247, 188, 0.48)'
    context.beginPath(); context.moveTo(padding.left, lastY); context.lineTo(width - padding.right, lastY); context.stroke(); context.setLineDash([])
    context.fillStyle = '#83f7bc'; context.fillText(formatChartAxis(last.close), width - padding.right + 10, lastY)
  }
  const labelIndexes = [0, Math.floor((candles.length - 1) / 2), candles.length - 1]
  context.textBaseline = 'bottom'
  labelIndexes.forEach((index, labelIndex) => {
    const candle = candles[index]; if (!candle) return
    context.textAlign = labelIndex === 0 ? 'left' : labelIndex === 2 ? 'right' : 'center'; context.fillStyle = '#b8c9bf'
    context.fillText(formatChartTime(candle.openTime), padding.left + step * index + step / 2, height - 4)
  })
}
function calculateSimpleMovingAverage(candles: Candle[], period: number) {
  const result: Array<number | null> = []
  let sum = 0
  candles.forEach((candle, index) => {
    sum += candle.close
    if (index >= period) sum -= candles[index - period].close
    result.push(index >= period - 1 ? sum / period : null)
  })
  return result
}
function formatChartAxis(value: number) {
  const locale = selectedTicker.value?.quoteAsset === 'KRW' ? 'ko-KR' : 'en-US'
  return new Intl.NumberFormat(locale, { notation: 'compact', maximumFractionDigits: 1 }).format(value)
}
function formatChartTime(value: string) {
  const options: Intl.DateTimeFormatOptions = selectedTimeframe.value === '1M'
    ? { year: '2-digit', month: '2-digit' }
    : selectedTimeframe.value === '1d' || selectedTimeframe.value === '1w'
    ? { month: '2-digit', day: '2-digit' }
    : { month: '2-digit', day: '2-digit', hour: '2-digit', minute: '2-digit' }
  return new Intl.DateTimeFormat('ko-KR', options).format(new Date(value))
}

watch([selectedProvider, selectedTimeframe], () => { indicatorExplanationId.value = null; trendExplanationId.value = null; candleSeries.value = null; indicatorResponse.value = null; marketStructure.value = null; void loadAnalysis() })
watch(candleSeries, async () => { await nextTick(); drawChart() })
watch(workspaceTab, async value => { if (value === 'market') { await nextTick(); drawChart() } })
onMounted(() => {
  window.addEventListener('resize', drawChart)
  window.addEventListener('keydown', handleGlobalKeydown)
  void document.fonts.ready.then(drawChart)
  void initialize()
})
onUnmounted(() => { window.removeEventListener('resize', drawChart); window.removeEventListener('keydown', handleGlobalKeydown); stopMarketUpdates() })
</script>

<template>
  <main class="app-shell" :class="{ 'dashboard-shell': viewState === 'authenticated' && !user?.mustChangePassword }">
    <header class="topbar">
      <a class="brand" href="#" aria-label="BTC Watch 2028 홈"><span class="brand-mark">₿</span><span>BTC WATCH <strong>2028</strong></span></a>
      <div v-if="user && !user.mustChangePassword" class="topbar-actions">
        <div class="topbar-live" :class="{ healthy: connectionHealthy }"><span class="status-dot" aria-hidden="true"></span>{{ streamLabel() }}</div>
        <span class="account-summary">{{ user.displayName }} · {{ roleLabel }}</span>
        <button class="logout-button" type="button" :disabled="submitting" @click="logout">로그아웃</button>
      </div>
      <div v-else class="security-label">SESSION PROTECTED</div>
    </header>

    <section v-if="viewState === 'loading'" class="center-state" aria-live="polite"><div class="scanner" aria-hidden="true"></div><p>보안 세션 확인 중</p></section>

    <section v-else-if="viewState === 'anonymous'" class="auth-layout">
      <div class="auth-intro">
        <span class="eyebrow">SECURE MARKET INTELLIGENCE</span>
        <h1>흐름을 읽고,<br><em>근거로 판단합니다.</em></h1>
        <p>실시간 시세와 기술지표를 한 화면에 모았습니다. 개인의 투자 정보와 관제 데이터는 계정별 세션으로 안전하게 분리됩니다.</p>
        <dl class="security-facts"><div><dt>AUTH</dt><dd>Server Session</dd></div><div><dt>DATA</dt><dd>PostgreSQL 18</dd></div><div><dt>STREAM</dt><dd>WebSocket Live</dd></div></dl>
      </div>
      <form class="auth-panel" @submit.prevent="login">
        <div class="panel-number">05</div>
        <div class="form-heading"><span>WELCOME BACK</span><h2>대시보드 로그인</h2><p>등록된 관제 계정으로 접속하세요.</p></div>
        <label><span>아이디</span><input v-model.trim="loginForm.username" name="username" autocomplete="username" required autofocus></label>
        <label><span>비밀번호</span><input v-model="loginForm.password" name="password" type="password" autocomplete="current-password" required></label>
        <p v-if="message" class="form-message" :class="{ locked: loginLocked }" role="alert">{{ message }}</p>
        <button class="primary-button" type="submit" :disabled="submitting">{{ submitting ? '확인 중' : '관제실 입장' }}<span aria-hidden="true">→</span></button>
        <p class="form-note">로그인 정보는 암호화된 서버 세션으로 처리됩니다.</p>
      </form>
    </section>

    <section v-else-if="user?.mustChangePassword" class="password-layout">
      <div><span class="eyebrow">FIRST SIGN-IN</span><h1>새 비밀번호로<br><em>계정을 보호하세요.</em></h1><p class="lead">최초 로그인 보안 절차입니다. 변경을 마치면 관제 화면을 사용할 수 있습니다.</p></div>
      <form class="auth-panel" @submit.prevent="changePassword">
        <div class="form-heading"><span>REQUIRED</span><h2>비밀번호 변경</h2><p>12자 이상, 문자·숫자·특수문자를 포함하세요.</p></div>
        <label><span>현재 비밀번호</span><input v-model="passwordForm.currentPassword" type="password" autocomplete="current-password" required></label>
        <label><span>새 비밀번호</span><input v-model="passwordForm.newPassword" type="password" autocomplete="new-password" minlength="12" required></label>
        <label><span>새 비밀번호 확인</span><input v-model="passwordForm.confirmPassword" type="password" autocomplete="new-password" minlength="12" required></label>
        <p v-if="message" class="form-message" role="alert">{{ message }}</p>
        <button class="primary-button" type="submit" :disabled="submitting">변경하고 계속 <span aria-hidden="true">→</span></button>
        <button class="text-button" type="button" @click="logout">로그아웃</button>
      </form>
    </section>

    <section v-else class="dashboard">
      <p v-if="marketMessage" class="market-message" role="status">{{ marketMessage }}</p>

      <nav class="workspace-nav" aria-label="투자 분석 화면">
        <button type="button" :class="{ active: workspaceTab === 'market' }" :aria-pressed="workspaceTab === 'market'" @click="workspaceTab = 'market'">BTC 시장 관제</button>
        <button type="button" :class="{ active: workspaceTab === 'market-flow' }" :aria-pressed="workspaceTab === 'market-flow'" @click="workspaceTab = 'market-flow'">시장 국면·수급</button>
        <button type="button" :class="{ active: workspaceTab === 'trend-rule' }" :aria-pressed="workspaceTab === 'trend-rule'" @click="workspaceTab = 'trend-rule'">추세 방향 규칙</button>
        <button type="button" :class="{ active: workspaceTab === 'timing-rule' }" :aria-pressed="workspaceTab === 'timing-rule'" @click="workspaceTab = 'timing-rule'">매매 시점 규칙</button>
        <button type="button" :class="{ active: workspaceTab === 'range-rule' }" :aria-pressed="workspaceTab === 'range-rule'" @click="workspaceTab = 'range-rule'">횡보장 반등 규칙</button>
        <button type="button" :class="{ active: workspaceTab === 'rule-comparison' }" :aria-pressed="workspaceTab === 'rule-comparison'" @click="workspaceTab = 'rule-comparison'">세 규칙 비교</button>
        <button type="button" :class="{ active: workspaceTab === 'investment' }" :aria-pressed="workspaceTab === 'investment'" @click="workspaceTab = 'investment'">내 투자 판단 · 장기·매매</button>
        <button type="button" :class="{ active: workspaceTab === 'watchlist' }" :aria-pressed="workspaceTab === 'watchlist'" @click="workspaceTab = 'watchlist'">내 관심종목 · 알트 비교</button>
        <button type="button" :class="{ active: workspaceTab === 'signal' }" :aria-pressed="workspaceTab === 'signal'" @click="workspaceTab = 'signal'">Signal 분석 <small>연구용</small></button>
      </nav>
      <WatchlistRefreshBar v-if="user" :key="user.id" :account-id="user.id" @completed="watchlistRefreshRevision++" @expired="expireMarketSession" />
      <MarketFlowPanel v-if="workspaceTab === 'market-flow' && user" :key="user.id" :is-admin="user.role === 'ADMIN'" @expired="expireMarketSession" />
      <RuleWorkspace v-if="user && ['trend-rule', 'timing-rule', 'range-rule', 'rule-comparison'].includes(workspaceTab)" :key="user.id" :account-id="user.id" :refresh-revision="watchlistRefreshRevision" :provider="selectedProvider" :initial-market="selectedRuleMarket" :mode="workspaceTab === 'trend-rule' ? 'legacy' : workspaceTab === 'timing-rule' ? 'timing' : workspaceTab === 'range-rule' ? 'range' : 'comparison'" @market="selectedRuleMarket = $event" @watchlist="workspaceTab = 'watchlist'" @expired="expireMarketSession" />
      <InvestmentWorkspace v-if="workspaceTab === 'investment' && user" :key="user.id" :account-id="user.id" @expired="expireMarketSession" />
      <PersonalWatchlist v-if="workspaceTab === 'watchlist' && user" :key="user.id" :account-id="user.id" @signal="openWatchlistSignal" @rules="openWatchlistRules" @expired="expireMarketSession" />
      <SignalPanel v-if="workspaceTab === 'signal' && user" :key="user.id" :account-id="user.id" :refresh-revision="watchlistRefreshRevision" :initial-market="selectedSignalMarket" @expired="expireMarketSession" />
      <div v-show="workspaceTab === 'market'">

      <div class="market-hero" aria-live="polite">
        <div><span>{{ selectedMarket.venue }} · {{ selectedMarket.pair }}</span><strong>{{ formatPrice(selectedTicker) }}</strong></div>
        <div class="hero-change" :class="{ down: (selectedTicker?.signedChangeRate24h ?? 0) < 0 }"><b>{{ formatRate(selectedTicker) }}</b><span>24시간 변동</span></div>
        <dl><div><dt>24H 거래대금</dt><dd>{{ formatCompact(selectedTicker?.quoteVolume24h) }}</dd></div><div><dt>최근 수신</dt><dd>{{ formatAge(selectedStatus?.dataAgeMillis) }}</dd></div><div><dt>수신 방식</dt><dd>{{ selectedTicker?.transport ?? '대기 중' }}</dd></div></dl>
      </div>

      <div class="dashboard-grid">
        <aside class="watchlist panel" aria-label="시장 목록">
          <div class="panel-title"><div><span>BTC MARKETS</span><h2>시장 선택</h2></div><b>2</b></div>
          <button v-for="market in markets" :key="market.provider" type="button" class="watch-item" :class="{ selected: selectedProvider === market.provider }" :aria-pressed="selectedProvider === market.provider" @click="selectMarket(market.provider)">
            <span class="coin-mark">₿</span><span class="watch-copy"><b>{{ market.pair }}</b><small>{{ market.description }}</small></span>
            <span class="watch-price"><b>{{ formatPrice(marketTickers[market.provider]) }}</b><small :class="{ down: (marketTickers[market.provider]?.signedChangeRate24h ?? 0) < 0 }">{{ formatRate(marketTickers[market.provider]) }}</small></span>
          </button>
          <div class="watch-note"><span>V1 COVERAGE</span><p>현재는 BTC 달러·원화 시장을 집중 관제합니다.</p></div>
        </aside>

        <section class="chart-panel panel">
          <div class="chart-header">
            <div><span>PRICE ACTION</span><h2>{{ selectedMarket.pair }} 캔들</h2></div>
            <div class="timeframe-tabs" role="tablist" aria-label="차트 시간봉">
              <button v-for="timeframe in timeframes" :key="timeframe" type="button" role="tab" :aria-selected="selectedTimeframe === timeframe" :class="{ active: selectedTimeframe === timeframe }" @click="selectedTimeframe = timeframe">{{ timeframe }}</button>
            </div>
          </div>
          <div class="chart-stage" :class="{ loading: analysisState === 'loading' }">
            <canvas ref="chartCanvas" role="img" :aria-label="chartDescription"></canvas>
            <div class="chart-ma-legend" aria-label="차트 이동평균선 선택">
              <button
                v-for="average in movingAverageOptions"
                :key="average.key"
                type="button"
                class="chart-ma-toggle"
                :class="{ selected: selectedMovingAverages.includes(average.key), unavailable: movingAverageValue(average.key) == null }"
                :style="`--ma-color: ${average.color}`"
                :aria-pressed="selectedMovingAverages.includes(average.key)"
                :disabled="!selectedMovingAverages.includes(average.key) && selectedMovingAverages.length >= 3"
                @click="toggleMovingAverage(average.key)"
              >
                <i aria-hidden="true"></i><span>{{ average.label }} <small>{{ movingAverageWindowLabel(average.period) }}</small></span><b>{{ formatIndicator(movingAverageValue(average.key), 'price') }}</b>
              </button>
              <em>최대 3개</em>
            </div>
            <div v-if="analysisState === 'loading' && !candleSeries" class="chart-overlay" aria-live="polite"><div class="scanner" aria-hidden="true"></div><span>캔들 불러오는 중</span></div>
            <div v-else-if="analysisState === 'error'" class="chart-overlay error" role="alert"><span>차트 데이터를 가져오지 못했습니다.</span><button type="button" @click="loadAnalysis">다시 시도</button></div>
            <div v-else-if="analysisState === 'ready' && candleSeries?.candles.length === 0" class="chart-overlay"><span>아직 저장된 캔들이 없습니다.</span></div>
          </div>
          <div class="chart-footer"><span>최근 {{ candleSeries?.candles.length ?? 0 }}개 캔들</span><span>{{ latestCandle?.closed ? '마감 캔들' : '진행 중 캔들' }}</span><span>갱신 {{ formatDateTime(candleSeries?.asOf) }}</span></div>
        </section>

        <aside class="indicator-panel panel">
          <div class="panel-title indicator-heading"><div><span>TECHNICAL SIGNALS</span><h2>기술지표</h2></div><button type="button" class="signal-chip momentum-trigger" :class="momentumSummary.tone" aria-haspopup="dialog" aria-controls="momentum-dialog" :aria-label="`${momentumTime.label} ${momentumSummary.label} 상세 설명`" @click="openMomentumGuide">{{ momentumSummary.label }} <span aria-hidden="true">ⓘ</span></button></div>
          <div v-if="analysisState === 'error'" class="indicator-empty">지표를 불러오지 못했습니다.</div>
          <div v-else class="indicator-groups">
            <section v-for="group in indicatorGroups" :key="group.title">
              <h3>{{ group.title }} <span>항목을 누르면 설명</span></h3>
              <div class="indicator-list">
                <button
                  v-for="item in group.items"
                  :key="item.key"
                  type="button"
                  class="indicator-row"
                  :class="{ selected: selectedIndicatorKey === item.key }"
                  :aria-pressed="selectedIndicatorKey === item.key"
                  :aria-label="`${item.label} 설명 보기`"
                  @click="openIndicatorGuide(item.key)"
                >
                  <span>{{ item.label }}</span>
                  <b :class="{ unavailable: item.value == null }">{{ formatIndicator(item.value, item.kind) }}</b>
                </button>
              </div>
            </section>
          </div>
        </aside>

        <section class="market-map panel" aria-label="지지 저항과 추세 상태">
          <header class="market-map-header">
            <div><span>MARKET STRUCTURE · {{ selectedTimeframe }}</span><h2>지지·저항과 추세 상태</h2></div>
            <button type="button" :disabled="!marketStructure" @click="openStructureDetails">근거 자세히</button>
          </header>
          <div v-if="marketStructure" class="market-map-grid">
            <article class="regime-summary" :class="trendTone">
              <span>BTC 추세 상태 · 마감 캔들 기준</span><strong>{{ trendStateLabel(trendState?.state) }}</strong>
              <b data-testid="aggregate-trend-score">
                <small><HelpHint label="종합 방향 점수" :text="trendScoreHelp" small-text :sections="[
                  { title: '일간 점수와 무엇이 다른가요?', body: '일간은 일봉 하나의 추세 점수, 종합은 4시간·일간·주간을 함께 반영한 점수예요. 차트에서 선택한 시간봉과는 별도로 계산해요.' },
                  { title: '계산 방법', body: '종합 = 반올림(4시간 점수 × 25% + 일간 점수 × 45% + 주간 점수 × 30%)\n각 주기는 50점에서 이동평균·기울기·고점/저점·거래량·변동성 조정의 가감점을 반영해요.' },
                  { title: '이번 분석의 실제 점수', body: (trendState?.timeframes?.map(frame => `${frame.timeframe === '4h' ? '4시간' : frame.timeframe === '1d' ? '일간' : frame.timeframe === '1w' ? '주간' : frame.timeframe} ${trendScore(frame.score)} × ${frame.weight}%`).join('\n') || '주기별 자료를 기다리고 있어요.') + '\n→ 종합 ' + trendScore(trendState?.score) + ' · ' + trendStateLabel(trendState?.state) + '\n' + (analysisState === 'error' ? '갱신 실패 · 마지막 수신 자료' : analysisState === 'loading' ? '갱신 중 · 마지막 수신 자료' : dataQualityLabel(trendState?.quality ?? 'INSUFFICIENT_DATA')) + ' · ' + formatDateTime(trendState?.asOf) },
                  { title: '어떻게 읽나요?', body: '40~59점은 중립·조건 혼재예요. 51점은 상승 확률 51%나 매수 신호가 아니에요. Funding·OI·VIX·MVRV를 더한 종합 BTC Regime 또는 Signal 점수와도 달라요.\n필수 주기 자료가 부족하면 종합 판단을 보류하고, 남은 주기의 비중을 늘려 계산하지 않아요.' },
                ]" /></small>
                {{ trendScore(trendState?.score) }}
              </b>
              <small v-if="trendState"><HelpHint :label="dataQualityLabel(trendState.quality)" :text="dataQualityHelp(trendState.quality)" /> · <HelpHint :label="`데이터 ${trendState.coveragePercent}%`" :text="trendCoverageHelp" /> · 종합 Regime 아님</small>
              <small v-else>새 추세 분석 응답을 기다리고 있어요.</small>
              <AssistantLauncher :context-id="trendExplanationId" :scope-key="`trend:${selectedProvider}:${selectedTimeframe}`" trigger-label="종합 추세 질문" initial-question="여기 표시된 종합 추세 점수는 어떻게 계산됐어?" />
              <button type="button" class="trend-rule-chat-link" @click="openBtcRules">세 규칙 비교와 AI 해설 <span aria-hidden="true">→</span></button>
            </article>
            <HelpHint label="가까운 지지 Zone" action-class="zone-summary support" small-text :text="zoneTooltip('SUPPORT')" :sections="zoneHelpSections(zoneTooltip('SUPPORT'))" @activate="openStructureDetails">
              <span>가까운 지지 Zone ⓘ</span>
              <strong v-if="nearestSupport">{{ formatIndicator(nearestSupport.lower, 'price') }} ~ {{ formatIndicator(nearestSupport.upper, 'price') }}</strong><strong v-else>탐색 중</strong>
              <small v-if="nearestSupport">{{ zoneStateLabel(nearestSupport.state, 'SUPPORT') }} · 거리 {{ nearestSupport.distancePercent.toFixed(2) }}% · {{ nearestSupport.score }}점</small>
            </HelpHint>
            <HelpHint v-slot="{ showHelp, hideHelp }" label="가까운 저항 Zone" action-class="zone-summary resistance" hover-label-only small-text :text="zoneTooltip('RESISTANCE')" :sections="zoneHelpSections(zoneTooltip('RESISTANCE'))" @activate="openStructureDetails">
              <span class="zone-hover-label" data-help-label @pointerenter="showHelp" @pointerleave="hideHelp">가까운 저항 Zone ⓘ</span>
              <strong v-if="nearestResistance">{{ formatIndicator(nearestResistance.lower, 'price') }} ~ {{ formatIndicator(nearestResistance.upper, 'price') }}</strong><strong v-else>탐색 중</strong>
              <small v-if="nearestResistance">{{ zoneStateLabel(nearestResistance.state, 'RESISTANCE') }} · 거리 {{ nearestResistance.distancePercent.toFixed(2) }}% · {{ nearestResistance.score }}점</small>
            </HelpHint>
          </div>
          <div v-else class="market-map-loading">{{ analysisState === 'loading' ? '구조를 계산하는 중입니다.' : '구조 분석을 가져오지 못했어요. 다음 갱신에 다시 시도해요.' }}</div>
          <ZoneEvents v-if="marketStructure" compact :events="marketStructure.zones.recentEvents" :quality="marketStructure.zones.eventQuality" :warnings="marketStructure.zones.eventWarnings" :unit="selectedProvider === 'UPBIT' ? 'KRW' : 'USDT'" @details="openStructureDetails" />
          <button type="button" class="derivatives-strip" @click="derivativesDialogOpen = true">
            <span>BTC 파생환경</span>
            <strong>{{ derivativesError ? '연결 확인 필요' : derivativesStateLabel(derivatives?.state) }}</strong>
            <small v-if="derivatives">{{ derivativesQualitySummary(derivatives.providers) }} · 근거 확보율 {{ derivatives.coveragePercent }}%</small>
            <span class="derivatives-strip-action">Funding · OI 자세히 →</span>
          </button>
          <EnvironmentPanel />
          <CompositeRegimePanel />
          <MarketUpdates v-if="user" :key="user.id" :account-id="user.id" @expired="expireMarketSession" />
        </section>

        <CandleCollectionStatus v-if="user" :key="user.id" :provider="selectedProvider" :symbol="selectedMarket.symbol"
          :browser-state="streamState" @expired="expireMarketSession" />
      </div>
      </div>
    </section>

    <Teleport to="body">
      <dialog id="momentum-dialog" ref="momentumDialog" class="indicator-dialog momentum-dialog" aria-labelledby="momentum-dialog-title" aria-describedby="momentum-reason" @cancel.prevent="closeMomentumGuide" @click="handleMomentumBackdrop">
        <header>
          <div><span>{{ selectedMarket.venue }} · {{ selectedMarket.pair }} · {{ momentumTime.label }}</span><h2 id="momentum-dialog-title">{{ momentumSummary.label }}은 무슨 뜻인가요?</h2></div>
          <button type="button" autofocus aria-label="모멘텀 설명 닫기" @click="closeMomentumGuide">×</button>
        </header>
        <div class="dialog-section"><span>지금 이 표시가 나온 이유</span><p id="momentum-reason">{{ momentumSummary.reason }}</p></div>
        <div class="dialog-section formula">
          <span>{{ momentumTime.label }} 기준 계산</span>
          <p>MACD = {{ momentumTime.fast }} EMA − {{ momentumTime.slow }} EMA<br>신호선 = MACD의 {{ momentumTime.signal }} EMA<br>히스토그램 = MACD − 신호선</p>
          <p>EMA는 최근 가격에 더 큰 비중을 주는 지수이동평균입니다. 기간은 평균의 반응 속도를 정하는 설정이며, 해당 기간 이전의 영향이 딱 잘리는 단순평균은 아닙니다.</p>
          <p v-if="selectedTimeframe === '1M'">M은 월봉입니다. 하루 이틀이 아닌 월 단위의 긴 흐름을 봅니다. ‘하락 모멘텀’은 앞으로 계속 하락하거나 이번 달 종가가 반드시 내려간다는 예측이 아닙니다.</p>
        </div>
        <div class="dialog-section">
          <span>현재 계산값 · 표시용 반올림 전 값으로 판정</span>
          <dl class="momentum-values"><div v-for="metric in momentumValues" :key="metric.label"><dt>{{ metric.label }}</dt><dd>{{ formatMomentumValue(metric.value) }} <small v-if="metric.value != null">{{ metric.unit }}</small></dd></div></dl>
          <p v-if="analysisState === 'error'">갱신에 실패해 마지막 성공 값을 표시하고 있습니다. 최신 판단으로 보지 마세요.</p>
          <p v-else-if="analysisState === 'loading'">지표를 갱신 중입니다. 값이 있으면 마지막 성공 응답 기준입니다.</p>
        </div>
        <div class="dialog-section">
          <span>표시 순서와 해석의 한계</span>
          <p>먼저 RSI 14({{ momentumTime.rsi }} 설정)가 70 이상이면 과열, 30 이하이면 과매도를 표시합니다. 그 외에는 히스토그램이 양수면 상승, 음수면 하락, 0이면 중립입니다. 값이 없으면 데이터 부족으로 표시합니다.</p>
          <p>지금은 히스토그램의 부호만 봅니다. 약세가 더 심해지는지, 음수이지만 회복 중인지는 구분하지 않습니다. 종합 Regime이나 매수·매도 신호도 아닙니다.</p>
        </div>
        <p class="dialog-note">응답 시각 {{ formatDateTime(indicatorResponse?.asOf) }} · 최근 분석 캔들 시작 {{ formatDateTime(indicatorResponse?.latestCandleOpenTime) }}<br>이 기술지표는 진행 중인 캔들도 포함할 수 있어 캔들이 마감되기 전 값과 표시가 바뀔 수 있습니다. 마감된 캔들만 사용하는 BTC 추세 상태와는 계산 기준이 다릅니다.</p>
      </dialog>
    </Teleport>

    <Teleport to="body">
      <div v-if="indicatorDialogOpen" class="modal-backdrop" @click.self="closeIndicatorGuide">
        <section class="indicator-dialog" role="dialog" aria-modal="true" :aria-labelledby="`indicator-title-${selectedIndicator.key}`">
          <header>
            <div><span>INDICATOR GUIDE · {{ selectedTimeframe }}</span><h2 :id="`indicator-title-${selectedIndicator.key}`">{{ selectedIndicator.label }}</h2><AssistantLauncher :context-id="indicatorExplanationId" :scope-key="`indicator:${selectedProvider}:${selectedTimeframe}`" :initial-question="`${selectedIndicator.label} 값의 의미와 계산 방법을 설명해줘`" /></div>
            <button type="button" aria-label="지표 설명 닫기" @click="closeIndicatorGuide">×</button>
          </header>
          <div class="dialog-current"><span>현재 값</span><strong>{{ formatIndicator(selectedIndicatorValue, selectedIndicator.kind) }}</strong><small>{{ selectedMarket.pair }} · {{ selectedTimeframe }} 기준</small></div>
          <div class="dialog-section"><span>무슨 지표인가요?</span><p>{{ selectedIndicator.meaning }}</p></div>
          <div class="dialog-section formula"><span>어떻게 계산하나요?</span><p>{{ selectedIndicator.formula }}</p></div>
          <div class="dialog-section"><span>어떻게 읽나요?</span><p>{{ selectedIndicator.reading }}</p></div>
          <p class="dialog-note">지표는 방향을 단정하는 신호가 아니라, 가격·거래량과 함께 판단하는 참고 값입니다.</p>
        </section>
      </div>
    </Teleport>

    <Teleport to="body">
      <div v-if="structureDialogOpen && marketStructure" class="modal-backdrop" @click.self="closeStructureDetails">
        <section class="indicator-dialog structure-dialog" role="dialog" aria-modal="true" aria-labelledby="structure-dialog-title">
          <header>
            <div><span>MARKET STRUCTURE · {{ selectedMarket.pair }}</span><h2 id="structure-dialog-title">Zone과 추세 상태 근거</h2></div>
            <button type="button" aria-label="시장 구조 설명 닫기" @click="closeStructureDetails">×</button>
          </header>
          <div class="zone-color-guide"><HelpHint label="초록색 · 지지 후보" small-text :text="zoneTooltip('SUPPORT')" :sections="zoneHelpSections(zoneTooltip('SUPPORT'))" /> · <HelpHint label="붉은색 · 저항 후보" small-text :text="zoneTooltip('RESISTANCE')" :sections="zoneHelpSections(zoneTooltip('RESISTANCE'))" /><p>색은 구간의 종류이며 강도나 매수·매도 신호가 아니에요. ⓘ를 누르면 자세한 뜻을 볼 수 있어요.</p></div>
          <template v-if="trendState">
            <div class="structure-regime-detail" :class="trendTone">
              <div><span>BTC 추세 상태 · {{ trendState.ruleVersion }}</span><strong>{{ trendStateLabel(trendState.state) }}</strong><small>{{ trendState.summary }}</small></div>
              <b class="direction-total"><span>방향 점수</span>{{ trendScore(trendState.score) }}</b>
            </div>
            <div class="trend-method">
              <p><b>마감된 캔들만 분석</b> · 4시간 25% + 일봉 45% + 주봉 30% · <HelpHint :label="`데이터 확보율 ${trendState.coveragePercent}%`" :text="trendCoverageHelp" /></p>
              <p>{{ trendScoreHelp }}</p>
              <p>각 주기는 50점에서 시작해 MA 최대 ±30, 고점·저점 ±10, 거래량 최대 ±5를 반영해요. ATR 급증은 중립 쪽으로 최대 5점 조정해요.</p>
              <details><summary>방향 점수 구간과 판단 보류</summary><p>{{ trendScoreBands }}</p><p>‘높음’은 해당 방향의 조건이 우세한 점수 구간이며 큰 상승폭·하락폭을 뜻하지 않아요. 세 주기 중 하나라도 필수 데이터가 부족하면 전체 판단을 보류해요.</p></details>
              <small>아래 실제 변화는 주기마다 비교 기간이 달라요. 10봉 전부터 4시간봉은 40시간, 일봉은 10일, 주봉은 10주이며 합산하거나 새 등급에 반영하지 않아요.</small>
            </div>
            <div class="trend-evidence-grid">
              <TrendTimeframeEvidence v-for="evidence in trendState.timeframes" :key="evidence.timeframe" :evidence="evidence" :unit="selectedProvider === 'UPBIT' ? 'KRW' : 'USDT'" />
            </div>
          </template>
          <p v-else class="dialog-note">추세 분석 응답을 기다리고 있어요.</p>
          <p class="trend-zone-basis">지지·저항 구간도 마감된 캔들을 기준으로 확인해요. 기준 시각 {{ formatDateTime(marketStructure.zones.asOf ?? undefined) }} · 진행 중인 차트 가격과 다를 수 있어요.</p>
          <ZoneEvents :events="marketStructure.zones.recentEvents" :quality="marketStructure.zones.eventQuality" :warnings="marketStructure.zones.eventWarnings" :unit="selectedProvider === 'UPBIT' ? 'KRW' : 'USDT'" />
          <div class="zone-detail-columns">
            <section>
              <h3>지지 Zone</h3>
              <article v-for="zone in marketStructure.zones.supports" :key="`support-${zone.midpoint}`" class="zone-detail support">
                <div><strong>{{ formatIndicator(zone.lower, 'price') }} ~ {{ formatIndicator(zone.upper, 'price') }}</strong><b>{{ zone.score }}점</b></div>
                <p>{{ zoneStateLabel(zone.state, zone.type) }} · 거리 {{ zone.distancePercent.toFixed(2) }}% · 확정 Pivot {{ zone.touchCount }}회</p>
                <small>Pivot 확정 {{ formatDateTime(zone.confirmedAt) }}</small>
                <ul><li v-for="reason in zone.evidence" :key="reason">{{ reason }}</li></ul>
                <dl><div><dt>Touch</dt><dd>{{ zone.breakdown.touch }}</dd></div><div><dt>거래량</dt><dd>{{ zone.breakdown.volume }}</dd></div><div><dt>반응</dt><dd>{{ zone.breakdown.bounce }}</dd></div><div><dt>최근성</dt><dd>{{ zone.breakdown.recency }}</dd></div><div><dt>MA 밀집</dt><dd>{{ zone.breakdown.movingAverageConfluence }}</dd></div></dl>
              </article>
            </section>
            <section>
              <h3>저항 Zone</h3>
              <article v-for="zone in marketStructure.zones.resistances" :key="`resistance-${zone.midpoint}`" class="zone-detail resistance">
                <div><strong>{{ formatIndicator(zone.lower, 'price') }} ~ {{ formatIndicator(zone.upper, 'price') }}</strong><b>{{ zone.score }}점</b></div>
                <p>{{ zoneStateLabel(zone.state, zone.type) }} · 거리 {{ zone.distancePercent.toFixed(2) }}% · 확정 Pivot {{ zone.touchCount }}회</p>
                <small>Pivot 확정 {{ formatDateTime(zone.confirmedAt) }}</small>
                <ul><li v-for="reason in zone.evidence" :key="reason">{{ reason }}</li></ul>
                <dl><div><dt>Touch</dt><dd>{{ zone.breakdown.touch }}</dd></div><div><dt>거래량</dt><dd>{{ zone.breakdown.volume }}</dd></div><div><dt>반응</dt><dd>{{ zone.breakdown.bounce }}</dd></div><div><dt>최근성</dt><dd>{{ zone.breakdown.recency }}</dd></div><div><dt>MA 밀집</dt><dd>{{ zone.breakdown.movingAverageConfluence }}</dd></div></dl>
              </article>
            </section>
          </div>
          <p class="dialog-note">Pivot은 좌우 2개 봉이 모두 마감된 이후에만 확정하며, Zone 점수는 Touch·거래량·반응 크기·최근성·MA 밀집을 합산합니다.</p>
        </section>
      </div>
    </Teleport>
    <Teleport to="body">
      <div v-if="derivativesDialogOpen" class="modal-backdrop" @click.self="derivativesDialogOpen = false">
        <section class="indicator-dialog derivatives-dialog" role="dialog" aria-modal="true" aria-labelledby="derivatives-dialog-title">
          <header>
            <div><span>BTCUSDT 무기한 선물 · 현물 시장 선택과 무관</span><h2 id="derivatives-dialog-title">Funding·미결제약정 환경</h2></div>
            <button type="button" aria-label="파생환경 설명 닫기" @click="derivativesDialogOpen = false">×</button>
          </header>
          <DerivativesWindows v-if="user" :key="user.id" @expired="expireMarketSession" />
          <template v-if="derivatives">
            <div class="derivatives-intro">
              <strong>{{ derivativesStateLabel(derivatives.state) }} · {{ derivativesStatusLabel(derivatives.quality) }}</strong>
              <p class="derivatives-quality-summary"><HelpHint :label="derivativesQualitySummary(derivatives.providers)" :text="`${derivatives.summary}\n\n${derivativesFundingHelp}`" small-text /></p>
              <p>기존 위험 판단은 가격·OI의 1시간 변화와 최근 정산 완료 Funding을 사용해요. 위 구간별 비교표의 정산 전 요율을 위험 점수에 추가하지는 않아요.</p>
              <small>{{ derivatives.ruleVersion }} · 60초 수집 · <HelpHint :label="`근거 확보율 ${derivatives.coveragePercent}%`" :text="derivativesCoverageHelp" small-text /></small>
            </div>
            <details class="derivatives-evidence"><summary>기존 1시간 위험 판단·정산 근거 보기</summary>
            <div class="derivatives-provider-grid">
              <article v-for="provider in derivatives.providers" :key="provider.provider" class="derivatives-provider">
                <div class="derivatives-provider-heading"><h3>{{ provider.provider === 'BYBIT' ? 'Bybit' : 'Binance Futures' }}</h3><span :class="{ warning: provider.status !== 'READY' }">{{ derivativesStatusLabel(provider.status) }}</span></div>
                <p class="derivatives-provider-state">가격·OI: {{ derivativesView(provider).priceOi }} <small>· {{ derivativesView(provider).priceOiQuality }}</small></p>
                <ul v-if="derivativesView(provider).risks.length" class="derivatives-warnings derivatives-risk-signals"><li v-for="risk in derivativesView(provider).risks" :key="risk.id">{{ risk.label }}</li></ul>
                <p v-else class="derivatives-timing">{{ derivativesView(provider).noRisk }}</p>
                <p class="derivatives-timing"><HelpHint :label="`Funding: ${derivativesView(provider).fundingQuality}`" :text="derivativesFundingHelp" small-text /></p>
                <dl v-if="provider.metrics" class="derivatives-metrics">
                  <div><dt>최근 정산 Funding · 원값</dt><dd>{{ derivativesView(provider).rawFunding }} <small>/ {{ derivativesView(provider).interval }}</small></dd></div>
                  <div><dt>8시간 환산 비율</dt><dd>{{ derivativesView(provider).normalizedFunding }}</dd></div>
                  <div><dt>미결제약정 · 단측</dt><dd>{{ derivativesNumber(provider.metrics.openInterestBtc) }} BTC</dd></div>
                  <div><dt>OI 추정 명목금액</dt><dd>{{ derivativesNumber(provider.metrics.openInterestNotionalUsdt, 0) }} USDT</dd></div>
                  <div><dt>OI 변화 · 1시간</dt><dd>{{ derivativesPercent(provider.metrics.openInterestChangePercent) }}</dd></div>
                  <div><dt>가격 변화 · 1시간</dt><dd>{{ derivativesPercent(provider.metrics.priceChangePercent) }}</dd></div>
                </dl>
                <div v-if="provider.metrics" class="derivatives-timing">
                  <p>가격·OI 구간 {{ formatDateTime(provider.metrics.windowStart) }} → {{ formatDateTime(provider.metrics.windowEnd) }}</p>
                  <p>Funding 정산 {{ formatDateTime(provider.metrics.fundingAt) }}</p>
                </div>
                <p class="derivatives-timing">수신 {{ formatDateTime(provider.receivedAt) }} · 시도 {{ formatDateTime(provider.lastAttemptAt) }}</p>
                <FundingHistoryDetails :provider="provider.provider" :rows="fundingHistory.rows" :status="fundingHistory.status" />
                <details v-if="provider.evidence.length" class="derivatives-evidence">
                  <summary>어떻게 계산하고 해석하나요?</summary>
                  <p v-for="reason in provider.evidence" :key="reason.id">{{ reason.text }}</p>
                </details>
                <ul class="derivatives-warnings"><li v-for="warning in provider.warnings" :key="warning">{{ warning }}</li></ul>
              </article>
            </div>
            <p class="dialog-note">가격·OI 패턴과 Funding 경고를 따로 확인하며, 유효한 경고 중 가장 높은 수준을 종합 Regime 위험에 반영해요. 방향 점수에는 중복 가산하지 않으며 매수·매도 Signal은 아니에요. 초기 임계값은 성능 검증 전 규칙이에요. 오래되거나 미확인인 값은 참고로 남기되 유효 판단에서 제외해요.</p>
            </details>
          </template>
          <div v-else class="derivatives-intro"><p>{{ derivativesError ? '파생환경을 가져오지 못했어요. 기존 시세와 차트는 계속 사용할 수 있어요.' : '공개 파생 데이터를 가져오는 중이에요.' }}</p><button type="button" class="logout-button" @click="loadDerivatives">다시 확인</button></div>
        </section>
      </div>
    </Teleport>
  </main>
</template>
