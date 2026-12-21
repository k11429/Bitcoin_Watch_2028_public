<script setup lang="ts">
import type { DynamicsReport } from '../indicatorDynamics'
import { publicationTime, recordedNumber } from '../publicationHistory'
defineProps<{ report: DynamicsReport }>()
const direction = (value: string) => ({ UP: '증가', DOWN: '감소', UNCHANGED: '동일', WITHIN_BAND: '기준 범위 이내', UNKNOWN: '판단 보류' } as Record<string, string>)[value] ?? value
</script>

<template>
  <div class="recorded-changes">
    <p>{{ report.note }}</p>
    <p class="recorded-meta">당시 변화 평가 {{ publicationTime(report.asOf) }} · {{ report.ruleVersion }} · 당시 Regime 반영 여부: {{ report.appliedToRegime ? '반영' : '미반영' }}</p>
    <p v-if="!report.metrics.length">이 기록에 저장된 지표 변화 항목이 없어요.</p>
    <details v-for="metric in report.metrics" :key="`${metric.provider}:${metric.id}`">
      <summary>{{ metric.label }} · {{ metric.provider }} <span class="recorded-meta">당시 자료 상태 {{ metric.currentQuality }}</span></summary>
      <article v-for="change in metric.changes" :key="change.window">
        <h5>{{ change.window }} · {{ direction(change.direction) }} <span class="recorded-meta">{{ change.status }}</span></h5>
        <p>{{ change.interpretation }}</p>
        <dl>
          <div><dt>비교 값</dt><dd>{{ recordedNumber(change.previous) }} → {{ recordedNumber(change.current) }}</dd></div>
          <div><dt>차이</dt><dd>{{ recordedNumber(change.difference) }} {{ change.differenceUnit }}</dd></div>
          <div><dt>기준값 대비 변화율</dt><dd>{{ recordedNumber(change.changePercent) }}{{ change.changePercent === null ? '' : ' %' }}</dd></div>
          <div><dt>비교 기간</dt><dd>{{ publicationTime(change.from) }} → {{ publicationTime(change.to) }}</dd></div>
          <div><dt>저장된 관측·지속 횟수</dt><dd>{{ change.samples }}개 · {{ change.consecutiveChanges }}회</dd></div>
        </dl>
        <details v-if="change.evidenceIds.length"><summary>당시 근거 식별자 {{ change.evidenceIds.length }}개</summary><p class="recorded-ids">{{ change.evidenceIds.join(' · ') }}</p></details>
      </article>
      <article v-if="metric.path">
        <h5>변화 크기·지속성·전환 <span class="recorded-meta">{{ metric.path.status }}</span></h5>
        <p>{{ metric.path.explanation }}</p>
        <dl>
          <div><dt>저장된 방향·전환 상태</dt><dd>{{ direction(metric.path.direction) }} · {{ metric.path.transition }}</dd></div>
          <div><dt>최근 변화 / 기준 변화폭</dt><dd>{{ recordedNumber(metric.path.latestStep) }} / {{ recordedNumber(metric.path.typicalStep) }} {{ metric.path.stepUnit }}</dd></div>
          <div><dt>변화폭 배율 / 기준 범위</dt><dd>{{ recordedNumber(metric.path.magnitudeRatio) }}배 / {{ recordedNumber(metric.path.noiseBand) }} {{ metric.path.stepUnit }}</dd></div>
          <div><dt>같은 방향 / 이전 방향 횟수</dt><dd>{{ metric.path.consecutiveSteps }}회 / {{ metric.path.precedingSteps }}회</dd></div>
          <div><dt>기준 구간</dt><dd>{{ publicationTime(metric.path.baselineFrom) }} → {{ publicationTime(metric.path.baselineTo) }} · {{ metric.path.baselineSamples }}개</dd></div>
          <div><dt>최근 비교 구간</dt><dd>{{ publicationTime(metric.path.from) }} → {{ publicationTime(metric.path.to) }}</dd></div>
          <div><dt>저장된 정책·간격</dt><dd>{{ metric.path.policyVersion }} · {{ metric.path.interval }}</dd></div>
        </dl>
        <details v-if="metric.path.evidenceIds.length"><summary>당시 흐름 근거 식별자 {{ metric.path.evidenceIds.length }}개</summary><p class="recorded-ids">{{ metric.path.evidenceIds.join(' · ') }}</p></details>
      </article>
    </details>
  </div>
</template>

<style scoped>
.recorded-changes { min-width: 0; font-size: .875rem; line-height: 1.6; overflow-wrap: anywhere; }
p { margin: 6px 0; }
details { padding: 9px 0; border-top: 1px solid var(--line); }
summary { cursor: pointer; color: var(--mint); }
article { padding: 10px 0 8px 12px; margin-top: 8px; border-left: 2px solid #3d594b; }
h5 { margin: 0 0 5px; color: #e9f5ee; font-size: .875rem; }
.recorded-meta, .recorded-ids { color: var(--muted); font-size: .8125rem; font-weight: 400; }
dl { margin: 8px 0; }
dl>div { display: grid; grid-template-columns: minmax(110px, 1fr) minmax(0, 3fr); gap: 4px 12px; margin: 4px 0; }
dt { color: #adc8bb; }
dd { margin: 0; min-width: 0; }
@media(max-width:550px) { dl>div { grid-template-columns: 1fr; gap: 0; } }
</style>
