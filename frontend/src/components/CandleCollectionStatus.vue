<script setup lang="ts">
import { computed, onMounted, onUnmounted, ref, watch } from 'vue'
import { COLLECTION_POLL_MS, collectionView, createCollectionLoader, type CollectionLoadState } from '../candleCollection'
import IndicatorCollectionQuality from './IndicatorCollectionQuality.vue'
import RuntimeHistory from './RuntimeHistory.vue'

const props = defineProps<{
  provider: string; symbol: string; browserState: string
  fetcher?: typeof fetch; initialState?: CollectionLoadState; clock?: () => number
}>()
const emit = defineEmits<{ expired: [] }>()
const indicatorHistoryOpen = ref(false)
const runtimeHistoryOpen = ref(false)
const time = () => (props.clock ?? Date.now)()
const now = ref(time())
const state = ref<CollectionLoadState>(props.initialState ?? { payload: null, receivedAt: null, loading: false, error: null })
const loader = createCollectionLoader((url, init) => (props.fetcher ?? fetch)(url, init), value => { state.value = value },
  () => emit('expired'), time)
const view = computed(() => collectionView(state.value, props.provider, props.symbol, props.browserState, now.value))
let poll: ReturnType<typeof setInterval> | undefined
let age: ReturnType<typeof setInterval> | undefined
function refresh() { now.value = time(); void loader.load() }
function visibility() { if (document.visibilityState === 'visible') refresh() }
watch(() => props.browserState, value => { if (value === 'live') refresh() })
onMounted(() => {
  refresh()
  poll = setInterval(refresh, COLLECTION_POLL_MS)
  age = setInterval(() => { now.value = time() }, 1_000)
  window.addEventListener('online', refresh)
  document.addEventListener('visibilitychange', visibility)
})
onUnmounted(() => {
  clearInterval(poll); clearInterval(age); loader.dispose()
  window.removeEventListener('online', refresh)
  document.removeEventListener('visibilitychange', visibility)
})
</script>

<template>
  <section class="quality-panel panel candle-collection" aria-labelledby="collection-status-title">
    <div class="panel-title">
      <div><span>SYSTEM PULSE · {{ provider === 'UPBIT' ? 'UPBIT' : 'BINANCE' }}</span><h2 id="collection-status-title">수집·복구 상태</h2></div>
      <button type="button" class="refresh-status" :disabled="state.loading || state.error === 'AUTH'" @click="refresh">
        {{ state.loading ? '확인 중…' : '상태 새로 확인' }}
      </button>
    </div>
    <div class="collection-content">
      <div class="collection-summary" role="status" aria-live="polite" aria-atomic="true">
        <strong :class="view.summary.tone">{{ view.summary.label }}</strong>
        <p>{{ view.summary.note }}</p>
      </div>
      <p class="collection-scope">{{ symbol }} · 위 요약은 선택한 시장의 시세·캔들만 표시해요. Funding·환경 자료의 정상 여부나 투자 신호는 아니에요.</p>
      <div class="collection-grid">
        <article><h3>브라우저 연결</h3><b :class="view.connection.tone">{{ view.connection.label }}</b><p>{{ view.connection.note }}</p></article>
        <article><h3>실시간 시세</h3><b :class="view.live.tone">{{ view.live.label }}</b><p>마지막 시세 수신<br>{{ view.live.received }} <small>KST</small></p></article>
        <article><h3>과거 캔들 복구</h3><b :class="view.recovery.tone">{{ view.recovery.label }}</b><p>{{ view.recovery.note }}</p></article>
      </div>
      <p class="collection-scope">마지막 성공 조회 · {{ view.checkedAt }} <small>KST</small><br>10초마다 상태 조회 · 이 버튼은 데이터 복구를 강제로 실행하지 않아요.</p>
      <details v-if="view.rows.length" class="recovery-details">
        <summary>캔들 주기별 복구 상태 보기</summary>
        <p v-if="view.previous" class="warning">이전 조회 기록이에요. 현재 상태로 해석하지 마세요.</p>
        <ul>
          <li v-for="row in view.rows" :key="row.key">
            <div class="recovery-row-heading"><h3>{{ row.timeframe }}</h3><b :class="row.tone">{{ row.label }}</b></div>
            <p>{{ row.note }}</p>
            <dl>
              <div><dt>검사 시작</dt><dd>{{ row.from }}</dd></div>
              <div><dt>검사한 위치</dt><dd>{{ row.cursor }}</dd></div>
              <div><dt>이번 검사 목표</dt><dd>{{ row.target }}</dd></div>
              <div><dt>마지막 복구 점검</dt><dd>{{ row.updatedAt }}</dd></div>
              <div><dt>미해결 창</dt><dd>{{ row.unresolved === null ? '미확인' : `${row.unresolved}개` }}</dd></div>
              <div v-if="row.retryAt !== '—'"><dt>오류 후 재시도</dt><dd>{{ row.retryAt }}</dd></div>
            </dl>
          </li>
        </ul>
        <p class="collection-scope">모든 시각은 KST예요. 검사 위치는 복구 완료 비율이 아니며, 미해결 창 하나에 여러 캔들이 포함될 수 있어요. 무거래·원천 미제공 구간은 임의 값으로 채우지 않아요.</p>
      </details>
      <details class="recovery-details" @toggle="indicatorHistoryOpen = ($event.currentTarget as HTMLDetailsElement).open">
        <summary>지표 수집 이력 · 24시간/7일</summary>
        <IndicatorCollectionQuality v-if="indicatorHistoryOpen" :fetcher="fetcher" @expired="emit('expired')" />
      </details>
      <details class="recovery-details" @toggle="runtimeHistoryOpen = ($event.currentTarget as HTMLDetailsElement).open">
        <summary>서버 실행 기록 · 24시간/7일</summary>
        <RuntimeHistory v-if="runtimeHistoryOpen" :fetcher="fetcher" @expired="emit('expired')" />
      </details>
    </div>
  </section>
