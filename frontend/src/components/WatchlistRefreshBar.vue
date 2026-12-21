<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, ref } from 'vue'
import { createWatchlistRefresh, refreshInitial, refreshSummary } from '../watchlistRefresh'
import { timestamp } from '../researchWorkspace'
const props = defineProps<{ accountId: number }>()
const emit = defineEmits<{ expired: []; completed: [] }>()
const state = ref(refreshInitial()), now = ref(Date.now())
const summary = computed(() => refreshSummary(state.value))
const cooldown = computed(() => Math.max(0, Math.ceil((state.value.nextAllowedAt - now.value) / 1000)))
const runner = createWatchlistRefresh({ accountId: props.accountId, update: value => { state.value = value; now.value = Date.now() }, expired: () => emit('expired'), completed: () => emit('completed') })
let clock: ReturnType<typeof setInterval> | undefined
onMounted(() => { clock = setInterval(() => { now.value = Date.now() }, 1000) })
onBeforeUnmount(() => { runner.dispose(); if (clock) clearInterval(clock) })
</script>
<template>
 <section class="watch-refresh" aria-label="관심종목 분석 일괄 갱신" :aria-busy="state.running">
  <div class="watch-refresh-line">
   <button class="watch-refresh-start" type="button" :disabled="state.running || cooldown > 0" @click="runner.start()">{{ state.running ? '관심종목 분석 확인 중…' : cooldown ? `다시 확인 · ${cooldown}초 후` : '관심종목 분석 일괄 갱신' }}</button>
   <span v-if="!state.startedAt" class="watch-refresh-hint">세 가격 규칙·Signal 자료를 순서대로 확인해요.</span>
   <p v-else role="status" aria-live="polite" class="watch-refresh-summary">
    <template v-if="state.running && !summary.total">관심종목 목록 확인 중</template>
    <template v-else-if="!summary.total && !state.error">등록된 관심종목이 없어요.</template>
    <template v-else-if="summary.total">{{ summary.done }} / {{ summary.total }}개 종목 확인 처리<span v-if="summary.held"> · 판단 보류 {{ summary.held }}</span><span v-if="summary.failed"> · 실패 {{ summary.failed }}</span><span v-if="summary.waiting"> · 재확인 필요 {{ summary.waiting }}</span><span v-if="summary.cancelled"> · 중단 {{ summary.cancelled }}</span></template>
   </p>
   <button v-if="state.running" type="button" class="watch-refresh-stop" @click="runner.cancel()">확인 중단</button>
  </div>
  <p v-if="state.error" role="alert" class="watch-refresh-error">{{ state.error }}</p>
  <details class="watch-refresh-details">
   <summary>{{ state.startedAt ? '종목별 결과·갱신 범위' : '갱신 범위·동작 안내' }}</summary>
   <p>현재 계정에 등록한 관심종목만 확인해요. 최신 자료는 재사용하고, 오래되거나 빠진 자료는 기존 서버 수집 규칙에 따라 요청해요. 반복 클릭으로 수집 제한을 우회하지 않아요.</p>
   <p>가격 규칙은 4시간·일간·주간, Signal은 4시간 자료와 기존 시장환경을 확인해요. 장기 백테스트 이력·VIX·온체인 등을 새로 수집하는 기능은 아니에요. 등록한 BTC의 가격 규칙은 기존 상시 수집 자료를 조회해요.</p>
   <p>탭을 옮겨도 확인을 계속해요. 페이지를 닫거나 로그아웃하면 남은 확인은 중단되지만, 이미 요청한 서버 수집을 취소하지는 않아요. 수집 중인 경로는 최대 2분까지 확인해요.</p>
   <p v-if="state.startedAt" class="watch-refresh-time">실행 {{ timestamp(state.startedAt) }}<template v-if="state.finishedAt"> · 확인 종료 {{ timestamp(state.finishedAt) }}</template> · 아래 결과는 이번 실행 시점 기준이에요.</p>
   <ul v-if="state.rows.length" class="watch-refresh-rows">
    <li v-for="row in state.rows" :key="`${row.market.provider}:${row.market.symbol}`">
     <strong>{{ row.market.asset }} · {{ row.market.provider === 'UPBIT' ? 'Upbit' : 'Binance' }} / {{ row.market.quote }}</strong>
     <div v-for="kind in (['rules','signal'] as const)" :key="kind" class="watch-refresh-step" :data-phase="row[kind].phase">
      <span>{{ kind === 'rules' ? '세 가격 규칙' : 'Signal' }}</span><div><b>{{ row[kind].message }}</b><small v-if="row[kind].fetchedAt">원천 조회 {{ timestamp(row[kind].fetchedAt) }}</small><p v-for="note in row[kind].notes" :key="note">{{ note.startsWith('재요청 기준 시각: ') ? `재요청 기준 ${timestamp(note.slice(11))}` : note }}</p></div>
     </div>
    </li>
   </ul>
  </details>
 </section>
</template>
<style scoped>
.watch-refresh{padding:12px 16px;margin:0 0 18px;border:1px solid #345246;border-radius:10px;background:#0d211a;color:#d5e8dd}.watch-refresh-line{display:flex;align-items:center;gap:10px 16px;flex-wrap:wrap}.watch-refresh button{font:inherit;font-size:14px;padding:9px 13px;border-radius:7px;border:1px solid #477e62;background:#173c2a;color:#a5f3c6;cursor:pointer}.watch-refresh button:disabled{opacity:.65;cursor:default}.watch-refresh .watch-refresh-stop{background:transparent;color:#dcc49c;border-color:#76664d}.watch-refresh-hint,.watch-refresh-summary{font-size:13px;color:#bad0c4;margin:0;line-height:1.7}.watch-refresh-details{margin-top:8px;font-size:13px;line-height:1.7}.watch-refresh-details summary{cursor:pointer;color:#9ddcba;width:fit-content}.watch-refresh-details p{margin:7px 0;color:#bad0c4;overflow-wrap:anywhere}.watch-refresh-time{font-variant-numeric:tabular-nums}.watch-refresh-rows{list-style:none;padding:0;margin:12px 0 0;display:grid;grid-template-columns:repeat(auto-fit,minmax(min(100%,320px),1fr));gap:12px}.watch-refresh-rows>li{padding:12px;background:#10281e;border:1px solid #304c3f;border-radius:8px;min-width:0}.watch-refresh-rows strong{font-size:14px}.watch-refresh-step{display:grid;grid-template-columns:85px minmax(0,1fr);gap:8px;margin-top:10px}.watch-refresh-step b{font-weight:600}.watch-refresh-step small{display:block;font-size:12px;color:#a9c1b3}.watch-refresh-step p{font-size:12px;margin:3px 0}.watch-refresh-step[data-phase=ready] b{color:#9eebbb}.watch-refresh-step[data-phase=held] b,.watch-refresh-step[data-phase=waiting] b{color:#e6c28b}.watch-refresh-error,.watch-refresh-step[data-phase=failed] b{color:#ffb3ad}.watch-refresh button:focus-visible,.watch-refresh summary:focus-visible{outline:2px solid #9fe7bc;outline-offset:3px}@media(max-width:480px){.watch-refresh{padding:12px}.watch-refresh-start{width:100%}.watch-refresh-step{grid-template-columns:78px minmax(0,1fr)}}
</style>
