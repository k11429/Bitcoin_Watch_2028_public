<script setup lang="ts">
import { computed, onMounted, onUnmounted, ref } from 'vue'
import HelpHint from './HelpHint.vue'
import EnvironmentMetricHelp from './EnvironmentMetricHelp.vue'
import IndicatorChanges from './IndicatorChanges.vue'
import MarketDataEvidence from './MarketDataEvidence.vue'
import MarketRefreshControl from './MarketRefreshControl.vue'
import CryptoSentimentPanel from './CryptoSentimentPanel.vue'
import { domainHelpMetric, environmentTerm } from '../environmentHelp'
import { dataQualityLabel, dataQualityHelp, environmentCoverageHelp } from '../dataQuality'

interface Metric {
  id: string; label: string; provider: string; source: string; status: string
  value: number | null; unit: string; periodStart: string | null; periodEnd: string | null
  receivedAt: string | null; lastAttemptAt: string | null; changePercent: number | null
  interpretation: string; formula: string; warnings: string[]
}
interface Domain { id: string; label: string; quality: string; coveragePercent: number; summary: string; metrics: Metric[] }
interface Context { asOf: string; ruleVersion: string; quality: string; coveragePercent: number; domains: Domain[]; limitations: string[] }
const data = ref<Context | null>(null)
const failed = ref(false)
const dialog = ref<HTMLDialogElement | null>(null)
const selected = ref('MACRO')
let active = true
let requestId = 0
let timer: number | undefined
const domains = computed<Domain[]>(() => data.value?.domains ?? [
  { id: 'MACRO', label: '거시경제', quality: 'WAITING', coveragePercent: 0, summary: '수집 대기', metrics: [] },
  { id: 'CRYPTO', label: 'BTC·ETH 도미넌스', quality: 'WAITING', coveragePercent: 0, summary: '수집 대기', metrics: [] },
  { id: 'ONCHAIN', label: '온체인', quality: 'WAITING', coveragePercent: 0, summary: '수집 대기', metrics: [] },
])
const current = computed(() => domains.value.find(domain => domain.id === selected.value) ?? domains.value[0]!)
function number(value: number | null) { return value == null ? '—' : new Intl.NumberFormat('ko-KR', { maximumFractionDigits: 4 }).format(value) }
function time(value: string | null | undefined) {
  return value ? new Intl.DateTimeFormat('ko-KR', { year: 'numeric', month: '2-digit', day: '2-digit', hour: '2-digit', minute: '2-digit', timeZone: 'UTC' }).format(new Date(value)) + ' UTC' : '—'
}
async function load() {
  const id = ++requestId
  try {
    const response = await fetch('/api/v1/market/environment')
    if (!response.ok) throw new Error()
    const result = await response.json() as Context
    if (!active || id !== requestId) return
    data.value = result; failed.value = false
  } catch { if (active && id === requestId) { failed.value = true; data.value = null } }
}
function open(id: string) { selected.value = id; dialog.value?.showModal() }
function close() { dialog.value?.close() }
function backdrop(event: MouseEvent) {
  const element = dialog.value
  if (!element || event.target !== element) return
  const rect = element.getBoundingClientRect()
  if (event.clientX < rect.left || event.clientX > rect.right || event.clientY < rect.top || event.clientY > rect.bottom) close()
}
onMounted(() => { void load(); timer = window.setInterval(() => { void load() }, 30_000) })
onUnmounted(() => { active = false; requestId++; window.clearInterval(timer); close() })
</script>

