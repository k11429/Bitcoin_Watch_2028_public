<script setup lang="ts">
import { onMounted, onUnmounted, ref } from 'vue'
import { createCollectionQualityLoader, qualityOutcome, qualityGap, qualityGapHelp, qualityError, collectionFailureLabel, collectionFailureHelp, followingSuccessLabel, type CollectionQualityState, type CollectionQualityWindow } from '../collectionQuality'
import { publicationTime } from '../publicationHistory'
import HelpHint from './HelpHint.vue'
const props = defineProps<{ fetcher?: typeof fetch; initialState?: CollectionQualityState }>()
const emit = defineEmits<{ expired: [] }>()
const state = ref<CollectionQualityState>(props.initialState ?? { data: null, loading: false, error: null })
const selectedWindow = ref<CollectionQualityWindow>(props.initialState?.data?.windowHours ?? 24)
const loader = createCollectionQualityLoader((url, init) => (props.fetcher ?? fetch)(url, init), value => { state.value = value }, () => emit('expired'))
function selectWindow(window: CollectionQualityWindow) {
  if (selectedWindow.value === window && state.value.data) return
  selectedWindow.value = window
  void loader.load(window)
}
onMounted(() => { if (!props.initialState) void loader.load(selectedWindow.value) })
onUnmounted(() => loader.dispose())
</script>

<template>
  <section class="indicator-quality" :aria-label="`최근 ${selectedWindow === 24 ? '24시간' : '7일'} 지표 수집 실행 이력`">
    <header><div><p>선택 종목과 별개인 공용 지표 수집 기록이에요.</p><div class="quality-window" role="group" aria-label="수집 이력 집계 기간"><button type="button" :aria-pressed="selectedWindow === 24" :disabled="state.loading" @click="selectWindow(24)">24시간</button><button type="button" :aria-pressed="selectedWindow === 168" :disabled="state.loading" @click="selectWindow(168)">7일</button></div></div><button type="button" :disabled="state.loading || state.error === 'AUTH'" @click="loader.load(selectedWindow)">{{ state.loading ? '집계 중…' : '이력 새로 확인' }}</button></header>
    <p v-if="state.error" class="warning" role="status">{{ qualityError(state.error) }}</p>
    <p v-else-if="state.loading" role="status">저장된 실행 기록을 읽고 있어요.</p>
    <template v-if="state.data">
      <p class="scope">{{ publicationTime(state.data.from) }} ~ {{ publicationTime(state.data.asOf) }}<br>이 집계 시각의 기록이에요. 자동 갱신하지 않아요.</p>
      <ul class="quality-rows">
        <li v-for="row in state.data.rows" :key="row.collector">
          <h4>{{ row.label }}</h4>
          <p :class="{ warning: row.runtimeStorageError || row.lastRecordedStatus !== 'SUCCESS' }">{{ qualityOutcome(row) }}</p>
          <p class="run-counts">실행 기록 {{ row.recordedRuns.toLocaleString('ko-KR') }}회 · 저장 성공 {{ row.successes.toLocaleString('ko-KR') }}회<br><span :class="{ warning: row.sourceFailures + row.storageFailures > 0 }">원천 실패 {{ row.sourceFailures.toLocaleString('ko-KR') }}회 · 저장 실패 {{ row.storageFailures.toLocaleString('ko-KR') }}회</span></p>
          <dl><div><dt>구간 내 최근 성공</dt><dd>{{ row.lastSuccessAt ? publicationTime(row.lastSuccessAt) : '성공 기록 없음' }}</dd></div>
            <div><dt>가장 긴 기록 간격</dt><dd><HelpHint :label="qualityGap(row)" :text="qualityGapHelp(row)" small-text /></dd></div></dl>
          <details class="attempt-times"><summary>시도 시각 보기</summary><p>첫 시도 · {{ publicationTime(row.firstAttemptAt) }}<br>마지막 시도 · {{ publicationTime(row.lastAttemptAt) }}</p></details>
          <details v-if="row.failureDetails && row.failureDetails.total > 0" class="failure-details">
            <summary>실패 기록 {{ row.failureDetails.total.toLocaleString('ko-KR') }}회 · 이후 성공 여부</summary>
            <p class="scope">완료 시각이 최근인 {{ row.failureDetails.items.length }}개예요. 같은 실패가 계속된 장애 횟수는 아니에요.</p>
            <ol class="failure-list">
              <li v-for="failure in row.failureDetails.items" :key="failure.id">
                <HelpHint :label="collectionFailureLabel(failure)" :text="collectionFailureHelp(failure)" small-text />
                <p>시도 시작 · {{ publicationTime(failure.attemptedAt) }}<br>실패 기록 · {{ publicationTime(failure.completedAt) }}</p>
                <p class="following-outcome" :class="{ warning: !failure.followingSuccess }">{{ followingSuccessLabel(failure) }}</p>
                <p v-if="failure.followingSuccess" class="scope">후속 시도 · {{ publicationTime(failure.followingSuccess.attemptedAt) }}<br>성공 기록 · {{ publicationTime(failure.followingSuccess.completedAt) }}</p>
              </li>
            </ol>
            <p v-if="row.failureDetails.omitted > 0" class="scope">더 이전 실패 {{ row.failureDetails.omitted.toLocaleString('ko-KR') }}회는 횟수에 포함하고 상세 목록에서는 생략했어요.</p>
            <p class="scope">실패 완료 뒤 새로 시작한 같은 수집기의 성공만 확인해요. 이후 저장 성공이 지표 정상화나 현재 장애 해소를 뜻하지는 않아요.</p>
          </details>
          <p v-else-if="!row.failureDetails && row.sourceFailures + row.storageFailures > 0" class="scope">이전 응답에는 실패 상세가 없어요. 새로 확인해 주세요.</p>
        </li>
      </ul>
      <p v-for="note in state.data.notes" :key="note" class="scope">{{ note }}</p>
    </template>
  </section>
