<script setup lang="ts">
import { computed, onMounted, onUnmounted, ref } from 'vue'
import AssistantLauncher from './AssistantLauncher.vue'
import { explanationId } from '../assistant'
import HelpHint from './HelpHint.vue'
import EnvironmentMetricHelp from './EnvironmentMetricHelp.vue'
import RegimeHelpText from './RegimeHelpText.vue'
import IndicatorChanges from './IndicatorChanges.vue'
import TrendTimeframeEvidence from './TrendTimeframeEvidence.vue'
import PublicationHistory from './PublicationHistory.vue'
import MarketDataEvidence from './MarketDataEvidence.vue'
import MarketRefreshControl from './MarketRefreshControl.vue'
import { dataQualityLabel, dataQualityHelp } from '../dataQuality'
import { trendScoreHelp, type TrendEvidence } from '../trend'
import { regimeDirection, regimeRisk, regimeCycle, regimeMvrvMetric, regimeReasonText, regimeCoverageHelp, regimeAreaCoverageHelp, regimeRiskHelp } from '../regime'
import { derivativesView, derivativesQualitySummary, derivativesFundingHelp } from '../derivatives'
import type { DerivativesProvider } from '../derivatives'

interface Reason { id: string; text: string }
interface Area { id: string; label: string; role: string; quality: string; coveragePercent: number; summary: string; reasons: Reason[] }
interface Metric { id: string; label: string; provider: string; source: string; value: number | null; unit: string; status: string; periodStart: string | null; periodEnd: string | null; receivedAt: string | null; warnings: string[] }
interface Regime {
  asOf: string; snapshotId: string; ruleVersion: string; market: string; direction: string; risk: string; cycle: string
  quality: string; coveragePercent: number; confidence: string; summary: string; areas: Area[]; conflicts: string[]; warnings: string[]
  inputs: { historicalReplayEligible: boolean; trend: { ruleVersion: string; timeframes: TrendEvidence[] }; derivatives: { ruleVersion: string; providers: DerivativesProvider[] }; environment: { ruleVersion: string; domains: { metrics: Metric[] }[] } }
}
interface Extension { id: string; label: string; status: string; includedInRegime: boolean; explanation: string }
const data = ref<Regime | null>(null)
const explanationContextId = ref<string | null>(null)
const extensions = ref<Extension[]>([])
const failed = ref(false)
const extensionFailed = ref(false)
const dialog = ref<HTMLDialogElement | null>(null)
let active = true
let request = 0
let timer: number | undefined
const reasons = computed(() => new Set(data.value?.areas.flatMap(a => a.reasons.map(r => r.id)) ?? []))
const mvrvMetric = computed(() => data.value
  ? regimeMvrvMetric(data.value.cycle, data.value.inputs.environment.domains) : undefined)