<template>
  <div class="environment-strip" aria-label="거시·시장·온체인 환경 상세">
    <div v-for="domain in domains" :key="domain.id" class="environment-summary">
      <div v-if="domainHelpMetric(domain.id)" class="environment-summary-main">
        <button class="environment-domain-button" type="button" aria-haspopup="dialog" :aria-label="`${domain.label} 상세 근거`" @click="open(domain.id)">{{ domain.label }} <span aria-hidden="true">↗</span></button>
        <span class="environment-term"><EnvironmentMetricHelp :metric-id="domainHelpMetric(domain.id)!" :metric="domain.metrics.find(metric => metric.id === domainHelpMetric(domain.id))" /></span>
        <strong class="environment-reading">{{ failed ? '연결 확인 필요' : domain.summary }}</strong>
      </div>
      <button v-else type="button" aria-haspopup="dialog" :aria-label="`${domain.label} 상세 근거`" @click="open(domain.id)"><span>{{ domain.label }}</span><strong>{{ failed ? '연결 확인 필요' : domain.summary }}</strong></button>
      <small><HelpHint :label="failed ? '조회 오류' : `데이터 ${domain.coveragePercent}%`" :text="failed ? dataQualityHelp('ERROR') : environmentCoverageHelp" /></small>
    </div>
  </div>
  <CryptoSentimentPanel />
  <Teleport to="body">
    <dialog ref="dialog" class="indicator-dialog environment-dialog" aria-labelledby="environment-title" @cancel.prevent="close" @click="backdrop">
      <header><div><span>독립 환경 분석 · {{ data?.ruleVersion ?? '수집 대기' }}</span><h2 id="environment-title">{{ current.label }} · 계산 근거</h2></div><button type="button" autofocus aria-label="환경 설명 닫기" @click="close">×</button></header>
      <nav class="environment-tabs" aria-label="환경 영역 선택"><button v-for="domain in domains" :key="domain.id" type="button" :aria-pressed="selected === domain.id" @click="selected = domain.id">{{ domain.label }}</button></nav>
      <div class="environment-intro"><strong>{{ failed ? '연결 확인 필요' : current.summary }}</strong><p><HelpHint :label="dataQualityLabel(failed ? 'ERROR' : current.quality)" :text="dataQualityHelp(failed ? 'ERROR' : current.quality)" /> · <HelpHint :label="`데이터 확보율 ${current.coveragePercent}%`" :text="environmentCoverageHelp" /></p><p v-if="failed">서버 응답을 가져오지 못했어요. 시세·차트는 별도로 동작하며 다음 갱신에서 다시 확인해요.</p></div>
      <div v-if="selected === 'CRYPTO'" class="environment-intro">
        <MarketDataEvidence v-if="!failed && current.coveragePercent < 100" :metrics="current.metrics" />
        <MarketRefreshControl />
        <p>CoinGecko Demo 키가 없으면 시작 시 1회·수동 조회만 해요. 키를 설정하면 30분마다 수집해요. 관측 또는 수신이 1시간을 넘은 값은 판단에서 제외하며, 마지막 값이 DB에서 사라진 것은 아니에요.</p>
      </div>
      <div class="environment-metrics">
        <article v-for="metric in current.metrics" :key="metric.id">
          <div class="environment-metric-heading"><h3><EnvironmentMetricHelp v-if="environmentTerm(metric.id)" :metric-id="metric.id" :metric="metric" /><template v-else>{{ metric.label }}</template></h3><span :class="{ unavailable: metric.status !== 'READY' }"><HelpHint :label="dataQualityLabel(metric.status)" :text="dataQualityHelp(metric.status)" /></span></div>
          <p class="environment-value">{{ number(metric.value) }} <small>{{ metric.unit }}</small></p>
          <p>{{ metric.interpretation }}</p>
          <IndicatorChanges :metric-id="metric.id" :provider="metric.provider" compact />
          <p v-if="metric.changePercent != null">최근 7일 평균 / 직전 7일 평균 변화: {{ number(metric.changePercent) }}%</p>
          <details v-if="!environmentTerm(metric.id)"><summary>의미와 계산 방법</summary><p>{{ metric.formula }}</p></details>
          <dl class="environment-times"><div><dt>관측 구간 시작</dt><dd>{{ time(metric.periodStart) }}</dd></div><div><dt>관측 구간 종료</dt><dd>{{ time(metric.periodEnd) }}</dd></div><div><dt>실제 수신</dt><dd>{{ time(metric.receivedAt) }}</dd></div><div><dt>최근 수집 시도</dt><dd>{{ time(metric.lastAttemptAt) }}</dd></div></dl>
          <a :href="metric.source" target="_blank" rel="noopener noreferrer">{{ metric.provider }} · 출처/정의 ↗</a>
          <ul><li v-for="warning in metric.warnings" :key="warning">{{ warning }}</li></ul>
        </article>
      </div>
      <div class="environment-intro"><p v-for="limitation in data?.limitations" :key="limitation">{{ limitation }}</p><p>VIX 20/30, 금리 4.5%, MVRV 1/3, 활동 변화 ±10%는 초기 표시 기준이며 투자 성능 검증 전입니다. 영역 간 상충을 단일 매매 판단으로 합치지 않습니다.</p><p>거시·온체인 수집은 6시간 간격입니다. VIX는 Cboe, 미국 10년물 금리는 재무부를 우선 조회하며 실패하거나 최신 유효 자료가 없으면 FRED로 전환합니다. 실제 사용한 출처는 각 지표에 표시합니다.</p></div>
    </dialog>
  </Teleport>
