<script setup lang="ts">
import { computed } from 'vue'
import { marketDataEvidence } from '../marketDataEvidence'
const props = defineProps<{ domains?: unknown; metrics?: unknown; historical?: boolean }>()
const evidence = computed(() => marketDataEvidence({ domains: props.domains, metrics: props.metrics }, props.historical))
</script>

<template>
  <details class="market-data-evidence">
    <summary>{{ evidence.summary }}</summary>
    <p class="market-evidence-note">{{ evidence.note }}</p>
    <p v-if="!evidence.inputProvided">마지막 값·관측 시각·수신 시각을 확인할 입력이 없어요. 다른 시점의 값으로 대신 표시하지 않아요.</p>
    <article v-for="metric in evidence.rows" :key="metric.id">
      <div class="market-evidence-heading"><h5>{{ metric.label }}</h5><span>{{ metric.statusLabel }}</span></div>
      <p class="market-evidence-value">{{ metric.valueText }}<span v-if="metric.value !== null"> {{ metric.unit }}</span></p>
      <p class="market-evidence-note">{{ metric.valueNote }}</p>
      <dl>
        <div><dt>관측 시각</dt><dd>{{ metric.observedAt }}</dd></div>
        <div><dt>실제 수신</dt><dd>{{ metric.receivedAt }}</dd></div>
        <div><dt>마지막 수집 시도</dt><dd>{{ metric.attemptedAt }}</dd></div>
      </dl>
      <p class="market-evidence-note">{{ metric.provider }} · 저장 상태 {{ metric.status }}</p>
      <ul v-if="metric.warnings.length"><li v-for="(warning, index) in metric.warnings" :key="index">{{ warning }}</li></ul>
    </article>
  </details>
</template>

<style scoped>
.market-data-evidence { margin-top: 8px; padding: 8px 0; min-width: 0; border-top: 1px solid var(--line); font-size: .8125rem; line-height: 1.55; }
.market-data-evidence :is(p, li, dt, dd, summary, h5, span) { word-break: keep-all; overflow-wrap: anywhere; }
summary { color: var(--mint); cursor: pointer; }
p { margin: 5px 0; }
article { margin-top: 10px; padding: 10px 0 2px; border-top: 1px solid var(--line); }
.market-evidence-heading { display: flex; flex-wrap: wrap; align-items: baseline; justify-content: space-between; gap: 4px 10px; }
h5 { margin: 0; color: #e9f5ee; font-size: .8125rem; }
.market-evidence-heading>span { color: #c9d6bb; }
.market-evidence-value { color: #edf6f1; font-size: .875rem; }
.market-evidence-note { color: var(--muted); }
dl { margin: 6px 0; }
dl>div { display: grid; grid-template-columns: minmax(90px, 1fr) minmax(0, 3fr); gap: 3px 10px; margin: 3px 0; }
dt { color: #adc8bb; }
dd { min-width: 0; margin: 0; }
ul { margin: 6px 0; padding-left: 18px; }
@media(max-width:550px) { dl>div { grid-template-columns: 1fr; gap: 0; } }
</style>