const helpContext = computed(() => {
  const vix = data.value?.inputs.environment.domains.flatMap(domain => domain.metrics).filter(metric => metric.id === 'VIX') ?? []
  return { direction: regimeDirection(data.value?.direction ?? ''), mvrv: mvrvMetric.value,
    vix: vix.length === 1 && reasons.value.has('MACRO:VIX') ? vix[0] : undefined }
})
const sourceRows = computed(() => {
  if (!data.value) return []
  const value = data.value
  return [
    ...value.inputs.trend.timeframes.map(t => ({ id: `TREND:${t.timeframe}`, label: `가격 추세 ${t.timeframe}`, provider: 'BINANCE_SPOT · BTCUSDT', source: null,
      start: null, end: t.asOf, received: t.receivedAt, status: t.status, used: value.areas[0]?.quality !== 'INSUFFICIENT_DATA', warning: t.warnings.join(' ') })),
    ...value.inputs.derivatives.providers.map(p => ({ id: `DERIVATIVES:${p.provider}`, label: 'Funding·OI', provider: p.provider, source: p.source,
      start: p.metrics?.windowStart, end: p.metrics?.windowEnd, received: p.receivedAt, status: p.status,
      used: [...reasons.value].some(reason => reason === `DERIVATIVES:${p.provider}` || reason.startsWith(`DERIVATIVES:${p.provider}:`)),
      warning: `가격·OI: ${derivativesView(p).priceOi} · ${derivativesView(p).priceOiQuality}. Funding: ${derivativesView(p).fundingQuality}. 확정 Funding 시각: ${time(p.metrics?.fundingAt)}. ${p.warnings.join(' ')}` })),
    ...value.inputs.environment.domains.flatMap(d => d.metrics).map(m => ({ id: `ENVIRONMENT:${m.id}`, label: m.label, provider: m.provider, source: m.source,
      start: m.periodStart, end: m.periodEnd, received: m.receivedAt, status: m.status,
      used: reasons.value.has(`ENVIRONMENT:${m.id}`) || reasons.value.has(`MACRO:${m.id}`), warning: m.warnings.join(' ') })),
  ]
})
function time(value: string | null | undefined) {
  return value ? new Intl.DateTimeFormat('ko-KR', { year: 'numeric', month: '2-digit', day: '2-digit', hour: '2-digit', minute: '2-digit', timeZone: 'Asia/Seoul' }).format(new Date(value)) + ' KST' : '미확인'
}
async function load() {
  const id = ++request
  try {
    const response = await fetch('/api/v1/market/regime')
    if (!response.ok) throw new Error()
    const result = await response.json() as Regime
    if (active && id === request) { data.value = result; explanationContextId.value = explanationId(response); failed.value = false }
  } catch { if (active && id === request) { data.value = null; explanationContextId.value = null; failed.value = true } }
}
async function loadExtensions() {
  try {
    const response = await fetch('/api/v1/market/environment/extensions')
    if (!response.ok) throw new Error()
    const result = await response.json() as { extensions: Extension[] }
    if (active) { extensions.value = result.extensions; extensionFailed.value = false }
  } catch { if (active) extensionFailed.value = true }
}
function open() { dialog.value?.showModal(); void loadExtensions() }
function close() { dialog.value?.close() }
function backdrop(event: MouseEvent) {
  if (event.target !== dialog.value || !dialog.value) return
  const rect = dialog.value.getBoundingClientRect()
  if (event.clientX < rect.left || event.clientX > rect.right || event.clientY < rect.top || event.clientY > rect.bottom) close()
}
onMounted(() => { void load(); timer = window.setInterval(() => { void load() }, 30_000) })
onUnmounted(() => { active = false; request++; window.clearInterval(timer); close() })
</script>