</template>

<style scoped>
.indicator-quality { color: var(--muted); font-size: var(--text-small); line-height: 1.6; min-width: 0; }
header { display: flex; flex-wrap: wrap; justify-content: space-between; align-items: center; gap: 6px 12px; }
button { font: inherit; color: var(--mint); border: 1px solid var(--line-strong); border-radius: 5px; padding: 5px 9px; background: transparent; min-height: 36px; }
.quality-window { display: flex; gap: 5px; margin-top: 7px; }
.quality-window button { min-height: 31px; padding: 3px 10px; color: var(--muted); }
.quality-window button[aria-pressed="true"] { color: #08160f; border-color: var(--mint); background: var(--mint); font-weight: 700; }
p { margin: 5px 0; overflow-wrap: anywhere; word-break: keep-all; }
.scope, .attempt-times { color: var(--muted-dark); font-size: var(--text-caption); }
.quality-rows { display: grid; grid-template-columns: repeat(auto-fit, minmax(min(100%, 280px), 1fr)); gap: 10px 18px; list-style: none; margin: 10px 0; padding: 0; }
li { min-width: 0; border-top: 1px solid var(--line); padding: 9px 0; }
h4 { margin: 0 0 5px; color: #edf4ef; font-size: var(--text-small); }
.warning { color: var(--warning); }
.run-counts, dl { font-size: var(--text-caption); }
dl { margin: 7px 0; } dl > div { display: grid; grid-template-columns: 8rem minmax(0, 1fr); gap: 4px 8px; }
dt { color: var(--muted-dark); } dd { margin: 0; overflow-wrap: anywhere; }
summary { cursor: pointer; color: var(--mint); padding: 3px 0; }
.failure-details { margin-top: 5px; font-size: var(--text-caption); }
.failure-list { margin: 5px 0; padding-left: 18px; }
.failure-list > li { border-top: 1px solid var(--line); padding: 7px 0; }
.following-outcome { color: var(--muted); font-weight: 600; }
.following-outcome.warning { color: var(--warning); }
button:focus-visible, summary:focus-visible { outline: 2px solid var(--mint); outline-offset: 3px; }
@media (max-width: 450px) { dl > div { grid-template-columns: minmax(0, 1fr); gap: 0; } }
</style>
