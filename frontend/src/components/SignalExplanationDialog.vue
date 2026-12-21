<script setup lang="ts">
import { computed, nextTick, onBeforeUnmount, ref, useId, watch } from 'vue'
import type { SignalResult } from '../researchWorkspace'
import { timestamp } from '../researchWorkspace'
import { regimeRisk } from '../regime'
import { coverageFormula, signalRiskMeaning, signalStateLabel, type SignalDetailTab, type SignalCoverageArea } from '../signalExplanation'
import SignalExplanationItem from './SignalExplanationItem.vue'
const props = defineProps<{ open: boolean; data: SignalResult; initialTab: SignalDetailTab; stale: boolean; returnFocus?: HTMLElement | null }>()
const emit = defineEmits<{ dismiss: [] }>()
const dialog = ref<HTMLDialogElement | null>(null), tab = ref<SignalDetailTab>('risk')
const titleId = useId(), descriptionId = useId()
const titles = { risk: '왜 위험 경고인가요?', coverage: '근거 확보율은 어떻게 계산하나요?', score: '왜 점수가 제한됐나요?' }
const detail = computed(() => props.data.explanation)
const formula = computed(() => coverageFormula(detail.value?.coverageAreas ?? []))
const risks = computed(() => detail.value?.riskItems.filter(i => ['CAUTION', 'HIGH'].includes(i.status)) ?? [])
const otherRisks = computed(() => detail.value?.riskItems.filter(i => !['CAUTION', 'HIGH'].includes(i.status)) ?? [])
const heading = computed(() => tab.value === 'risk' && props.data.state !== 'RISK' ? '현재 상태와 위험 근거' : titles[tab.value])
const missingItems = (area: SignalCoverageArea) => area.items.filter(item => ['EXCLUDED', 'UNAVAILABLE'].includes(item.status))
const includedItems = (area: SignalCoverageArea) => area.items.filter(item => !['EXCLUDED', 'UNAVAILABLE'].includes(item.status))
function restoreFocus() {
 if (dialog.value?.open) return
 emit('dismiss')
 if (!document.querySelector('dialog[open], [aria-modal="true"]') && props.returnFocus?.isConnected) props.returnFocus.focus({ preventScroll: true })
}
function trapFocus(event: KeyboardEvent) {
 if (event.key !== 'Tab' || !dialog.value?.open) return
 const el = dialog.value
 const controls = Array.from(el.querySelectorAll<HTMLElement>('button:not([disabled]), summary, [href], input:not([disabled]), select:not([disabled]), textarea:not([disabled]), [tabindex]:not([tabindex="-1"])'))
   .filter(control => control.getClientRects().length > 0)
 const first = controls[0], last = controls[controls.length - 1]
 if (!first || !last) { event.preventDefault(); el.focus(); return }
 if (event.shiftKey && (document.activeElement === first || document.activeElement === el)) { event.preventDefault(); last.focus() }
 else if (!event.shiftKey && (document.activeElement === last || document.activeElement === el)) { event.preventDefault(); first.focus() }
}
watch(() => props.open, async open => {
 if (open) tab.value = props.initialTab
 await nextTick()
 const el = dialog.value
 if (!el) return
 if (!props.open) { if (el.open) el.close(); return }
 if (el.open) return
 const other = document.querySelector('dialog[open], [aria-modal="true"]')
 if (other && other !== el) { emit('dismiss'); return }
 el.showModal()
}, { immediate: true })
onBeforeUnmount(() => { if (dialog.value?.open) dialog.value.close() })
</script>
<template>
 <Teleport to="body">
  <dialog ref="dialog" class="signal-explanation-dialog" :aria-labelledby="titleId" :aria-describedby="descriptionId" @cancel.prevent="emit('dismiss')" @close="restoreFocus" @keydown="trapFocus">
   <header class="signal-detail-header"><div><span>SIGNAL 판단 근거</span><h2 :id="titleId">{{ heading }}</h2></div><button type="button" autofocus aria-label="Signal 상세 근거 닫기" @click="emit('dismiss')">×</button></header>
   <p :id="descriptionId" class="signal-detail-context">{{ data.market }} · 4시간<br>이 분석의 계산 시각 {{ timestamp(data.asOf) }}</p>
   <nav class="signal-detail-tabs" aria-label="Signal 설명 항목"><button v-for="(label, key) in {risk:'위험 근거',coverage:'확보율 근거',score:'점수 제한'}" :key="key" type="button" :aria-pressed="tab === key" @click="tab = key">{{ label }}</button></nav>
   <div class="signal-detail-body">
    <p v-if="stale" class="signal-detail-warning">이전 분석의 근거예요. 창을 닫고 분석을 새로고침하면 현재 판단을 확인할 수 있어요. 열린 팝업에 다른 시점의 자료를 섞지 않아요.</p>
    <p v-if="!detail" class="signal-detail-warning">이 응답에는 당시 세부 근거가 포함되지 않았어요. 기존 점수와 제한 문구만 확인할 수 있으며, 위험을 일으킨 지표나 부족한 자료를 추측하지 않아요. 상세 근거가 포함된 서버 적용 후 새 분석을 확인해 주세요.</p>
    <section v-if="tab === 'risk'" class="signal-risk-section">
     <div class="signal-detail-highlight"><strong>{{ signalStateLabel(data.state) }} · {{ regimeRisk(data.regimeRisk) }}</strong><p>{{ signalRiskMeaning(data.regimeRisk) }}</p><p v-if="data.state === 'HELD'">위험 관측과 별개로 필수 자료가 부족해 최종 점수는 보류됐어요. ‘점수 제한’에서 보류 사유를 확인하세요.</p></div>
     <h3>이번 분석에서 위험을 올린 근거</h3>
     <SignalExplanationItem v-for="item in risks" :key="item.id" :item="item" />
     <p v-if="!risks.length">{{ detail ? '이 응답에 기록된 유효한 위험 상향 근거가 없어요. 미확인 자료나 이전 근거 미제공을 안전하다는 뜻으로 해석하지 않아요.' : '당시 지표별 수치·기준은 제공되지 않았어요.' }}</p>
     <details v-if="otherRisks.length"><summary>그 밖에 확인한 위험 자료 · {{ otherRisks.length }}개</summary><SignalExplanationItem v-for="item in otherRisks" :key="item.id" :item="item" /></details>
     <p class="signal-detail-note">여러 경고의 점수를 더하지 않고 유효한 경고 중 가장 높은 수준을 사용해요. 알트 화면에서도 이 항목은 BTC 시장환경이며, 해당 알트 자체의 Funding·OI를 분석한 값은 아니에요.</p>
    </section>
    <section v-else-if="tab === 'coverage'" class="signal-coverage-section">
     <div class="signal-detail-highlight"><strong>BTC 종합 근거 확보율 {{ data.regimeCoveragePercent }}%</strong><p>가격 추세·파생환경·거시경제·시장 구조·온체인의 확보율을 각각 20%씩 같은 비중으로 평균해요. 정확도·승률·상승 확률이 아니에요.</p><p v-if="formula" class="signal-detail-formula">{{ formula }}</p><p v-else>이 응답에는 다섯 영역의 당시 구성값이 모두 들어 있지 않아 세부 계산식을 표시하지 않아요.</p></div>
     <h3>영역별 확보 현황</h3>
     <details v-for="area in detail?.coverageAreas ?? []" :key="area.id" class="signal-coverage-area" :open="area.coveragePercent < 100">
      <summary><span>{{ area.label }}</span><strong>{{ area.coveragePercent }}% <small>· 비중 {{ area.weightPercent }}%</small></strong></summary>
      <p>{{ area.coveragePercent < 100 ? '아래 제외·미확인 항목 때문에 이 영역이 100%가 아니에요.' : '이 분석 시점의 해당 영역 자료는 모두 반영 가능했어요.' }}</p>
      <SignalExplanationItem v-for="item in missingItems(area)" :key="item.id" :item="item" />
      <details v-if="missingItems(area).length && includedItems(area).length"><summary>함께 반영된 자료 · {{ includedItems(area).length }}개</summary><SignalExplanationItem v-for="item in includedItems(area)" :key="item.id" :item="item" /></details>
      <template v-else><SignalExplanationItem v-for="item in includedItems(area)" :key="item.id" :item="item" /></template>
     </details>
     <p class="signal-detail-note">현재 값의 확보와 7일·30일 비교 이력이 충분한지는 별개예요. 아직 연결하지 않은 ETF·검색 관심도·실제 청산 데이터는 확보율 분모에 포함하지 않아요.</p>
    </section>
    <section v-else class="signal-score-section">
     <div class="signal-score-flow"><div><span>제한 전 소계</span><strong>{{ data.technicalSubtotal ?? '—' }}</strong></div><span aria-hidden="true">→</span><div><span>적용 상한</span><strong>{{ detail?.scoreCeiling ?? '—' }}</strong></div><span aria-hidden="true">→</span><div><span>최종 점수</span><strong>{{ data.score ?? '보류' }}</strong></div></div>
     <div class="signal-detail-highlight"><template v-if="data.score === null"><strong>최종 점수를 계산하지 않았어요</strong><p>보류는 0점이 아니에요. 기술 소계가 있어도 필수 자료 확인 전에는 최종 판단으로 사용하지 않아요.</p></template><template v-else-if="detail"><strong>{{ detail.scoreReduction ? `상한 적용으로 ${detail.scoreReduction}점 낮아졌어요` : '상한에 의한 실제 점수 감소는 없어요' }}</strong><p>최종 점수 = min(제한 전 {{ data.technicalSubtotal }}점, 적용 상한 {{ detail.scoreCeiling }}점). 제한마다 점수를 빼거나 중복 차감하지 않아요.</p><p v-if="detail.scoreReduction === 0">제한이 있어도 소계가 상한 이하면 점수가 더 낮아지지 않아요. ‘위험 경고’ 상태와 점수 감소 여부는 별개예요.</p></template><p v-else>당시 상한의 구조화된 기록이 없어 제한 문구를 아래에 그대로 보여드려요. 소계와 최종 점수만으로 개별 원인을 추정하지 않아요.</p></div>
     <h3>{{ data.score === null ? '판단 보류·제한의 실제 근거' : '적용 중인 점수 상한과 근거' }}</h3>
     <article v-for="limit in detail?.scoreLimits ?? []" :key="limit.id" class="signal-score-limit" :class="{binding:limit.binding}"><div class="signal-item-heading"><h4>{{ limit.label }}</h4><span>{{ limit.ceiling === null ? '판단 보류' : `최대 ${limit.ceiling}점` }}</span></div><p class="signal-limit-role">{{ limit.ceiling === null ? '점수를 제공하지 않는 조건' : limit.binding ? '최종 점수를 실제로 제한한 상한 · 같은 최저 상한은 함께 표시' : data.score === null ? '활성 조건이지만 최종 판단은 보류' : '활성 조건 · 최종 점수를 추가로 낮추지는 않음' }}</p><dl><div><dt>당시 관측</dt><dd>{{ limit.observed }}</dd></div><div><dt>판단 기준</dt><dd>{{ limit.criterion }}</dd></div></dl><p>{{ limit.detail }}</p></article>
     <p v-if="detail && !detail.scoreLimits.length">이 분석에는 활성화된 점수 제한이 없어요. 기본 상한은 100점이며, 높은 점수가 성공 확률을 뜻하지는 않아요.</p>
     <details :open="!detail"><summary>원래 점수 제한·보류 문구</summary><ul><li v-for="reason in data.limitations" :key="reason">{{ reason }}</li></ul><p v-if="!data.limitations.length">기록된 제한 사유 없음</p></details>
     <details><summary>제한 전 기술 점수 구성</summary><ul class="signal-raw-points"><li v-for="item in data.evidence" :key="item.id"><span>{{ item.label }}</span><strong>{{ item.points }} / {{ item.maximum }}</strong></li></ul><p>조건별 소계를 먼저 합산한 뒤 위 상한을 적용해요. 기술 점수와 세 가지 가격 규칙의 점수·상태는 별도 분석이에요.</p></details>
    </section>
    <footer class="signal-detail-footer"><p>새로고침 없이 같은 분석 응답에 담긴 당시 근거를 읽어요. 규칙 기반 연구용이며 매수·매도 권고가 아니에요.</p><details><summary>분석 식별자·해석 범위</summary><small>Signal {{ data.ruleVersion }}<br>종합 판단 {{ data.regimeSnapshotId }}<br>입력 {{ data.inputHash }}</small><p v-for="note in detail?.notes ?? []" :key="note">{{ note }}</p></details></footer>
   </div>
  </dialog>
 </Teleport>