<template>
  <button type="button" class="regime-strip" aria-haspopup="dialog" @click="open">
    <span>종합 BTC Regime</span><strong>{{ failed ? '종합 분석 조회 실패' : data?.summary ?? '종합 분석 준비 중' }}</strong><small>환경·상충 근거 자세히 ⓘ</small>
  </button>
  <Teleport to="body">
    <dialog ref="dialog" class="indicator-dialog composite-dialog" aria-labelledby="composite-title" @cancel.prevent="close" @click="backdrop">
      <header><div><span>{{ data?.ruleVersion ?? '종합 환경 분석' }} · BTCUSDT 글로벌 기준</span><h2 id="composite-title">종합 BTC Regime · 판단 근거</h2></div><button type="button" autofocus aria-label="종합 Regime 설명 닫기" @click="close">×</button></header>
      <section class="composite-block"><PublicationHistory /></section>
      <div v-if="!data" class="composite-block"><p>{{ failed ? '서버에서 결과를 가져오지 못했어요. 다음 갱신에 다시 확인해요.' : '첫 분석을 기다리고 있어요.' }}</p></div>
      <template v-else>
        <div class="composite-block"><AssistantLauncher :context-id="explanationContextId" scope-key="regime:BTCUSDT" initial-question="지금 종합 판단을 쉽게 설명해줘" /></div>
        <div class="composite-axes">
          <div><span>가격 방향</span><RegimeHelpText :text="regimeDirection(data.direction)" :context="helpContext" /></div>
          <div><span>관측 위험</span><HelpHint :label="regimeRisk(data.risk)" :text="regimeRiskHelp" /></div>
          <div><span>중장기 가치 참고</span><EnvironmentMetricHelp metric-id="MVRV" :metric="mvrvMetric" :trigger-label="regimeCycle(data.cycle)" /></div>
        </div>
        <div class="composite-block"><HelpHint :label="dataQualityLabel(data.quality)" :text="dataQualityHelp(data.quality)" /> · <HelpHint :label="`데이터 확보율 ${data.coveragePercent}%`" :text="regimeCoverageHelp" /><p>방향과 위험은 별개예요. 위험 경고와 상승 조건 우세는 동시에 나타날 수 있고, 경고가 없어도 안전하다는 뜻은 아니에요. 현재 결과는 매수·매도 Signal이 아닙니다.</p></div>
        <section v-if="data.conflicts.length" class="composite-block composite-conflicts"><h3>함께 봐야 할 상충 근거</h3><ul><li v-for="conflict in data.conflicts" :key="conflict"><RegimeHelpText :text="conflict" :context="helpContext" /></li></ul></section>
        <section class="composite-block">
          <h3>영역별 역할과 기여</h3>
          <article v-for="area in data.areas" :key="area.id" class="composite-area">
            <div><h4><RegimeHelpText :text="area.label" :context="helpContext" /></h4><HelpHint :label="area.id === 'DERIVATIVES' ? `근거 확보율 ${area.coveragePercent}%` : `${dataQualityLabel(area.quality)} · ${area.coveragePercent}%`" :text="area.id === 'DERIVATIVES' ? regimeAreaCoverageHelp(area.id) : `${dataQualityHelp(area.quality)} ${regimeAreaCoverageHelp(area.id)}`" /></div>
            <p v-if="area.id === 'DERIVATIVES'" class="derivatives-quality-summary"><HelpHint :label="derivativesQualitySummary(data.inputs.derivatives.providers)" :text="derivativesFundingHelp" small-text /></p>
            <p><RegimeHelpText :text="area.summary" :context="helpContext" :vix-help="area.id === 'MACRO' ? 'first' : 'none'" /></p>
            <ul v-if="area.reasons.length"><li v-for="reason in area.reasons" :key="reason.id"><RegimeHelpText :text="regimeReasonText(reason)" :context="helpContext" /></li></ul>
            <p v-else-if="area.id !== 'CRYPTO'">이 영역에서 사용할 수 있는 근거가 없어요.</p>
            <template v-if="area.id === 'CRYPTO' && area.coveragePercent < 100">
              <MarketDataEvidence :domains="data.inputs.environment.domains" />
              <MarketRefreshControl />
            </template>
          </article>
        </section>
        <section class="composite-block"><details class="composite-source"><summary>가격 방향 · 주기별 근거</summary><p>{{ trendScoreHelp }}</p><p>같은 종합 판단에 사용한 {{ data.inputs.trend.ruleVersion }} 입력이에요. 실제 변화는 4시간봉 40시간·일봉 10일·주봉 10주를 각각 보며 합산하지 않아요. 이전 응답에 변화 측정값이 없으면 미제공으로 표시해요.</p><div class="trend-evidence-grid"><TrendTimeframeEvidence v-for="evidence in data.inputs.trend.timeframes" :key="evidence.timeframe" :evidence="evidence" unit="USDT" /></div></details></section>
        <section class="composite-block"><details class="composite-source"><summary>지표 변화 흐름 · 비교 기간별 상세</summary><p>현재 수준과 별도로 보는 변화 설명이에요. 기존 Regime 등급·점수에는 아직 반영하지 않아요. 각 변화 글씨에서 비교 값·시각·해석을 확인할 수 있어요.</p><IndicatorChanges /></details></section>
        <section class="composite-block"><h3>결합 규칙</h3><p><RegimeHelpText text="방향은 기존 4시간·일·주 추세를 사용해요. 파생의 쏠림·포지션 축소 또는 VIX 30 이상이면 위험 높음, Funding 편향·VIX 20 이상·미국 10년물 4.5% 이상이면 위험 주의로 표시해요. 가격·OI 패턴과 Funding 경고는 따로 확인하고, 여러 유효 경고를 더하지 않고 가장 높은 수준을 사용해요." :context="helpContext" /></p><p>Funding 정산 주기나 관측이 미확인이면 환산·경고 판단만 보류해요. 유효한 가격·OI와 다른 경고는 유지하며, 확인하지 못한 위험을 ‘경고 없음’으로 바꾸지 않아요.</p><p><RegimeHelpText text="BTC·ETH 도미넌스는 구조 설명, MVRV는 가치 구간 참고로 사용해요. 동일한 가격 근거를 방향 점수에 다시 더하지 않아요. 임계값은 초기 규칙이며 투자 성과 검증 전이에요." :context="helpContext" /></p></section>
        <section class="composite-block"><h3>사용한 입력과 시간</h3><p>평가 {{ time(data.asOf) }} · 입력 식별자 {{ data.snapshotId }}</p><p>{{ data.inputs.trend.ruleVersion }} / {{ data.inputs.derivatives.ruleVersion }} / {{ data.inputs.environment.ruleVersion }}</p><p>아래는 같은 평가 시각으로 확인한 입력이에요. ‘제외’ 값은 종합 판단에 사용하지 않았어요. 원천 공개시각과 수정 이력이 없어 과거 시점 백테스트에는 사용할 수 없어요.</p>
          <details v-for="row in sourceRows" :key="row.id" class="composite-source"><summary><RegimeHelpText :text="row.label" :context="helpContext" /> · {{ row.provider }} · {{ row.used ? row.status === 'PARTIAL' ? '일부 사용' : '사용' : '제외' }}</summary><p>원본 상태: {{ dataQualityLabel(row.status) }}<br>관측 시작: {{ time(row.start) }}<br>관측 종료/마감: {{ time(row.end) }}<br>수신: {{ time(row.received) }}<br>실제 원천 공개시각: 미확인</p><a v-if="row.source" :href="row.source" target="_blank" rel="noopener noreferrer">출처/정의 ↗</a><p><RegimeHelpText :text="row.warning" :context="helpContext" /></p></details>
        </section>
        <section class="composite-block"><h3>선택 확장 · 현재 분석에 미포함</h3><p v-if="extensionFailed">확장 상태 조회에 실패했어요. 검색 관심도·ETF·청산은 현재 미연결이며 판단에 사용하지 않아요.</p><p v-for="extension in extensions" :key="extension.id">{{ extension.label }} — {{ extension.explanation }}</p><p>CoinGecko Demo 키 미설정 시 시장 구조 자료는 시작 시 1회·수동 갱신만 제공돼요. 오래된 값은 제외하고 부분 분석으로 표시해요.</p></section>
        <section class="composite-block"><h3>해석의 한계</h3><ul><li v-for="warning in data.warnings" :key="warning"><RegimeHelpText :text="warning" :context="helpContext" /></li></ul></section>
      </template>
    </dialog>
  </Teleport>
