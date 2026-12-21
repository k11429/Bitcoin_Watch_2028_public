<script setup lang="ts">
import { computed } from 'vue'
import HelpHint from './HelpHint.vue'
import { useIndicatorDynamics } from '../useIndicatorDynamics'
import { changeLabel, changeSections, historyAvailability } from '../indicatorDynamics'
import { recoveryLabel, recoverySections } from '../historyRecovery'
import { pathLabel, pathSections } from '../indicatorPath'
const props = defineProps<{ area?: string; metricId?: string; provider?: string; compact?: boolean }>()
const { report, failed, recovery, recoveryFailed } = useIndicatorDynamics()
const metrics = computed(() => report.value?.metrics.filter(m => (!props.area || m.area === props.area)
  && (!props.metricId || m.id === props.metricId) && (!props.provider || m.provider === props.provider)) ?? [])
</script>

<template>
  <div class="indicator-changes">
    <div v-if="!compact" class="change-row">
      <span v-if="recoveryFailed">과거 자료 보충 상태 확인 실패</span>
      <HelpHint v-else-if="recovery" :label="recoveryLabel(recovery)" :text="recovery.note" :sections="recoverySections(recovery)" small-text />
      <span v-else>과거 자료 보충 상태 확인 중…</span>
    </div>
    <span v-if="failed">변화 이력 조회 실패 · 방향 판단 보류</span>
    <span v-else-if="!report">변화 이력 확인 중…</span>
    <div v-for="metric in metrics" :key="`${metric.provider}:${metric.id}`" class="change-row">
      <span v-if="!compact" class="change-name">{{ metric.label }}<span v-if="metric.area === 'DERIVATIVES'"> · {{ metric.provider }}</span></span>
      <HelpHint v-for="change in metric.changes" :key="change.window" :label="changeLabel(change)"
        :text="change.interpretation" :sections="changeSections(change, report!.asOf)" small-text />
      <HelpHint v-if="metric.path" :label="pathLabel(metric.path)" :text="metric.path.explanation" :sections="pathSections(metric.path)" small-text />
      <span v-if="historyAvailability(metric)" class="market-history-range"><HelpHint :label="historyAvailability(metric)!.label" :text="historyAvailability(metric)!.text" small-text /></span>
    </div>
  </div>
</template>

<style scoped>
.indicator-changes { font-size: .875rem; line-height: 1.55; color: var(--muted); }
.change-row { display: flex; flex-wrap: wrap; gap: 4px 12px; margin: 5px 0; }
.change-name { color: #e9f5ee; }
.market-history-range { flex-basis: 100%; color: var(--muted-dark); font-size: .8125rem; }
</style>
