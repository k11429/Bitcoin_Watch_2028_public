<script setup lang="ts">
import { computed } from 'vue'
import { fundingHistoryHelp, fundingHistoryView, type FundingHistoryStatus } from '../derivatives'

const props = defineProps<{
  provider: string
  rows: FundingHistoryStatus[] | null
  status: 'LOADING' | 'READY' | 'ERROR' | 'AUTH'
}>()
const history = computed(() => fundingHistoryView(props.rows, props.provider, props.status))
</script>

<template>
  <details class="derivatives-evidence">
    <summary>Funding 이력·주기 확인</summary>
    <p>{{ history.state }} · {{ history.message }}</p>
    <p>{{ history.quality }}<template v-if="history.reason"> · {{ history.reason }}</template></p>
    <dl class="derivatives-metrics">
      <div><dt>저장된 정산값</dt><dd>{{ history.available }}</dd></div>
      <div><dt>직전 정산 시각</dt><dd>{{ history.previousSettlementAt }}</dd></div>
      <div><dt>최근 정산 시각</dt><dd>{{ history.latestSettlementAt }}</dd></div>
      <div><dt>관측된 정산 주기</dt><dd>{{ history.interval }}</dd></div>
      <div><dt>주기 관측 시작</dt><dd>{{ history.observedFrom }}</dd></div>
      <div><dt>주기 최근 확인</dt><dd>{{ history.observedThrough }}</dd></div>
      <div><dt>다음 자동 재시도</dt><dd>{{ history.nextRetryAt }}</dd></div>
    </dl>
    <div class="derivatives-timing">
      <p>최근 보충 시도 {{ history.lastAttemptAt }} · 성공 {{ history.lastSuccessAt }}</p>
      <p>보충 조회 구간 {{ history.from }} → {{ history.to }} · 받은 정산값 {{ history.fetched }}</p>
    </div>
    <p>{{ fundingHistoryHelp }}</p>
  </details>
</template>
