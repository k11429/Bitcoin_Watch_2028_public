<script setup lang="ts">
import { marketChangeLabel, marketChangeTitle, marketChangeTimes, marketChangeValue, type MarketChange } from '../marketUpdates'
import { publicationTime } from '../publicationHistory'
defineProps<{ change: MarketChange }>()
</script>

<template>
  <span class="change-kind" :class="{ historical: change.historical || change.kind === 'ZONE_HISTORY' }">{{ marketChangeLabel(change) }}</span>
  <h4>{{ marketChangeTitle(change) }}</h4>
  <dl class="change-values">
    <div><dt>이전</dt><dd :title="change.before ?? undefined">{{ marketChangeValue(change, change.before, 'before') }}</dd></div>
    <div><dt>이후</dt><dd :title="change.after ?? undefined">{{ marketChangeValue(change, change.after, 'after') }}</dd></div>
  </dl>
  <dl v-if="marketChangeTimes(change).length" class="event-times">
    <div v-for="row in marketChangeTimes(change)" :key="row.label"><dt>{{ row.label }}</dt><dd>{{ row.value }}</dd></div>
  </dl>
  <p class="change-time">기록 평가 시각 · {{ publicationTime(change.evaluatedAt) }}</p>
  <p v-if="change.historical || change.kind === 'ZONE_HISTORY'" class="change-note">과거 사건을 나중에 확인한 기록이에요. 지금 새로 발생한 실시간 알림은 아니에요.</p>
  <p v-else-if="change.kind === 'WARNING_ENDED'" class="change-note">이번 기록에서 경고가 관측되지 않았어요. 안전이나 위험 해소를 보장하지 않아요.</p>
  <p v-else-if="change.kind === 'CONFIGURATION'" class="change-note">분석 기준이 달라졌어요. 이 차이를 시장 자체의 변화로만 해석하지 않아요.</p>
</template>

<style scoped>
.change-kind { color: var(--mint); font-size: var(--text-caption); }
.change-kind.historical { color: var(--warning); }
h4 { margin: 2px 0 6px; font-size: var(--text-body); color: #edf4ef; font-weight: 600; overflow-wrap: anywhere; }
dl { margin: 0; }
dl > div { display: grid; grid-template-columns: 2.5rem minmax(0, 1fr); gap: 7px; }
dt { color: var(--muted-dark); }
dd { margin: 0; white-space: pre-wrap; overflow-wrap: anywhere; }
.event-times { margin-top: 9px; font-size: var(--text-caption); }
.event-times > div { grid-template-columns: 9rem minmax(0, 1fr); }
.change-time, .change-note { color: var(--muted-dark); font-size: var(--text-caption); margin: 6px 0; overflow-wrap: anywhere; word-break: keep-all; }
@media (max-width: 450px) { .event-times > div { grid-template-columns: minmax(0, 1fr); gap: 0; margin-top: 4px; } }
</style>
