<script setup lang="ts">
import { computed } from 'vue'
import { investmentNumber as n, type InvestmentDecision } from '../investment'
import { timestamp } from '../researchWorkspace'
const props = defineProps<{ decision: InvestmentDecision; historical?: boolean; stale?: boolean }>()
const r = computed(() => props.decision.result)
const cards = computed(() => [
  { label: '장기 보유', quantity: n(r.value.coreQuantity, 8) + ' BTC', card: r.value.core },
  { label: '추가 매수', quantity: '계획 조건 확인', card: r.value.buy },
  { label: '매매 물량 매도', quantity: n(r.value.tradingQuantity, 8) + ' BTC 한도', card: r.value.sell },
])
const money = (value: number | null | undefined) => value == null ? '계산 보류' : n(value) + ' ' + r.value.currency
</script>
<template>
  <section class="investment-result" aria-label="저장된 투자 판단">
    <p class="investment-status">{{ historical ? '과거 기록 · 당시 근거' : stale ? '저장된 판단 · 다시 평가 필요' : '방금 저장한 판단' }} · 기준 {{ decision.planRevision }}번 · 평가 {{ timestamp(r.evaluatedAt) }}</p>
    <p>4시간 마감 기준가격 <strong>{{ money(r.referencePrice) }}</strong> · 봉 마감 {{ timestamp(r.candleThrough) }}<br>실시간 가격이나 주문 실행 결과가 아니에요.</p>
    <div class="investment-cards">
      <article v-for="item in cards" :key="item.label" class="investment-card" :data-state="item.card.state">
        <span class="eyebrow">{{ item.label }} · {{ item.quantity }}</span><h3>{{ item.card.title }}</h3>
        <ul><li v-for="reason in item.card.reasons" :key="reason">{{ reason }}</li></ul>
        <p class="investment-next">{{ item.card.nextCheck }}</p>
      </article>
    </div>
    <div class="investment-capacity">
      <div><span class="eyebrow">추가 투입 계산 한도 · 매수 권유 금액이 아니에요</span><h3>{{ money(r.capacity.maximumAdditionalCash) }}</h3><p>{{ r.capacity.maximumAdditionalQuantity == null ? '필요한 기준을 입력하면 계산해요.' : n(r.capacity.maximumAdditionalQuantity, 8) + ' BTC 이내 · 매수 수수료 포함' }}</p></div>
      <dl><div><dt>입력 기준 총자산</dt><dd>{{ money(r.capacity.portfolioValue) }}</dd></div><div><dt>BTC 비중</dt><dd>{{ n(r.capacity.btcWeightPercent) }}%</dd></div><div><dt>평균단가 대비 평가손익 · 수수료 제외</dt><dd>{{ money(r.capacity.unrealizedPnl) }}</dd></div><div><dt>기존 매매 물량의 계산상 위험</dt><dd>{{ money(r.capacity.existingTradingRisk) }}</dd></div><div><dt>남은 매매 손실 한도</dt><dd>{{ money(r.capacity.remainingRisk) }}</dd></div></dl>
      <p><strong>{{ r.allocation.title }}</strong> · {{ r.allocation.reasons.join(' ') }}</p>
      <ul><li v-for="reason in r.capacity.reasons" :key="reason">{{ reason }}</li></ul>
    </div>
    <p class="investment-changes"><strong>직전 기록과 달라진 점</strong> · {{ decision.changes.join(' ') }}</p>
    <details><summary>판단 근거와 당시 투자 기준</summary>
      <p>일봉 {{ r.evidence.daily?.score ?? '—' }}점 · 주봉 {{ r.evidence.weekly?.score ?? '—' }}점. 점수는 기존 가격 방향 규칙이며 성공 확률이 아니에요.</p>
      <p>공통 환경 자료: {{ r.evidence.regimeQuality }} / 위험: {{ r.evidence.regimeRisk }}<br>지지 구간 상단 {{ money(r.evidence.support) }} · 저항 구간 하단 {{ money(r.evidence.resistance) }}. 참고 구간이며 자동 목표가로 쓰지 않아요.</p>
      <p>당시 장기 {{ decision.plan.coreQuantity }} BTC / 매매 {{ decision.plan.tradingQuantity }} BTC<br>추매 상한 {{ decision.plan.buyBelow ?? '미설정' }} / 익절 {{ decision.plan.takeProfit ?? '미설정' }} / 손실 제한 {{ decision.plan.stopLoss ?? '미설정' }} {{ r.currency }}</p>
      <p>현금 {{ decision.plan.cash ?? '미설정' }} / 다른 자산 {{ decision.plan.otherAssets ?? '미설정' }} / 매매 손실 한도 {{ decision.plan.lossBudget ?? '미설정' }} {{ r.currency }}<br>BTC 최대 비중 {{ decision.plan.maxWeightPercent ?? '미설정' }}% / 편도 수수료 {{ decision.plan.feePercent ?? '미설정' }}%</p>
      <p class="investment-thesis">보유 메모: {{ decision.plan.thesis || '미입력' }}<br>재검토 날짜: {{ decision.plan.reviewDate ?? '미설정' }} · 기준 저장 {{ timestamp(decision.planUpdatedAt) }}</p>
      <ul><li v-for="note in r.notes" :key="note">{{ note }}</li></ul>
      <details><summary>자료 상태와 평가 규칙</summary><p>{{ r.evidence.limitations.join(' · ') || '추가 자료 제한 없음' }}</p><p>{{ r.ruleVersion }} · {{ r.evidence.trendVersion }} · {{ r.evidence.regimeVersion }}<br>기록 ID {{ decision.id }}</p></details>
    </details>
  </section>
</template>