</template>
<style>
html:has(.signal-explanation-dialog[open]){overflow:hidden}
.signal-explanation-dialog{box-sizing:border-box;width:min(700px,calc(100vw - 28px));max-width:none;max-height:calc(100dvh - 28px);padding:0;border:1px solid #527261;border-radius:16px;background:#10221a;color:#e4eee8;font-family:var(--font-ui);box-shadow:0 20px 80px #000a;overflow:auto;word-break:keep-all;overflow-wrap:anywhere}
.signal-explanation-dialog::backdrop{background:rgba(2,10,6,.78);backdrop-filter:blur(3px)}
.signal-explanation-dialog .signal-detail-header{position:sticky;top:0;z-index:2;background:#10221a}
.signal-detail-header{display:flex;justify-content:space-between;align-items:start;gap:16px;padding:23px 24px 8px}.signal-detail-header>div>span{font-size:11px;letter-spacing:.06em;color:#99c4ab}.signal-detail-header h2{font-size:23px;line-height:1.45;margin:7px 0 0}.signal-detail-header>button{width:38px;height:38px;flex-shrink:0;padding:0;font-size:28px;line-height:1;background:#172f23;color:#d5e9dc;border:1px solid #466a54;border-radius:9px}
.signal-detail-context{padding:0 24px;margin:2px 0 18px;color:#b6cdbf;font-size:12px;line-height:1.7}.signal-detail-tabs{display:flex;gap:7px;padding:0 24px 17px;border-bottom:1px solid #34503f}.signal-detail-tabs button{flex:1;padding:10px 6px;border:1px solid #3a5846;border-radius:8px;background:#0d1c15;color:#b6cfbf;font-size:13px;line-height:1.4}.signal-detail-tabs button[aria-pressed=true]{background:#244334;border-color:#88c9a4;color:#b8ffcf}
.signal-detail-body{padding:20px 24px 24px;font-size:13px;line-height:1.75}.signal-detail-body h3{font-size:16px;margin:24px 0 12px}.signal-detail-body p{margin:7px 0 12px;color:#c1d4c8}.signal-detail-warning{padding:12px 14px;border-left:3px solid #deb273;background:#30291c;color:#ecd7b8!important;border-radius:5px}.signal-detail-highlight{padding:15px 17px;border:1px solid #42604d;border-radius:10px;background:#172d21}.signal-detail-highlight>strong{font-size:16px;color:#e5f3ea}.signal-detail-highlight p:last-child{margin-bottom:0}.signal-detail-formula{font-variant-numeric:tabular-nums;color:#b5f3cc!important;font-weight:600}.signal-detail-item,.signal-score-limit{padding:15px 0;border-top:1px solid #2c4837}.signal-detail-item[data-status=CAUTION] .signal-item-heading>span,.signal-score-limit.binding .signal-item-heading>span{color:#edc283}.signal-detail-item[data-status=HIGH] .signal-item-heading>span{color:#ffb0aa}.signal-detail-item[data-status=EXCLUDED] .signal-item-heading>span,.signal-detail-item[data-status=UNAVAILABLE] .signal-item-heading>span{color:#edc283}.signal-item-heading{display:flex;align-items:start;justify-content:space-between;gap:12px}.signal-item-heading h4{font-size:14px;line-height:1.6;margin:0;color:#e2eee6}.signal-item-heading>span{font-size:12px;white-space:nowrap;color:#a7d8b9}.signal-detail-body dl{margin:10px 0;display:grid;gap:7px}.signal-detail-body dl>div{display:grid;grid-template-columns:62px minmax(0,1fr);gap:10px}.signal-detail-body dt{color:#9db6a7;font-size:12px}.signal-detail-body dd{margin:0;font-variant-numeric:tabular-nums}.signal-detail-item>small,.signal-detail-footer small{color:#9db6a7;font-size:11px;line-height:1.7}.signal-detail-body details{margin:12px 0;border:1px solid #314e3d;border-radius:9px;padding:12px 14px}.signal-detail-body summary{cursor:pointer;color:#a9e3bf;font-size:13px;line-height:1.7}.signal-coverage-area>summary>strong{float:right;font-variant-numeric:tabular-nums}.signal-coverage-area>summary small{font-weight:400;font-size:11px;color:#aec8b7}.signal-coverage-area>p{font-size:12px}.signal-score-flow{display:grid;grid-template-columns:1fr 16px 1fr 16px 1fr;align-items:center;gap:5px;margin:0 0 18px;text-align:center}.signal-score-flow>div{padding:12px 4px;border:1px solid #3b5947;border-radius:8px;background:#142c20}.signal-score-flow div>span{display:block;font-size:12px;color:#b0caba}.signal-score-flow strong{display:block;font-size:25px;line-height:1.5;color:#b5efca}.signal-score-flow>span{color:#87a292}.signal-limit-role{font-size:12px;color:#d7bf98!important}.signal-raw-points{list-style:none;padding:0}.signal-raw-points li{display:flex;justify-content:space-between;gap:15px;padding:6px 0}.signal-raw-points strong{white-space:nowrap}.signal-detail-note{font-size:12px;color:#a4bfae!important}.signal-detail-footer{margin-top:22px;padding-top:14px;border-top:1px solid #395743}.signal-detail-footer>p,.signal-detail-footer details p{font-size:12px}.signal-explanation-dialog button:focus-visible,.signal-explanation-dialog summary:focus-visible{outline:2px solid #a1f4c0;outline-offset:3px}
@media(max-width:480px){.signal-explanation-dialog{width:calc(100vw - 20px);max-height:calc(100dvh - 20px);border-radius:12px}.signal-detail-header{padding:19px 17px 8px;gap:8px}.signal-detail-header h2{font-size:20px}.signal-detail-context{padding:0 17px;font-size:11px}.signal-detail-tabs{padding:0 17px 14px}.signal-detail-body{padding:17px;font-size:13px}.signal-detail-highlight{padding:13px}.signal-coverage-area>summary>strong{float:none;display:block;margin-left:14px}.signal-detail-body details{padding:11px}.signal-detail-body dl>div{grid-template-columns:55px minmax(0,1fr);gap:7px}.signal-score-flow div>span{font-size:11px}.signal-score-flow strong{font-size:23px}}
</style>
