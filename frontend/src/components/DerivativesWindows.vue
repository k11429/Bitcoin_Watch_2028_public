<script setup lang="ts">
import { computed, onMounted, onUnmounted, ref, watch } from 'vue'
import HelpHint from './HelpHint.vue'
import { changeText, createWindowsLoader, signedValue, windowHelp, windowNumber, windowStatus, windowTime, type WindowsState } from '../derivativesWindows'

const props = defineProps<{ fetcher?: typeof fetch; initialState?: WindowsState }>()
const emit = defineEmits<{ expired: [] }>()
const state = ref<WindowsState>(props.initialState ?? { data: null, loading: true, error: null })
const exchange = ref('BINANCE_FUTURES')
const period = ref('24h'), page = ref(0)
const selected = computed(() => state.value.data?.providers.find(p => p.provider === exchange.value))
const settlements = computed(() => {
  const rows = selected.value?.settled.history7d ?? []
  const asOf = Date.parse(state.value.data?.asOf ?? '')
  return period.value === '7d' ? rows : rows.filter(r => Date.parse(r.at) > asOf - 86400000)
})
const rows = computed(() => settlements.value.slice(page.value * 6, page.value * 6 + 6))
watch([exchange, period], () => { page.value = 0 })
const loader = createWindowsLoader(props.fetcher ?? fetch, next => {
  state.value = next
  if (next.error === 'AUTH') emit('expired')
  if (page.value * 6 >= settlements.value.length) page.value = 0
})
let poll: ReturnType<typeof setInterval>, age: ReturnType<typeof setInterval>
const now = ref(Date.now())
const outdated = computed(() => state.value.data && now.value - Date.parse(state.value.data.asOf) > 90000)
function refresh() { if (state.value.error !== 'AUTH') void loader.load() }
function visibility() { if (document.visibilityState === 'visible') refresh() }
onMounted(() => {
  refresh(); poll = setInterval(refresh, 60000); age = setInterval(() => { now.value = Date.now() }, 1000)
  window.addEventListener('online', refresh); document.addEventListener('visibilitychange', visibility)
})
onUnmounted(() => {
  loader.dispose(); clearInterval(poll); clearInterval(age)
  window.removeEventListener('online', refresh); document.removeEventListener('visibilitychange', visibility)
})
</script>

<template>
  <section class="derivative-windows" aria-label="OI·Funding 구간별 비교">
    <div class="windows-heading"><h3>OI·Funding 구간별 비교</h3><button type="button" :disabled="state.loading || state.error === 'AUTH'" @click="refresh">새로 확인</button></div>
    <div class="exchange-buttons" role="group" aria-label="비교할 거래소">
      <button v-for="id in ['BINANCE_FUTURES', 'BYBIT']" :key="id" type="button" :aria-pressed="exchange === id" @click="exchange = id">{{ id === 'BYBIT' ? 'Bybit' : 'Binance Futures' }}</button>
    </div>
    <p class="note">거래소별 BTCUSDT 무기한 선물 · 전체 BTC 시장 합계가 아니에요. 기존 위험 판단과 별도의 참고 표예요.</p>
    <p v-if="state.loading || state.error" role="status">{{ state.loading ? '구간별 자료 확인 중…' : state.error === 'AUTH' ? '다시 로그인해 주세요.' : '조회하지 못했어요. 잠시 후 다시 확인해 주세요.' }}</p>
    <template v-if="selected">
      <p v-if="outdated" class="warning" role="status">화면 갱신이 지연됐어요. 아래는 이전 조회 기록이에요.</p>
      <div class="current-grid">
        <div><h4><HelpHint label="미결제약정 OI" text="아직 종료되지 않은 선물 계약의 BTC 수량이에요. 아래 변화율은 가격 효과를 제외한 수량 기준이며, 명목금액은 같은 5분 시점 가격으로 계산한 USDT 참고액이에요." small-text /></h4>
          <strong>{{ windowNumber(selected.oi.quantityBtc) }} BTC</strong>
          <p>명목금액 {{ windowNumber(selected.oi.notionalUsdt, 0) }} USDT</p>
          <small>{{ windowStatus(selected.oi.status) }} · {{ windowTime(selected.oi.currentAt) }}</small>
        </div>
        <div><h4><HelpHint label="정산 전 Funding · 현재 요율" text="거래소가 현재 제시하는 변동 가능한 요율이에요. 정산이 끝난 실제 지급 비율과 달라질 수 있어요. 단기 변화는 직접 수집한 예상치끼리 비교하며 과거 정산값으로 메우지 않아요." small-text /></h4>
          <strong>{{ windowNumber(selected.live.ratePercent, 4) }}%</strong>
          <p>다음 정산 {{ windowTime(selected.live.nextFundingAt) }} · {{ selected.live.intervalMinutes ? `${windowNumber(selected.live.intervalMinutes / 60, 2)}시간 주기` : '주기 미확인' }}</p>
          <small>{{ windowStatus(selected.live.status) }} · {{ windowTime(selected.live.currentAt) }}</small>
        </div>
      </div>
      <table><caption>구간별 양끝값 비교 · 숫자에 마우스를 올리거나 눌러 계산 기준 확인</caption>
        <thead><tr><th scope="col">구간</th><th scope="col">OI 수량 변화 (%)</th><th scope="col">정산 전 요율 차이 (%p)</th></tr></thead>
        <tbody><tr v-for="(oi, index) in selected.oi.windows" :key="oi.window"><th scope="row">{{ oi.window }}</th>
          <td><HelpHint :label="`${oi.window} OI 변화`" :text="windowHelp(oi)" small-text>{{ changeText(oi) }}</HelpHint><small v-if="oi.status !== 'READY'">{{ windowStatus(oi.status) }}</small></td>
          <td v-if="selected.live.windows[index]"><HelpHint :label="`${oi.window} Funding 변화`" :text="windowHelp(selected.live.windows[index]!)" small-text>{{ changeText(selected.live.windows[index]!) }}</HelpHint><small v-if="selected.live.windows[index]!.status !== 'READY'">{{ windowStatus(selected.live.windows[index]!.status) }}</small></td>
        </tr></tbody>
      </table>
      <p class="note">예상치 이력은 수집 시작부터 쌓여요. ‘비교 이력 부족’은 0% 변화가 아니에요. 모든 시각은 KST예요.</p>
      <details class="settlements"><summary>정산 완료 Funding · 최근 {{ selected.settled.history7d[0] ? `${windowNumber(selected.settled.history7d[0].ratePercent, 4)}%` : '자료 없음' }} · 실제 정산 이력</summary>
        <p class="note">{{ windowStatus(selected.settled.status) }} · 최근 정산 {{ windowTime(selected.settled.history7d[0]?.at) }}<br>직전 정산 대비 {{ selected.settled.previousChangePp === null ? '주기·연속성 확인 전 비교 보류' : signedValue(selected.settled.previousChangePp, '%p') }}. 원값은 정산 주기가 다를 수 있어요.</p>
        <label>표시 기간 <select v-model="period"><option value="24h">최근 24시간</option><option value="7d">최근 7일</option></select></label>
        <p class="note">조회된 정산 {{ settlements.length }}개 · 누락 없는 전체 이력을 보장하지 않아요.<template v-if="selected.settled.truncated"> 조회 상한 500개에 도달했어요.</template></p>
        <table v-if="rows.length"><thead><tr><th scope="col">실제 정산 시각 (KST)</th><th scope="col">정산 요율 (%)</th></tr></thead><tbody><tr v-for="row in rows" :key="row.at"><td>{{ windowTime(row.at) }}</td><td>{{ windowNumber(row.ratePercent, 4) }}%</td></tr></tbody></table>
        <p v-else class="note">이 기간에 저장된 실제 정산값이 없어요.</p>
        <div v-if="settlements.length > 6" class="pages"><button type="button" :disabled="page === 0" @click="page--">이전</button><span>{{ page + 1 }} / {{ Math.ceil(settlements.length / 6) }}</span><button type="button" :disabled="(page + 1) * 6 >= settlements.length" @click="page++">다음</button></div>
      </details>
      <details class="sources"><summary>출처·조회 기준</summary><p>OI: {{ selected.source || '미확인' }}<br>OI 원천 정의: {{ selected.oi.basis || '미확인' }}<br>정산 전 요율: {{ selected.live.source || '미확인' }}<br>조회 {{ windowTime(state.data?.asOf) }} KST · 60초마다 확인</p></details>
    </template>
  </section>
