<script setup lang="ts">
import { onUnmounted, ref } from 'vue'
import PublicationRecordDetails from './PublicationRecordDetails.vue'
import { createPublicationHistory, publicationScopeNote, publicationTime, publicationErrorText, publicationCaptureText, type PublicationHistoryState } from '../publicationHistory'
const props = defineProps<{ fetcher?: typeof fetch }>()
const state = ref<PublicationHistoryState>({ entries: [], selectedId: null, record: null, listLoading: false, detailLoading: false, listError: null, detailError: null, capture: null, captureLoading: false, captureError: false, moreLoading: false, moreError: null, hasMore: false })
const history = createPublicationHistory((input, init) => (props.fetcher ?? fetch)(input, init), value => { state.value = value })
function toggle(event: Event) {
  if ((event.currentTarget as HTMLDetailsElement).open) void history.loadList()
  else history.cancel()
}
function select(event: Event) { void history.select((event.target as HTMLSelectElement).value) }
onUnmounted(history.dispose)
</script>

<template>
  <details class="publication-history" @toggle="toggle">
    <summary>당시 판단 기록 · 정기 발행</summary>
    <p>{{ publicationScopeNote }}</p>
    <p class="publication-note">기본 5분 간격으로 발행을 시도해요. 서버 중단·저장 실패 구간은 소급해 채우지 않아요. 20개씩 이전 기록을 더 볼 수 있어요. 개인 확인 기준은 대시보드의 ‘마지막 확인 이후 변화’에서 명시적으로 저장하며, 여기서 과거 기록을 여는 것만으로 바뀌지 않아요.</p>
    <div class="publication-toolbar"><button type="button" :disabled="state.listLoading" @click="history.loadList()">{{ state.listLoading ? '기록 확인 중…' : '목록 새로 확인' }}</button><span v-if="state.entries.length">{{ state.entries.length }}개 조회</span></div>
    <p v-if="state.captureError" role="status">정기 발행 상태 조회 실패 · 아래 기록만으로 최근 발행이 정상인지 판단하지 않아요.</p>
    <p v-else-if="state.captureLoading" role="status">정기 발행 상태 확인 중…</p>
    <div v-else-if="state.capture" class="publication-capture" :class="{ 'capture-warning': state.capture.status !== 'SUCCESS' }">
      <strong>{{ publicationCaptureText(state.capture) }}</strong>
      <p class="publication-note">마지막 시도 {{ publicationTime(state.capture.attemptedAt) }}<br>마지막 저장 성공 {{ publicationTime(state.capture.succeededAt) }} · 설정 간격 {{ state.capture.intervalSeconds }}초</p>
    </div>
    <p v-if="state.listError" role="alert">{{ publicationErrorText(state.listError) }}</p>
    <p v-else-if="state.listLoading" role="status">정기 발행된 기록을 확인하고 있어요.</p>
    <p v-else-if="!state.entries.length" role="status">조회 가능한 발행 기록이 없어요. 위 정기 발행 상태를 함께 확인해 주세요.</p>
    <template v-else>
      <label class="publication-select">발행 기록 선택
        <select :value="state.selectedId ?? ''" @change="select"><option v-for="entry in state.entries" :key="entry.id" :value="entry.id">{{ publicationTime(entry.publishedAt) }} · {{ entry.summary }}</option></select>
      </label>
      <div v-if="state.hasMore" class="publication-toolbar"><button type="button" :disabled="state.moreLoading" @click="history.loadMore()">{{ state.moreLoading ? '이전 기록 확인 중…' : '이전 기록 더 보기' }}</button></div>
      <p v-if="state.moreError" role="alert">이전 기록 추가 조회에 실패했어요. 기존 목록과 선택은 유지돼요. {{ publicationErrorText(state.moreError) }}</p>
      <p v-if="state.detailLoading" role="status">선택한 당시 기록을 가져오고 있어요.</p>
      <div v-else-if="state.detailError" role="alert"><p>{{ publicationErrorText(state.detailError) }}</p><button v-if="state.selectedId" type="button" @click="history.select(state.selectedId)">선택한 기록 다시 확인</button></div>
      <PublicationRecordDetails v-else-if="state.record" :record="state.record" />
    </template>
  </details>
</template>

<style scoped>
.publication-history { min-width: 0; font-size: .875rem; line-height: 1.6; overflow-wrap: anywhere; }
summary { color: var(--mint); cursor: pointer; font-size: 1rem; }
p { margin: 8px 0; }
.publication-note { color: var(--muted); font-size: .8125rem; }
.publication-capture { padding: 8px 10px; margin: 10px 0; border-left: 2px solid #50765d; background: #16271e; }
.publication-capture strong { font-size: .875rem; color: #d3e2d8; }
.capture-warning { border-left-color: var(--warning); background: #28271b; }
.publication-toolbar { display: flex; flex-wrap: wrap; align-items: center; gap: 8px 12px; margin: 10px 0; }
button, select { box-sizing: border-box; min-width: 0; max-width: 100%; border: 1px solid #3d594b; border-radius: 5px; background: #15291f; color: #e7f4ed; padding: 7px 10px; font: inherit; }
button { cursor: pointer; }
button:disabled { opacity: .65; cursor: wait; }
button:focus-visible, select:focus-visible { outline: 2px solid var(--mint); outline-offset: 2px; }
.publication-select { display: flex; flex-direction: column; gap: 5px; min-width: 0; }
select { width: 100%; }
</style>
