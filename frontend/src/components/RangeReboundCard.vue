<script setup lang="ts">
import {computed} from 'vue'
import {rangeTitles,rangeHelp,rangeNumber,type RangePeriod,type RangeState} from '../rangeRebound'
import HelpHint from './HelpHint.vue'
import {backtestTime} from '../backtest'
const props=defineProps<{period?:RangePeriod;usable:boolean;state:RangeState;heldReasons:string[];pending:boolean;label:string;currency:string;canAsk?:boolean}>()
const emit=defineEmits<{ask:[]}>()
const current=computed(()=>props.usable?props.period:null)
const reasons=computed(()=>current.value?.blockers??(props.heldReasons.length?props.heldReasons:['최신 마감 자료를 확인한 뒤 횡보장 반등 조건을 표시해요.']))
const metrics=computed(()=>current.value?.metrics)
const priceRows=[['price','현재 마감'],['center','고정 중심선'],['lower','밴드 하단'],['upper','밴드 상단'],['invalidation','무효화 참고선']] as const
</script>
<template>
 <article class="range-card" aria-labelledby="range-rule-title">
  <header><span class="range-tag">박스·회복 분석</span><h3 id="range-rule-title">횡보장 반등 규칙</h3><p>박스 하단을 이탈한 뒤 회복했는가?</p></header>
  <button class="range-ai-link" type="button" :disabled="!canAsk" aria-haspopup="dialog" @click="emit('ask')">✦ 횡보장 반등 규칙 질문</button>
  <div class="range-main-state" :data-state="state"><span>{{label}} 횡보장 반등 · 조건 기반 판단</span><h4>{{pending?'새 규칙 서버 적용 대기':rangeTitles[state]}}</h4></div>
  <p v-if="pending" class="range-notice">현재 서버 응답에 횡보장 반등 자료가 없어요. 서버에 새 규칙이 적용되면 독립 상태와 근거를 표시해요.</p>
  <section class="range-reasons"><h4>{{reasons.length?'지금 확인할 조건':'하단 회복·거리 조건 충족'}}</h4><ul v-if="reasons.length"><li v-for="reason in reasons" :key="reason">{{reason}}</li></ul><p v-else>첫 연구 기준의 진입 후보예요. 평균 회복이나 실제 수익을 보장하지 않아요.</p></section>
  <dl v-if="metrics" class="range-prices"><div v-for="[key,labelText] in priceRows" :key="key"><dt>{{labelText}}</dt><dd>{{rangeNumber(metrics[key])}} <small>{{currency}}</small></dd></div><div><dt><HelpHint label="중심선 여유 / 무효화 거리" :text="rangeHelp['room-risk']!" small-text /></dt><dd>{{rangeNumber(metrics.roomRiskRatio)}}배</dd></div></dl>
  <p class="range-explanation">t−2에서 끝나는 60봉으로 기준선을 고정하고 이탈·회복 두 봉을 따로 확인해요. 최소 연속 마감봉은 62개이며, MA200·상위 기간은 이 규칙의 필수 입력이 아니에요.</p>
  <p class="range-time">기준 마감 {{backtestTime(current?.candleThrough)}}<br>응답 시각 {{backtestTime(period?.asOf)}}</p>
  <details class="range-details" :open="usable"><summary>박스·반등 조건과 실패 근거</summary>
   <dl v-if="current" class="range-checks"><div v-for="check in current.checks" :key="check.id"><dt><HelpHint :label="check.label" :text="rangeHelp[check.id]??check.detail" small-text /><b :class="{passed:check.passed}">{{check.passed?'충족':'미충족'}}</b></dt><dd>{{check.detail}}</dd></div></dl><p v-else>자료가 확보되면 각 조건의 실제 값과 기준을 함께 표시해요.</p>
   <p v-if="metrics">정규화 기울기 {{rangeNumber(metrics.normalizedSlope)}} · 방향 효율 {{rangeNumber(metrics.efficiencyRatio)}} · 왕복 {{metrics.rangeCrossings}}회 · 박스 폭 {{rangeNumber(metrics.boxWidthAtr)}} ATR</p>
   <ul><li v-for="note in current?.notes??[]" :key="note">{{note}}</li></ul>
  </details>
  <details class="range-details"><summary>연구 기준·가상 진입과 종료</summary><p>추세 점수 40~59나 ‘횡보·방향 혼재’를 박스권으로 대신 판단하지 않아요. 평균 기울기·방향 효율·왕복·폭 네 조건을 모두 만족해야 해요. 별도 점수와 세 규칙의 합산·다수결은 없어요.</p><p>매수 검토 마감 후 다음 봉 시가에 가상 진입하고, 그 신호의 중심선과 무효화선을 고정해요. 마감 종가의 무효화선 이탈 → 중심선 도달 → 박스 조건 소멸 → 보유 10봉 순서로 종료를 확인하고 다음 시가에 청산해요.</p><p>봉 안의 손절 주문을 가정하지 않아요. 갭과 비용 때문에 참고선보다 손실이 커질 수 있으며, 미사용 기간과 미래 성과 검증 전의 첫 연구 가설이에요.</p><small v-if="period">규칙 {{period.ruleVersion}} · 입력 기록 {{period.inputHash.slice(0,12)}}</small></details>
 </article>