</template>

<style scoped>
.environment-strip { display: grid; grid-template-columns: repeat(3,minmax(0,1fr)); border-top: 1px solid var(--line); }
.environment-summary { display: flex; flex-wrap: wrap; align-items: center; gap: 4px 10px; min-width: 0; padding: 10px 14px; border-right: 1px solid var(--line); color: var(--muted); font-size: var(--text-small); }
.environment-summary:last-child { border-right: 0; }
.environment-summary-main { display: flex; flex: 1; flex-wrap: wrap; align-items: center; gap: 4px 10px; min-width: 0; }
.environment-domain-button { padding: 0; border: 0; background: transparent; color: var(--muted); font: inherit; cursor: pointer; }
.environment-domain-button:hover { color: var(--mint); }
.environment-domain-button:focus-visible { outline: 2px solid var(--mint); outline-offset: 3px; }
.environment-term { color: #e8f2ec; font-size: var(--text-small); }
.environment-strip .environment-reading { font-size: var(--text-small); }
.environment-summary>button { display: flex; flex: 1; flex-wrap: wrap; align-items: center; gap: 4px 10px; padding: 0; border: 0; background: transparent; color: inherit; font: inherit; text-align: left; }
.environment-summary:hover { background: rgba(131,247,188,.06); }
.environment-strip strong { color: #e8f2ec; font-size: var(--text-body); font-weight: 600; word-break: keep-all; overflow-wrap: anywhere; }
.environment-strip small { margin-left: auto; white-space: nowrap; }
.indicator-dialog.environment-dialog { width: min(900px,calc(100% - 28px)); margin: auto; padding: 0; color: var(--muted); }
.environment-dialog::backdrop { background: rgba(0,0,0,.7); }
.environment-dialog header>div { min-width: 0; }
.environment-dialog header button { flex-shrink: 0; }
.environment-dialog h2, .environment-dialog p, .environment-dialog li { word-break: keep-all; overflow-wrap: anywhere; }
.environment-tabs { display: flex; gap: 8px; padding: 14px 20px; border-bottom: 1px solid var(--line); }
.environment-tabs button { flex: 1; padding: 8px; border: 1px solid var(--line); background: transparent; color: var(--muted); }
.environment-tabs button[aria-pressed=true] { border-color: var(--mint); color: var(--mint); }
.environment-intro { padding: 16px 20px; border-bottom: 1px solid var(--line); font-size: var(--text-body); line-height: 1.7; }
.environment-intro p { margin: 6px 0 0; }
.environment-intro strong { color: #eef7f1; }
.environment-metrics { display: grid; grid-template-columns: repeat(2,minmax(0,1fr)); }
.environment-metrics article { min-width: 0; padding: 18px 20px; border-bottom: 1px solid var(--line); border-right: 1px solid var(--line); font-size: var(--text-body); line-height: 1.7; }
.environment-metric-heading { display: flex; flex-wrap: wrap; justify-content: space-between; gap: 6px; align-items: center; }
.environment-metric-heading h3 { margin: 0; font-size: 17px; color: #eef7f1; }
.environment-metric-heading>span { color: var(--mint); }
.environment-metric-heading .unavailable { color: var(--warning); }
.environment-value { margin: 8px 0; color: #eef7f1; font-size: clamp(20px,3vw,27px); }
.environment-value small { font-size: var(--text-body); color: var(--muted); }
.environment-metrics details { padding: 8px 0; border-block: 1px solid var(--line); }
.environment-metrics summary { cursor: pointer; color: var(--mint); }
.environment-metrics summary:focus-visible { outline: 2px solid var(--mint); }
.environment-metrics a { color: var(--mint); }
.environment-metrics ul { padding-left: 18px; font-size: var(--text-small); }
.environment-times { font-size: var(--text-small); }
.environment-times>div { display: flex; flex-wrap: wrap; justify-content: space-between; gap: 4px 8px; }
.environment-times dd { margin: 0; }
@media(max-width:820px) { .environment-strip { grid-template-columns: 1fr; } .environment-summary { border-right: 0; border-bottom: 1px solid var(--line); } }
@media(max-width:600px) { .environment-metrics { grid-template-columns: minmax(0,1fr); } }
</style>
