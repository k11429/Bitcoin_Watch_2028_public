<script setup lang="ts">
import type {DecisionEvidence} from '../backtestDiagnostics'
import {decisionTitle,number} from '../backtestDiagnostics'
import {backtestTime} from '../backtest'
defineProps<{evidence:DecisionEvidence|null;exit?:boolean;currency:string}>()
</script>
<template>
 <article class="decision">
  <h5>{{exit?(evidence?'왜 청산했나요?':'아직 청산하지 않았어요'):'왜 진입했나요?'}}</h5>
  <p>{{decisionTitle(evidence,exit)}}</p>
  <template v-if="evidence">
   <small>판단 마감 {{backtestTime(evidence.candleThrough)}}</small>
   <p v-if="evidence.rule==='timing'">진입 {{evidence.entryScore??'—'}}점 · 축소 {{evidence.exitScore??'—'}}점</p>
   <details v-if="evidence.reasons.length||evidence.metrics.length">
    <summary>당시 지표값과 계산 근거</summary>
    <dl v-if="evidence.metrics.length" class="metrics"><div v-for="m in evidence.metrics" :key="m.label"><dt>{{m.label}}</dt><dd>{{m.unit==='PRICE'?m.value.toLocaleString('ko-KR',{maximumSignificantDigits:8}):number(m.value)}} {{m.unit==='PRICE'?currency:m.unit==='MULTIPLE'?'배':m.unit==='COUNT'?'개':'점'}}</dd></div></dl>
    <ul class="reasons"><li v-for="(p,i) in evidence.reasons" :key="i"><strong>{{p.label}}</strong><span v-if="evidence.rule==='timing'"> · 진입 {{p.entryPoints??'—'}} / 축소 {{p.exitPoints??'—'}}</span><span v-else-if="p.entryPoints!==null"> · 기여 {{p.entryPoints>0?'+':''}}{{p.entryPoints}}점</span><p>{{p.detail}}</p></li></ul>
    <ul v-if="evidence.blockers.length"><li v-for="b in evidence.blockers" :key="b">{{b}}</li></ul>
   </details>
  </template>
  <p v-else>마지막 종가에서 예상 매도 비용을 뺀 평가손익이에요. 종료 거래의 승률에는 포함하지 않아요.</p>
 </article>
</template>
<style scoped>
.decision{min-width:0;padding:14px;background:rgba(255,255,255,.025);border-radius:10px}.decision h5{font-size:14px;margin:0 0 9px}.decision p{font-size:13px;line-height:1.7;margin:8px 0}.decision small{font-size:12px;color:#b6c9c0;opacity:1}.decision details{margin-top:12px;padding:12px;font-size:13px}.metrics{display:grid;gap:8px;margin:14px 0}.metrics>div{display:flex;justify-content:space-between;gap:12px;flex-wrap:wrap}.metrics dt{color:#b6c9c0}.metrics dd{margin:0;font-variant-numeric:tabular-nums}.reasons{padding-left:18px}.reasons li{margin-top:12px}.reasons p{color:#b6c9c0}.decision summary{line-height:1.6}
</style>