</template>
<style scoped>
.range-card{min-width:0;padding:24px;border:1px solid var(--line);border-top:3px solid #c5a0f3;border-radius:14px;background:rgba(255,255,255,.025);word-break:keep-all;overflow-wrap:anywhere}.range-card header{padding-bottom:18px;border-bottom:1px solid var(--line)}.range-tag{display:inline-block;font-size:12px;color:#c5a0f3;border:1px solid #70568e;border-radius:6px;padding:3px 8px}.range-card h3{font-size:25px;margin:10px 0 5px}.range-card header p{margin:0;color:var(--muted);font-size:14px}.range-ai-link{margin-top:14px;padding:6px 10px;font-size:12px;color:#d5b8fa;background:transparent;border-color:var(--line);border-radius:7px}.range-ai-link:disabled{opacity:.45}.range-main-state{margin:22px 0 18px}.range-main-state>span{font-size:13px;color:var(--muted)}.range-main-state h4{font-size:24px;margin:8px 0;line-height:1.4;color:#d5b8fa}.range-main-state[data-state=HELD] h4{color:var(--muted)}.range-main-state[data-state=RANGE_BREAK] h4{color:#f1b498}.range-reasons{padding:16px;border:1px solid var(--line);border-radius:10px;background:rgba(0,0,0,.13);margin:18px 0}.range-reasons h4{font-size:14px;margin:0 0 8px}.range-reasons ul{padding-left:18px;font-size:13px;margin:0}.range-reasons li+li{margin-top:7px}.range-card p{line-height:1.75}.range-prices{font-size:13px}.range-prices>div{display:flex;flex-wrap:wrap;justify-content:space-between;gap:6px;padding:9px 0;border-bottom:1px solid var(--line)}.range-prices dt{color:var(--muted)}.range-prices dd{margin:0;font-variant-numeric:tabular-nums}.range-prices small{font-size:11px}.range-explanation,.range-notice,.range-reasons p{font-size:13px;color:var(--muted)}.range-time{font-size:12px;color:var(--muted);padding-top:14px;border-top:1px solid var(--line);margin:20px 0 14px}.range-details{font-size:13px;margin-top:12px}.range-details summary{color:#d5b8fa}.range-details p,.range-details li,.range-checks dd{color:var(--muted);line-height:1.75}.range-checks{margin:14px 0}.range-checks>div{padding:12px 0;border-top:1px solid var(--line)}.range-checks dt{display:flex;align-items:start;justify-content:space-between;gap:8px}.range-checks b{white-space:nowrap;font-size:12px;color:#e7bb7d}.range-checks b.passed{color:#a7dabf}.range-checks dd{margin:6px 0 0}.range-details small{color:var(--muted);font-size:11px}@media(max-width:820px){.range-card{padding:20px}}@media(max-width:480px){.range-card{padding:17px}.range-card h3{font-size:23px}.range-main-state h4{font-size:23px}}
</style>