</template>

<style scoped>
.candle-collection { min-width: 0; }
.panel-title { flex-wrap: wrap; gap: 10px; }
.refresh-status { border: 1px solid var(--line-strong); border-radius: 5px; padding: 6px 10px; min-height: 36px; background: transparent; color: var(--mint); font-size: var(--text-small); }
.collection-content { padding: 0 20px 18px; min-width: 0; font-size: var(--text-small); color: var(--muted); line-height: 1.65; }
.collection-content :is(p, b, strong, dt, dd, summary) { overflow-wrap: anywhere; word-break: keep-all; }
p { margin: 5px 0; }
.collection-summary strong { font-size: var(--text-body); font-weight: 650; }
.healthy { color: var(--mint); }
.waiting { color: #91c8f3; }
.warning { color: var(--warning); }
.error { color: var(--danger); }
.collection-scope { font-size: var(--text-caption); color: var(--muted-dark); margin: 9px 0; }
.collection-grid { display: grid; grid-template-columns: repeat(auto-fit, minmax(min(100%, 180px), 1fr)); gap: 12px; margin: 13px 0; }
article { min-width: 0; border-top: 1px solid var(--line); padding-top: 10px; }
h3 { margin: 0 0 4px; color: #edf4ef; font-size: var(--text-small); font-weight: 600; }
article b { font-weight: 600; }
article p { color: var(--muted-dark); font-size: var(--text-caption); }
.recovery-details { border-top: 1px solid var(--line); padding-top: 9px; }
summary { color: var(--mint); cursor: pointer; padding: 5px 0; }
summary:focus-visible { outline: 2px solid var(--mint); outline-offset: 3px; }
ul { list-style: none; margin: 8px 0; padding: 0; display: grid; grid-template-columns: repeat(auto-fit, minmax(min(100%, 260px), 1fr)); gap: 12px; }
li { min-width: 0; padding: 10px 0; border-top: 1px solid var(--line); }
.recovery-row-heading { display: flex; flex-wrap: wrap; gap: 5px 10px; align-items: baseline; }
li p, dl { font-size: var(--text-caption); }
dl { margin: 7px 0 0; }
dl>div { display: grid; grid-template-columns: minmax(80px, 1fr) minmax(0, 2fr); gap: 4px 8px; margin: 3px 0; }
dt { color: var(--muted-dark); }
dd { margin: 0; min-width: 0; }
@media (max-width: 700px) { .collection-grid, ul { grid-template-columns: 1fr; } }
@media (max-width: 450px) { .collection-content { padding: 0 12px 14px; } dl>div { grid-template-columns: 1fr; gap: 0; } }
</style>
