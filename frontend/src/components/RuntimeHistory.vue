<script setup lang="ts">
import { computed, onMounted, onUnmounted, ref } from 'vue'
import { createRuntimeHistoryLoader, runtimeDuration, runtimeError, runtimeGapHelp, runtimeGapLabel, runtimeStateLabel, runtimeStateTone, type RuntimeHistoryState, type RuntimeWindow } from '../runtimeHistory'
import { publicationTime } from '../publicationHistory'
import HelpHint from './HelpHint.vue'

const props = defineProps<{ fetcher?: typeof fetch; initialState?: RuntimeHistoryState }>()
const emit = defineEmits<{ expired: [] }>()
const state = ref<RuntimeHistoryState>(props.initialState ?? { data: null, loading: false, error: null })
const selectedWindow = ref<RuntimeWindow>(props.initialState?.data?.windowHours ?? 24)
const loader = createRuntimeHistoryLoader((url, init) => (props.fetcher ?? fetch)(url, init), value => { state.value = value }, () => emit('expired'))
const current = computed(() => state.value.data?.sessions.find(session => session.current) ?? null)
function selectWindow(window: RuntimeWindow) {
  if (selectedWindow.value === window && state.value.data) return
  selectedWindow.value = window; void loader.load(window)
}
onMounted(() => { if (!props.initialState) void loader.load(selectedWindow.value) })
onUnmounted(() => loader.dispose())
</script>

<template>
  <section class="runtime-history" :aria-label="`최근 ${selectedWindow === 24 ? '24시간' : '7일'} 서버 실행 기록`">
    <header>
      <div><p>API 서버가 직접 남긴 시작·생존·종료 기록이에요.</p><div class="runtime-window" role="group" aria-label="서버 실행 기록 기간"><button type="button" :aria-pressed="selectedWindow === 24" :disabled="state.loading" @click="selectWindow(24)">24시간</button><button type="button" :aria-pressed="selectedWindow === 168" :disabled="state.loading" @click="selectWindow(168)">7일</button></div></div>
      <button type="button" :disabled="state.loading || state.error === 'AUTH'" @click="loader.load(selectedWindow)">{{ state.loading ? '확인 중…' : '기록 새로 확인' }}</button>
    </header>
    <p v-if="state.error" class="warning" role="status">{{ runtimeError(state.error) }}</p>
    <p v-else-if="state.loading" role="status">저장된 서버 실행 기록을 읽고 있어요.</p>
    <template v-if="state.data">
      <p class="scope">{{ publicationTime(state.data.from) }} ~ {{ publicationTime(state.data.asOf) }}<br>1분 간격 생존 기록 · 자동 갱신하지 않아요.</p>
      <p v-if="state.data.runtimeStorageError" class="warning">현재 실행의 장부 저장 오류가 확인됐어요. 실행 중 표시를 정상 증거로 사용하지 않아요.</p>
      <p v-else-if="current" :class="runtimeStateTone(current)">{{ runtimeStateLabel(current) }} · 최근 생존 확인 {{ publicationTime(current.lastHeartbeatAt) }}</p>
      <p v-else class="warning">현재 실행을 장부에서 확인하지 못했어요.</p>

      <section class="runtime-block" aria-labelledby="runtime-session-title">
        <h4 id="runtime-session-title">실행 기록 {{ state.data.sessions.length.toLocaleString('ko-KR') }}개</h4>
        <p v-if="!state.data.sessions.length" class="scope">V14 적용 이후 선택 구간에 저장된 실행 기록이 없어요.</p>
        <ol v-else class="session-list">
          <li v-for="session in state.data.sessions" :key="session.id">
            <strong :class="runtimeStateTone(session)">{{ runtimeStateLabel(session) }}</strong>
            <p>시작 · {{ publicationTime(session.startedAt) }}<br>준비 완료 · {{ publicationTime(session.readyAt) }}<br>마지막 생존 확인 · {{ publicationTime(session.lastHeartbeatAt) }}</p>
            <p v-if="session.stoppedAt">종료 기록 · {{ publicationTime(session.stoppedAt) }}</p>
            <p v-if="session.interruptionDetectedAt" class="warning">중단 인지 · {{ publicationTime(session.interruptionDetectedAt) }}</p>
          </li>
        </ol>
      </section>

      <section class="runtime-block" aria-labelledby="runtime-gap-title">
        <h4 id="runtime-gap-title">실행 사이 공백 {{ state.data.gaps.length.toLocaleString('ko-KR') }}개</h4>
        <p v-if="!state.data.gaps.length" class="scope">선택 구간에서 서로 이어 비교할 실행 공백이 없어요.</p>
        <ol v-else class="gap-list">
          <li v-for="gap in state.data.gaps" :key="`${gap.previousSessionId}/${gap.nextSessionId}`">
            <HelpHint :label="`${runtimeGapLabel(gap)} · ${runtimeDuration(gap.seconds)}`" :text="runtimeGapHelp(gap)" small-text />
            <p>{{ publicationTime(gap.from) }} → {{ publicationTime(gap.to) }}</p>
          </li>
        </ol>
      </section>
      <p v-for="note in state.data.notes" :key="note" class="scope">{{ note }}</p>
    </template>
  </section>
</template>

<style scoped>
.runtime-history { color: var(--muted); font-size: var(--text-small); line-height: 1.6; min-width: 0; }
header { display: flex; flex-wrap: wrap; justify-content: space-between; align-items: center; gap: 6px 12px; }
button { font: inherit; color: var(--mint); border: 1px solid var(--line-strong); border-radius: 5px; padding: 5px 9px; background: transparent; min-height: 36px; }
.runtime-window { display: flex; gap: 5px; margin-top: 7px; }
.runtime-window button { min-height: 31px; padding: 3px 10px; color: var(--muted); }
.runtime-window button[aria-pressed="true"] { color: #08160f; border-color: var(--mint); background: var(--mint); font-weight: 700; }
p { margin: 5px 0; overflow-wrap: anywhere; word-break: keep-all; }
.scope { color: var(--muted-dark); font-size: var(--text-caption); }
.healthy { color: var(--mint); }.waiting { color: #91c8f3; }.warning { color: var(--warning); }.muted { color: var(--muted); }
.runtime-block { border-top: 1px solid var(--line); margin-top: 10px; padding-top: 9px; }
h4 { margin: 0 0 5px; color: #edf4ef; font-size: var(--text-small); }
ol { list-style: none; margin: 5px 0; padding: 0; display: grid; grid-template-columns: repeat(auto-fit, minmax(min(100%, 260px), 1fr)); gap: 9px 16px; }
li { min-width: 0; border-top: 1px solid var(--line); padding: 7px 0; font-size: var(--text-caption); }
li strong { font-size: var(--text-small); }
button:focus-visible { outline: 2px solid var(--mint); outline-offset: 3px; }
@media (max-width: 450px) { ol { grid-template-columns: 1fr; } }
</style>
