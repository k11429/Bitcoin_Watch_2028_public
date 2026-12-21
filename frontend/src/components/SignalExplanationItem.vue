<script setup lang="ts">
import { computed } from 'vue'
import type { SignalExplanationItem } from '../signalExplanation'
import { fundingExplanationView, signalItemStatus } from '../signalExplanation'
import { timestamp } from '../researchWorkspace'
const props = defineProps<{ item: SignalExplanationItem }>()
const funding = computed(() => fundingExplanationView(props.item))
</script>
<template>
 <article class="signal-detail-item" :data-status="item.status">
  <div class="signal-item-heading"><h4>{{ item.label }}</h4><span>{{ funding?.statusLabel ?? signalItemStatus(item.status) }}</span></div>
  <template v-if="funding">
   <dl class="signal-funding-values">
    <div><dt>당시 정산 요율</dt><dd>{{ funding.rawRate === null ? '제공되지 않음' : `${funding.rawRate}% · 원천에서 받은 값` }}</dd></div>
    <div><dt>8시간 환산</dt><dd>{{ funding.normalizedRate === null ? (funding.awaitingInterval ? '주기 검증 후 계산' : '계산값 미제공') : `${funding.normalizedRate}%` }}</dd></div>
    <div><dt>해당 회차 주기</dt><dd>{{ funding.intervalHours === null ? '적용 주기 확인 안 됨' : `${funding.intervalHours}시간` }}</dd></div>
   </dl>
   <p>{{ funding.reason }}</p>
   <p v-if="item.status === 'EXCLUDED'" class="signal-funding-exclusion">이 분석의 점수·근거 확보율에는 반영하지 않았어요.</p>
   <details class="signal-funding-record"><summary>세부 판단 기준·원천 기록</summary><dl><div><dt>판단 기준</dt><dd>{{ item.criterion }}</dd></div></dl><p>{{ item.detail }}</p><p>현재 거래소 주기를 아는 것과 과거 해당 회차의 적용 주기를 검증한 것은 달라요. 당시 응답에 없는 현재 주기나 완료 예정 시각은 추정해 채우지 않아요.</p></details>
  </template>
  <template v-else>
   <dl><div><dt>당시 관측</dt><dd>{{ item.observed || '제공되지 않음' }}</dd></div><div><dt>판단 기준</dt><dd>{{ item.criterion }}</dd></div></dl>
   <p>{{ item.detail }}</p>
  </template>
  <small v-if="item.observedAt || item.receivedAt">관측 기준 {{ timestamp(item.observedAt) }}<br>수신 {{ timestamp(item.receivedAt) }}</small>
 </article>
</template>
<style scoped>
.signal-detail-item .signal-funding-values>div { grid-template-columns: 90px minmax(0,1fr); }
.signal-detail-item .signal-funding-exclusion { color: #d7bd92; font-size: 12px; }
.signal-detail-item .signal-funding-record { margin: 10px 0; padding: 9px 12px; font-size: 12px; }
.signal-detail-item .signal-item-heading>span { white-space: normal; text-align: right; }
@media(max-width:480px) { .signal-detail-item .signal-funding-values>div { grid-template-columns: 83px minmax(0,1fr); gap: 7px; } }
</style>
