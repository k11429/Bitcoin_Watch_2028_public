<script setup lang="ts">
import { computed, onMounted, onUnmounted, ref } from 'vue'
import { createMarketUpdates, marketUpdatesErrorText, marketUpdatesTarget, type MarketUpdatesState } from '../marketUpdates'
import MarketChangeItem from './MarketChangeItem.vue'
import { publicationTime } from '../publicationHistory'

const props = defineProps<{ accountId: number; fetcher?: typeof fetch }>()
const emit = defineEmits<{ expired: [] }>()
const state = ref<MarketUpdatesState>({ feed: null, pendingFeed: null, loading: false, error: null,
  acknowledging: false, acknowledgementError: null, acknowledgedTarget: null, notice: '' })
const updates = createMarketUpdates(props.accountId, (url, init) => (props.fetcher ?? fetch)(url, init), value => { state.value = value }, () => emit('expired'))
const feed = computed(() => state.value.feed)
const target = computed(() => marketUpdatesTarget(feed.value))
const busy = computed(() => state.value.loading || state.value.acknowledging)
const canAcknowledge = computed(() => !!target.value && !busy.value && !state.value.error
  && state.value.acknowledgedTarget !== target.value.id)
const changesOpen = ref(false)
let timer: ReturnType<typeof setInterval> | undefined
function acknowledge() { if (target.value) void updates.acknowledge(target.value.id) }
onMounted(() => { void updates.load(); timer = setInterval(() => { void updates.load('poll') }, 60_000) })
onUnmounted(() => { clearInterval(timer); updates.dispose() })
</script>

<template>
  <section class="market-updates" aria-labelledby="market-updates-title">
    <header>
      <div><h3 id="market-updates-title">마지막 확인 이후 변화</h3><p>내 확인 기준과 정기 발행 기록을 비교해요.</p></div>
      <button type="button" :disabled="busy || state.error === 'AUTH'" @click="updates.load()">{{ state.loading ? '확인 중…' : '목록 새로 확인' }}</button>
    </header>
    <p v-if="state.error" class="status-warning" role="status">{{ marketUpdatesErrorText(state.error) }}</p>
    <p v-if="state.acknowledgementError" class="status-warning" role="status">{{ marketUpdatesErrorText(state.acknowledgementError) }}</p>
    <p v-if="state.notice" role="status">{{ state.notice }}</p>
    <p v-if="state.pendingFeed" class="new-records">새 조회 결과가 있어요. 보던 목록을 유지하고 있으니 목록 새로 확인으로 바꿀 수 있어요.</p>
    <p v-if="!feed && !state.error">첫 변화 기록을 확인하고 있어요.</p>
    <template v-if="feed">
      <p v-if="feed.status === 'WAITING'">아직 비교할 정기 발행 기록이 없어요. 서버의 첫 발행을 기다려요.</p>
      <template v-else-if="feed.status === 'BASELINE_REQUIRED' || feed.status === 'BASELINE_UNAVAILABLE'">
        <p v-if="feed.status === 'BASELINE_REQUIRED'">아래 기록부터 확인을 시작하면, 이후에 달라진 내용을 모아 보여줘요.</p>
        <template v-else><p class="status-warning">이전 확인 기준을 읽을 수 없어 그 이후 변화를 비교하지 못했어요.</p>
          <p v-if="target" class="status-warning">다시 설정하면 기존 기준 이후 구간은 비교하지 못한 채 새 기준으로 바뀌어요.</p>
          <p v-else>다시 기준으로 선택할 발행 기록도 아직 확인하지 못했어요.</p></template>
        <div v-if="feed.latest" class="baseline-record">
          <strong>{{ feed.latest.summary }}</strong>
          <p>기준으로 선택할 발행 · {{ publicationTime(feed.latest.publishedAt) }}</p>
        </div>
        <button v-if="target" type="button" class="confirm-button" :disabled="!canAcknowledge" @click="acknowledge">
          {{ state.acknowledging ? '기준 저장 중…' : feed.status === 'BASELINE_REQUIRED' ? '지금부터 확인 시작' : '현재 기록부터 기준 다시 설정' }}
        </button>
      </template>
      <template v-else-if="feed.status === 'READY'">
        <p class="time-range">마지막 확인 · {{ publicationTime(feed.baseline?.publishedAt) }}<br>
          이번 비교 범위 · {{ publicationTime(feed.through?.publishedAt) }}까지 · 발행 {{ feed.comparedPublications }}개</p>
        <p v-if="!feed.comparedPublications">기준 이후 새로 비교할 발행 기록이 아직 없어요.</p>
        <p v-else-if="!feed.changes.length">이번에 비교한 관측 범위에서 기록된 상태 변화는 없어요. 자료 미확인이나 지연이 해소되었다는 뜻은 아니에요.</p>
        <details v-else :open="changesOpen" @toggle="changesOpen = ($event.currentTarget as HTMLDetailsElement).open">
          <summary>변화 {{ feed.changes.length }}개 모두 확인</summary>
          <ol class="changes-list">
            <li v-for="change in feed.changes" :key="change.id">
              <MarketChangeItem :change="change" />
            </li>
          </ol>
        </details>
        <p v-if="feed.hasMore" class="new-records">다음 기록이 남아 있어요. 여기까지 확인하면 다음 비교 묶음을 볼 수 있어요.</p>
        <div v-if="target" class="confirm-row">
          <button type="button" class="confirm-button" :disabled="!canAcknowledge || (feed.changes.length > 0 && !changesOpen)" @click="acknowledge">{{ state.acknowledging ? '확인 저장 중…' : '여기까지 확인' }}</button>
          <span>{{ feed.changes.length && !changesOpen ? '변화 목록을 펼쳐 모두 확인해 주세요.' : '표시된 비교 범위까지만 저장해요.' }}</span>
        </div>
      </template>
      <p v-for="note in feed.notes" :key="note" class="scope-note">{{ note }}</p>
    </template>
    <p class="scope-note">목록 조회·자동 갱신·펼치기만으로 확인 위치를 옮기지 않아요. 확인 버튼을 누른 범위만 저장해요.</p>
  </section>
