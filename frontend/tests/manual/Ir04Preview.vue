<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import TrendTimeframeEvidence from '../../src/components/TrendTimeframeEvidence.vue'
import HelpHint from '../../src/components/HelpHint.vue'
import RegimeHelpText from '../../src/components/RegimeHelpText.vue'
import { trendStateLabel, trendScoreHelp, trendScoreBands, type TrendEvidence } from '../../src/trend'
import { trendCoverageHelp } from '../../src/dataQuality'

const mode = ref('tiny-up')
const dialog = ref<HTMLDialogElement | null>(null)
const modes = [ ['tiny-up', '작은 상승 · 95점'], ['tiny-down', '작은 하락 · 5점'], ['atr-zero', 'ATR 0 · 부분 제공'], ['missing', '자료 부족 · 보류'], ['legacy', '이전 응답 · 미제공'] ]
const evidence = computed<TrendEvidence[]>(() => ['4h', '1d', '1w'].map((timeframe, index) => {
  const down = mode.value === 'tiny-down'
  const legacy = mode.value === 'legacy'
  const missing = mode.value === 'missing'
  const score = missing ? null : down ? 5 : 95
  const sign = down ? -1 : 1
  const movement = legacy ? undefined : {
    status: missing ? 'INSUFFICIENT_DATA' : mode.value === 'atr-zero' ? 'PARTIAL' : 'READY', lookbackBars: 10,
    from: ['2026-09-07T16:00:00Z', '2026-08-30T08:00:00Z', '2026-07-01T08:00:00Z'][index]!, to: '2026-09-09T08:00:00Z',
    closeChangePercent: missing ? null : sign * 0.00000123, ma120ChangePercent: missing ? null : sign * 0.00000000012,
    ma120SlopeAtrPerBar: missing || mode.value === 'atr-zero' ? null : sign * 0.0000025,
    atr14: missing ? null : mode.value === 'atr-zero' ? 0 : 1200,
    explanation: missing ? '필요한 연속 마감된 캔들이 부족해 실제 변화 계산을 보류합니다.' : mode.value === 'atr-zero' ? '현재 ATR14가 0이므로 정규화된 기울기만 계산할 수 없습니다.' : '실제 변화 크기만 설명하며 방향 점수나 분류를 변경하지 않습니다.',
  }
  return { timeframe, weight: [25, 45, 30][index]!, asOf: '2026-09-09T08:00:00Z', receivedAt: '2026-09-09T08:00:02Z',
    candleCount: missing ? 10 : 250, excludedOpenCandles: 1, status: missing ? 'INSUFFICIENT_DATA' : 'READY',
    state: missing ? 'INSUFFICIENT_DATA' : down ? 'STRONG_DOWNTREND' : 'STRONG_UPTREND', score, coveragePercent: missing ? 10 : 100,
    contributions: [{ id: 'ma120-slope', label: 'MA120 방향', points: sign * 5, maximumPoints: 5, value: 0, unit: '%', explanation: '작더라도 양수·음수 방향에 점수가 붙는 기존 규칙입니다. 변화 크기는 별도로 표시합니다.' }],
    warnings: missing ? ['마감된 캔들 자료가 부족해 방향 판단을 보류합니다.'] : [], movement,
  }
}))
const direction = computed(() => trendStateLabel(evidence.value[0]?.state))
function close() { dialog.value?.close() }
onMounted(() => dialog.value?.showModal())
</script>

<template>
  <main style="padding: 24px"><h1>가상 데이터·레이아웃 검증 전용</h1><p>실제 시세·투자 판단이 아닌 화면 확인용 가상 입력입니다. 대시보드·로그인·서버 데이터에는 영향을 주지 않습니다.</p><button @click="dialog?.showModal()">검증 팝업 열기</button></main>
  <dialog ref="dialog" class="indicator-dialog structure-dialog preview-dialog" aria-labelledby="preview-title" @cancel.prevent="close">
    <header><div><span>가상 데이터·레이아웃 검증 전용 · trend-v2.1</span><h2 id="preview-title">가격 방향 · 주기별 근거</h2></div><button type="button" aria-label="검증 팝업 닫기" @click="close">×</button></header>
    <div class="trend-method"><label for="fixture-case">검증 사례 </label><select id="fixture-case" v-model="mode"><option v-for="item in modes" :key="item[0]" :value="item[0]">{{ item[1] }}</option></select><p><RegimeHelpText :text="direction" :context="{ direction }" /> · <HelpHint label="데이터 확보율" :text="trendCoverageHelp" /></p><p>{{ trendScoreHelp }}</p><details><summary>방향 점수 구간</summary><p>{{ trendScoreBands }}</p></details></div>
    <div class="trend-evidence-grid"><TrendTimeframeEvidence v-for="item in evidence" :key="item.timeframe" :evidence="item" unit="USDT" /></div>
  </dialog>
</template>

<style scoped>
.preview-dialog { margin: auto; padding: 0; width: min(900px, calc(100% - 28px)); color: var(--muted); }
.preview-dialog::backdrop { background: #000b; }
select { padding: 6px 10px; background: #172c21; border: 1px solid var(--line); color: #e8f4ed; font: inherit; max-width: 100%; }
</style>