</template>

<style scoped>
.derivative-windows { margin: 12px 0; padding: 16px; border: 1px solid var(--line, #34453f); border-radius: 12px; background: var(--panel, #17231f); color: var(--text, #e4eee8); min-width: 0; }
.windows-heading, .exchange-buttons, .pages { display: flex; align-items: center; justify-content: space-between; gap: 8px; flex-wrap: wrap; }
.exchange-buttons { justify-content: flex-start; margin-top: 10px; }
h3, h4, p { margin: 0; } h3 { font-size: 1rem; } h4 { font-size: .9rem; margin-bottom: 5px; }
button, select { font: inherit; font-size: .85rem; color: inherit; background: var(--panel, #17231f); border: 1px solid var(--line, #40584d); border-radius: 6px; padding: 6px 10px; cursor: pointer; }
button[aria-pressed="true"] { background: #254537; border-color: #82cba5; } button:disabled { opacity: .5; cursor: default; }
button:focus-visible, select:focus-visible, summary:focus-visible { outline: 2px solid #9de1b8; outline-offset: 3px; }
.current-grid { display: grid; grid-template-columns: repeat(auto-fit, minmax(min(100%, 240px), 1fr)); gap: 14px; margin: 14px 0; }
.current-grid strong { font-size: 1.1rem; font-variant-numeric: tabular-nums; }.current-grid p, .current-grid small, .note, .sources p { font-size: .8rem; line-height: 1.55; color: #bdccc3; margin-top: 5px; }
table { width: 100%; border-collapse: collapse; font-size: .88rem; table-layout: fixed; font-variant-numeric: tabular-nums; }
caption { text-align: left; color: #bdccc3; font-size: .78rem; padding: 4px 0 8px; }
th, td { padding: 7px 6px; border-bottom: 1px solid var(--line, #34453f); text-align: right; overflow-wrap: anywhere; }
th { font-size: .8rem; color: #cbd9d0; } th:first-child { text-align: left; width: 15%; }
td small { display: block; font-size: .75rem; color: #d9c9a2; margin-top: 2px; }
.settlements, .sources { border-top: 1px solid var(--line, #34453f); padding-top: 10px; margin-top: 12px; font-size: .85rem; }
summary { cursor: pointer; line-height: 1.6; } .sources p { overflow-wrap: anywhere; }
.settlements label { display: block; margin: 8px 0; }.settlements th:first-child { width: 65%; }.settlements td:first-child { text-align: left; }
.pages { justify-content: flex-end; margin-top: 8px; font-size: .8rem; }.warning { color: #f3d29b; font-size: .85rem; margin-top: 8px; }
@media (max-width: 700px) { .derivative-windows { padding: 10px; } th, td { padding: 7px 3px; } table { font-size: .82rem; } }
</style>
