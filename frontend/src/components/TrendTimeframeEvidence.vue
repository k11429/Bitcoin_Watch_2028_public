<script setup lang="ts">
import { computed } from 'vue'
import { dataQualityLabel, trendCoverageHelp } from '../dataQuality'
import { trendStateLabel, trendScore, trendTimeframe, movementPeriod, movementStatus, movementRows, movementAtr, movementExplanation, trendContributionMeasurement, type TrendEvidence } from '../trend'

const props = defineProps<{ evidence: TrendEvidence; unit: string }>()
const rows = computed(() => movementRows(props.evidence.movement))
function time(value?: string | null) {
  return value && Number.isFinite(Date.parse(value)) ? new Intl.DateTimeFormat('ko-KR', {
    year: 'numeric', month: '2-digit', day: '2-digit', hour: '2-digit', minute: '2-digit', timeZone: 'Asia/Seoul',
  }).format(new Date(value)) + ' KST' : '미제공'
}
</script>

<template>
  <article class="trend-evidence">
    <div class="evidence-heading"><strong>{{ trendTimeframe(evidence.timeframe) }}</strong><span>반영 {{ evidence.weight }}%</span></div>
    <section class="evidence-part">
      <h3>방향 조건</h3><p class="direction-state">{{ trendStateLabel(evidence.state) }}</p>
      <p class="direction-score">방향 점수 <b>{{ trendScore(evidence.score) }}</b></p>
      <details v-if="evidence.contributions?.length" class="evidence-details">
        <summary>점수 구성 보기</summary>
        <div v-for="part in evidence.contributions" :key="part.id" class="contribution">
          <div><strong>{{ part.label }}</strong><b>{{ part.points == null ? '부족' : part.points > 0 ? `+${part.points}` : part.points }}</b></div>
          <p v-if="trendContributionMeasurement(part, evidence.movement) != null">측정값 {{ trendContributionMeasurement(part, evidence.movement) }}</p><p>{{ part.explanation }}</p>
        </div>
      </details>
    </section>
    <section class="evidence-part">
      <h3>실제 변화 크기 <span>{{ movementStatus(evidence.movement?.status) }}</span></h3>
      <p>{{ movementPeriod(evidence.timeframe, evidence.movement?.lookbackBars) }}</p>
      <dl class="movement-values"><div v-for="row in rows" :key="row.label"><dt>{{ row.label }}</dt><dd>{{ row.text }}</dd></div></dl>
      <details class="evidence-details"><summary>측정 방법·기간 보기</summary>
        <p>{{ movementExplanation(evidence.movement) }}</p>
        <p>비교 시작 {{ time(evidence.movement?.from) }}<br>비교 종료 {{ time(evidence.movement?.to) }}</p>
        <p>최근 ATR14 {{ movementAtr(evidence.movement, unit) }}</p>
      </details>
    </section>
    <section class="evidence-part">
      <h3>자료 충분성 <span>{{ dataQualityLabel(evidence.status) }}</span></h3>
      <p>마감 캔들 {{ evidence.candleCount }}개 · 데이터 확보율 {{ evidence.coveragePercent }}%</p>
      <details class="evidence-details"><summary>확보율·수신 시각 보기</summary><p>{{ trendCoverageHelp }}</p><p>캔들 마감 {{ time(evidence.asOf) }}<br>최근 수신 {{ time(evidence.receivedAt) }}</p>
        <p v-if="evidence.excludedOpenCandles">분석에서 제외된 캔들 {{ evidence.excludedOpenCandles }}개</p>
      </details>
      <ul v-if="evidence.warnings?.length" class="evidence-warnings"><li v-for="warning in evidence.warnings" :key="warning">{{ warning }}</li></ul>
    </section>
  </article>
</template>

<style scoped>
.trend-evidence { min-width: 0; padding: 14px 16px; color: #bdcdc3; font-size: 13px; line-height: 1.55; border-right: 1px solid var(--line); }
.trend-evidence:last-child { border-right: 0; }
.evidence-heading { display: flex; justify-content: space-between; gap: 8px; align-items: baseline; }
.evidence-heading strong { color: #eaf4ee; font-size: 15px; }
.trend-evidence span { color: #91afa0; font-size: 12px; font-weight: 400; }
.evidence-part { padding-top: 10px; margin-top: 10px; border-top: 1px solid var(--line); }
.trend-evidence h3 { display: flex; flex-wrap: wrap; align-items: baseline; gap: 4px 8px; margin: 0 0 4px; font-size: 13px; color: #eaf4ee; }
.trend-evidence p { margin: 4px 0; font-size: 13px; line-height: 1.55; word-break: keep-all; overflow-wrap: anywhere; }
.trend-evidence .direction-state { color: #eaf4ee; }
.direction-score { display: flex; flex-wrap: wrap; gap: 4px 10px; }
.trend-evidence b { color: #dcebe2; font-size: 13px; font-weight: 600; }
.evidence-details { margin-top: 6px; font-size: 12px; }
.evidence-details summary { color: #90dcb0; cursor: pointer; }
.evidence-details summary:focus-visible { outline: 2px solid var(--mint); outline-offset: 2px; }
.evidence-details p { font-size: 12px; }
.contribution { margin-top: 8px; padding-top: 8px; border-top: 1px solid var(--line); }
.contribution>div { display: flex; justify-content: space-between; gap: 8px; }
.contribution strong { color: #d7e6dd; font-size: 12px; }
.movement-values { display: grid; gap: 6px; margin: 8px 0; }
.movement-values div { display: flex; flex-wrap: wrap; justify-content: space-between; gap: 2px 8px; }
.movement-values dt { font-size: 12px; }
.movement-values dd { margin: 0; color: #eaf4ee; font-size: 13px; font-variant-numeric: tabular-nums; }
.evidence-warnings { margin: 7px 0 0; padding-left: 16px; color: var(--warning); font-size: 12px; }
@media(max-width: 820px) { .trend-evidence { border-right: 0; border-bottom: 1px solid var(--line); } .trend-evidence:last-child { border-bottom: 0; } }
</style>
