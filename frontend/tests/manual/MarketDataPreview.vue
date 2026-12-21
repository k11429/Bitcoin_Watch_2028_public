<script setup lang="ts">
import { nextTick, onMounted, ref } from 'vue'
import MarketDataEvidence from '../../src/components/MarketDataEvidence.vue'
const metrics = [
  { id: 'BTC_DOMINANCE', label: 'BTC 도미넌스', unit: '%', value: 58.406546 },
  { id: 'ETH_DOMINANCE', label: 'ETH 도미넌스', unit: '%', value: 11.232691 },
  { id: 'MARKET_CAP', label: '전체 시가총액', unit: 'USD', value: 2699885247577.581 },
  { id: 'VOLUME_24H', label: '전체 24시간 거래대금', unit: 'USD', value: 90231662979.13768 },
].map(metric => ({ ...metric, provider: 'COINGECKO', status: 'STALE', periodEnd: '2026-09-09T04:00:19Z',
  receivedAt: '2026-09-09T04:02:50Z', lastAttemptAt: '2026-09-09T04:02:49Z',
  warnings: ['정상 근거에서 제외하며 마지막 관측은 참고값으로 보존합니다.', '키 미설정 시 시작 1회·수동 갱신만 합니다.'] }))
const verification = ref('렌더링 확인 중')
onMounted(async () => {
  await nextTick()
  document.querySelectorAll<HTMLDetailsElement>('details').forEach(detail => { detail.open = true })
  await nextTick()
  requestAnimationFrame(() => {
    const root = document.querySelector('main')!
    verification.value = `화면 렌더링 완료 · 가로 넘침 ${root.scrollWidth > root.clientWidth ? '있음' : '없음'} (${root.clientWidth}/${root.scrollWidth}px)`
  })
})
</script>

<template>
  <main>
    <h1>시장 자료 제외 사유 · 가상 입력</h1><p role="status">{{ verification }}</p>
    <section><h2>현재 판단 · 시장 근거 0%</h2><MarketDataEvidence :metrics="metrics" /></section>
    <section><h2>과거 판단 · 저장 상태만 표시</h2><MarketDataEvidence :metrics="metrics" historical /></section>
    <section><h2>이전 형식 · 시장 입력 누락</h2><MarketDataEvidence historical /></section>
  </main>
</template>

<style scoped>
main { width: min(880px, calc(100% - 32px)); margin: 24px auto; min-width: 0; color: var(--muted); }
h1 { font-size: 1.2rem; } h2 { font-size: 1rem; } section { margin: 20px 0; padding: 16px; border: 1px solid var(--line); min-width: 0; }
</style>