</template>

<style scoped>
.market-updates { border-top: 1px solid var(--line); padding: 15px 20px; min-width: 0; color: var(--muted); font-size: var(--text-small); line-height: 1.65; }
header { display: flex; flex-wrap: wrap; gap: 8px 18px; align-items: center; justify-content: space-between; }
h3 { margin: 0; color: #edf4ef; font-size: var(--text-body); }
header p { margin: 2px 0 0; }
p { margin: 8px 0; overflow-wrap: anywhere; word-break: keep-all; }
button { border: 1px solid var(--line-strong); border-radius: 5px; padding: 6px 10px; color: var(--mint); background: transparent; font: inherit; }
button:focus-visible, summary:focus-visible { outline: 2px solid var(--mint); outline-offset: 3px; }
.status-warning { color: var(--warning); }
.new-records { color: var(--mint); }
.baseline-record { border-left: 2px solid var(--mint-dim); padding: 4px 12px; margin: 10px 0; }
.baseline-record strong { color: #edf4ef; font-weight: 600; }
.time-range, .scope-note { color: var(--muted-dark); font-size: var(--text-caption); }
details { margin: 10px 0; }
summary { color: var(--mint); cursor: pointer; padding: 4px 0; }
.changes-list { margin: 8px 0 0; padding-left: 21px; }
.changes-list li { padding: 9px 0 11px 4px; border-bottom: 1px solid var(--line); overflow-wrap: anywhere; }
.confirm-row { display: flex; flex-wrap: wrap; gap: 8px 12px; align-items: center; margin-top: 9px; }
.confirm-row span { font-size: var(--text-caption); }
.confirm-button { background: rgba(131, 247, 188, .06); }
@media (max-width: 600px) { .market-updates { padding: 14px 12px; } header { align-items: flex-start; } button { min-height: 38px; } }
</style>