</template>

<style scoped>
.regime-strip { display: flex; flex-wrap: wrap; align-items: center; gap: 6px 14px; width: 100%; padding: 10px 18px; border: 0; border-top: 1px solid var(--line); background: #12241c; color: var(--muted); text-align: left; font: inherit; font-size: 0.875rem; }
.regime-strip strong { color: #edf7f1; font-size: 1rem; font-weight: 600; word-break: keep-all; }
.regime-strip small { margin-left: auto; font-size: 0.875rem; }
.regime-strip:hover { background: #1a3025; }
.regime-strip:focus-visible { outline: 2px solid var(--mint); outline-offset: -3px; }
.indicator-dialog.composite-dialog { margin: auto; padding: 0; width: min(920px, calc(100% - 28px)); color: var(--muted); }
.composite-dialog::backdrop { background: #000b; }
.composite-dialog header>div { min-width: 0; }
.composite-dialog header button { flex-shrink: 0; }
.composite-axes { display: grid; grid-template-columns: repeat(3, minmax(0, 1fr)); gap: 12px; padding: 18px 20px; border-bottom: 1px solid var(--line); font-size: 1rem; }
.composite-axes>div { display: flex; flex-direction: column; gap: 6px; }
.composite-axes>div>strong { color: #eff8f3; font-size: 1rem; font-weight: 600; }
.composite-block { padding: 16px 20px; border-bottom: 1px solid var(--line); line-height: 1.7; font-size: 1rem; }
.composite-block h3 { margin: 0 0 8px; color: #e9f5ee; font-size: 1rem; }
.composite-block p { margin: 6px 0; }
.composite-block ul { padding-left: 20px; margin: 8px 0; }
.composite-dialog :is(p, li, strong, summary) { word-break: keep-all; overflow-wrap: anywhere; }
.composite-conflicts { border-left: 3px solid var(--warning); }
.composite-area { padding: 12px 0; border-top: 1px solid var(--line); }
.composite-area>div { display: flex; flex-wrap: wrap; justify-content: space-between; gap: 6px; }
.composite-area h4 { margin: 0; color: #edf6f1; font-size: 1rem; }
.composite-source { padding: 10px 0; border-top: 1px solid var(--line); }
.composite-source summary { color: var(--mint); cursor: pointer; }
.composite-source a { color: var(--mint); }
@media(max-width:650px) { .composite-axes { grid-template-columns: 1fr; } }
</style>
