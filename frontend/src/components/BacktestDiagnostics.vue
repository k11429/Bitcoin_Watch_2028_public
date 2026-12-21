<script setup lang="ts">
import {computed,ref,useId,watch} from 'vue'
import type {BacktestReport} from '../backtest'
import {percent,backtestTime as timestamp,backtestStrategyTitle} from '../backtest'
import {number,pp,holdingTime,decisionTitle} from '../backtestDiagnostics'
import BacktestDecision from './BacktestDecision.vue'
const props=defineProps<{report:BacktestReport}>()
const selected=ref('timing'),tradeLimit=ref(10),cashLimit=ref(10),titleId=useId()
const strategy=computed(()=>props.report.strategies.find(s=>s.id===selected.value)??props.report.strategies[0])
const holdReturn=computed(()=>props.report.strategies.find(s=>s.id==='hold')?.returnPercent)
const currency=computed(()=>props.report.request.provider==='UPBIT'?'KRW':'USDT')
const trades=computed(()=>strategy.value?.trades.map((trade,index)=>({trade,index})).reverse()??[])
const cash=computed(()=>[...(strategy.value?.analysis?.cashIntervals??[])].reverse())
watch([()=>props.report,selected],()=>{tradeLimit.value=10;cashLimit.value=10})
</script>
<template>
 <details class="diagnostics" :aria-labelledby="titleId">
  <summary :id="titleId">수익과 손실이 발생한 이유 <span>비용 · 거래 근거 · 현금 대기</span></summary>
  <div class="diagnostic-body">
   <p class="intro">같은 진입·청산 시점을 기준으로 가격 변화와 비용 영향을 나눠 봐요. 거래를 펼치면 그때의 판단 근거를 확인할 수 있어요.</p>
   <div class="backtest-scroll" tabindex="0" aria-label="규칙별 비용 전후 수익 비교">
    <table class="backtest-table">
     <caption>동일 거래 시점의 비용 전후 누적 수익률</caption>
     <thead><tr><th scope="col">규칙</th><th scope="col">비용 전</th><th scope="col">체결 차이 영향</th><th scope="col">수수료 영향</th><th scope="col">비용 차감 후</th><th scope="col">단순 보유와 차이</th></tr></thead>
     <tbody><tr v-for="s in report.strategies" :key="s.id"><th scope="row">{{backtestStrategyTitle(s)}}</th><template v-if="s.analysis"><td>{{percent(s.analysis.grossReturnPercent)}}</td><td>−{{number(Math.max(0,s.analysis.slippageImpactPp))}}%p</td><td>−{{number(Math.max(0,s.analysis.feeImpactPp))}}%p</td></template><td v-else colspan="3">이전 결과 · 다시 실행하면 확인 가능</td><td>{{percent(s.returnPercent)}}</td><td>{{holdReturn===undefined?'—':s.id==='hold'?'비교 기준':pp(s.returnPercent-holdReturn)}}</td></tr></tbody>
    </table>
   </div>
   <details class="calculation-help"><summary>비용 영향과 %p는 어떻게 읽나요?</summary><p>비용 전 수익률에서 체결 차이와 수수료 영향을 차례로 빼면 비용 차감 후 수익률이 돼요. %p는 두 수익률의 차이예요.</p><p>예를 들어 비용 전 12%, 체결 차이 영향 1%p, 수수료 영향 2%p이면 비용 차감 후 9%예요. 이 숫자는 설명용 예시예요.</p><p>실제로 선택한 거래 시점을 고정해서 계산해요. 비용을 0으로 바꿔 매수·매도 판단부터 다시 실행한 결과와는 다를 수 있어요. 익절 조건은 비용에 따라 달라질 수 있기 때문이에요. 거래별 수익률은 복리로 연결하므로 단순히 더하지 않아요.</p></details>
   <p class="intro">숫자는 소수 둘째 자리로 반올림해, 화면에서 더한 값과 합계가 조금 다를 수 있어요.</p>
   <div class="rule-buttons" role="group" aria-label="손익 상세 규칙 선택"><button v-for="s in report.strategies" :key="s.id" type="button" :aria-pressed="selected===s.id" @click="selected=s.id">{{backtestStrategyTitle(s)}}</button></div>
   <template v-if="strategy">
    <p v-if="!strategy.analysis" class="intro">이전 버전의 결과에는 거래 근거가 저장되지 않았어요. 백테스트를 다시 실행하면 상세 내용을 볼 수 있어요.</p>
    <template v-else>
     <div class="detail-heading"><h3>{{backtestStrategyTitle(strategy)}} · 거래별 살펴보기</h3><span>종료 {{strategy.completedTrades}}건 · 평가 중 {{strategy.openPosition?1:0}}건</span></div>
     <p class="intro">‘전체 수익 기여’는 각 거래가 시작 자금 대비 수익률을 얼마나 바꿨는지예요. 평가 중 거래까지 합치면 위의 전체 수익률과 같아요.</p>
     <p v-if="!trades.length" class="empty">해당 기간에는 진입 조건을 충족한 모의 거래가 없어요.</p>
     <div class="trade-list">
      <details v-for="{trade:t,index} in trades.slice(0,tradeLimit)" :key="selected+':'+index" class="trade-item">
       <summary><span>{{index+1}}번째 진입 · {{timestamp(t.entryAt)}}</span><span>{{t.closed?'종료':'보유 평가'}} · {{percent(t.netReturnPercent)}}</span></summary>
       <template v-if="t.analysis">
        <p class="trade-reason">{{decisionTitle(t.analysis.exit,true)}}</p>
        <p v-if="t.analysis.range" class="range-fixed">진입 신호에서 고정한 중심선 {{t.analysis.range.target.toLocaleString('ko-KR',{maximumSignificantDigits:8})}} {{currency}} · 무효화선 {{t.analysis.range.stop.toLocaleString('ko-KR',{maximumSignificantDigits:8})}} {{currency}}<br>보유 {{t.analysis.range.holdingBars}}봉 / 시간 종료 {{t.analysis.range.maxHoldingBars}}봉 · {{t.closed?'청산 조건 '+t.exitReason:'다음 체결 없이 보유 평가'}}<br>마감 확인 후 다음 시가 청산이므로 무효화선 가격의 체결을 보장하지 않아요.</p>
        <div class="trade-facts"><div><span>보유 기간</span><strong>{{holdingTime(t.analysis.holdingSeconds)}}</strong></div><div><span>비용 전 손익</span><strong>{{percent(t.analysis.grossReturnPercent)}}</strong></div><div><span>비용 영향</span><strong>−{{number(Math.max(0,t.analysis.costImpactPp))}}%p</strong></div><div><span>전체 수익 기여</span><strong>{{pp(t.analysis.contributionPp)}}</strong></div></div>
        <dl class="execution"><div><dt>모의 진입가</dt><dd>{{number(t.entryPrice)}} {{currency}}<small>기준 시가 {{number(t.analysis.rawEntryPrice)}} {{currency}}</small></dd></div><div><dt>{{t.closed?'모의 청산가':'종료 평가 종가'}}</dt><dd>{{number(t.closed?t.exitPrice!:t.analysis.rawEndPrice)}} {{currency}}<small>{{timestamp(t.analysis.valuedAt)}}</small></dd></div></dl>
        <p class="intro">체결 차이 영향 −{{number(Math.max(0,t.analysis.slippageImpactPp))}}%p · 수수료 영향 −{{number(Math.max(0,t.analysis.feeImpactPp))}}%p{{t.closed?'':' · 평가손익에는 예상 매도 비용 포함'}}</p>
        <p v-if="t.exitReason==='PROFIT_REVIEW'&&t.netReturnPercent<0" class="gap-note">익절 조건은 신호 당시 충족됐지만 다음 봉의 체결 가격이 불리해 손실로 끝났어요.</p>
        <div class="decisions"><BacktestDecision :evidence="t.analysis.entry" :currency="currency"/><BacktestDecision :evidence="t.analysis.exit" :currency="currency" exit/></div>
       </template>
      </details>
     </div>
     <button v-if="trades.length>tradeLimit" type="button" @click="tradeLimit+=10">이전 거래 10건 더 보기 · {{tradeLimit}} / {{trades.length}}</button>
     <details class="cash-details"><summary>현금으로 기다리는 동안 · {{cash.length}}구간</summary><p>진입 전 또는 청산 후부터 다음 진입·평가 종료까지의 가격 변화예요. 상승은 놓친 상승 구간, 하락은 보유하지 않아 피한 하락 구간으로 읽을 수 있어요. 비용 전 가격 비교이며 구간별 비율을 합쳐 전략 손익으로 해석하지 않아요.</p><p v-if="!cash.length">평가 기간 내내 보유해 현금 대기 구간이 없어요.</p><div v-for="c in cash.slice(0,cashLimit)" :key="c.from" class="cash-row"><div><strong>{{c.priceChangePercent>0?'대기 중 가격 상승':c.priceChangePercent<0?'대기 중 가격 하락':'대기 중 가격 보합'}} · {{percent(c.priceChangePercent)}}</strong><small>{{timestamp(c.from)}} → {{timestamp(c.through)}}</small></div><div>{{number(c.fromPrice)}} → {{number(c.throughPrice)}} {{currency}}<small>{{c.ending==='ENTRY'?'다음 진입까지':'평가 종료까지'}}</small></div></div><button v-if="cash.length>cashLimit" type="button" @click="cashLimit+=10">이전 대기 구간 10개 더 보기</button></details>
    </template>
   </template>
  </div>
 </details>
</template>
<style scoped>
.range-fixed{font-size:13px;color:#d5b8fa;line-height:1.8;padding:12px;border:1px solid #5e477d;border-radius:8px}
.diagnostics{min-width:0}.diagnostics>summary{font-size:16px;line-height:1.7}.diagnostics>summary>span{font-size:12px;color:#b6c9c0;font-weight:400;margin-left:10px}.diagnostic-body{display:grid;gap:18px;margin-top:16px;min-width:0}.intro,.calculation-help p,.cash-details p{font-size:13px;line-height:1.7;color:#b6c9c0;margin:0}.calculation-help p+p{margin-top:10px}.calculation-help summary{font-size:13px}.calculation-help summary+p{margin-top:12px}.rule-buttons{display:flex;flex-wrap:wrap;gap:8px}.rule-buttons button{font-size:13px}.rule-buttons button[aria-pressed=true]{color:#effff6;border-color:#83f7bc;background:rgba(131,247,188,.12)}.detail-heading{display:flex;justify-content:space-between;gap:12px;flex-wrap:wrap;align-items:center}.detail-heading h3{font-size:16px;margin:0}.detail-heading>span{font-size:12px;color:#b6c9c0}.trade-list{display:grid;gap:10px}.trade-item{min-width:0}.trade-item>summary{font-size:13px;line-height:1.8}.trade-item>summary>span+span{float:right;color:#e8f5ed}.trade-item[open]>summary{padding-bottom:12px;border-bottom:1px solid var(--line)}.trade-reason{font-size:14px;line-height:1.7}.trade-facts{display:grid;grid-template-columns:repeat(4,minmax(0,1fr));gap:12px;padding:14px 0}.trade-facts span{display:block;font-size:12px;color:#b6c9c0;margin-bottom:8px}.trade-facts strong{font-size:18px;font-variant-numeric:tabular-nums}.execution{display:grid;grid-template-columns:1fr 1fr;gap:16px;font-size:13px;line-height:1.7}.execution dt{color:#b6c9c0}.execution dd{margin:5px 0}.execution small{font-size:12px}.decisions{display:grid;grid-template-columns:1fr 1fr;gap:12px;margin-top:16px}.gap-note{background:rgba(231,187,125,.09);padding:12px;border-radius:8px;font-size:13px;color:#e7bb7d}.cash-details{font-size:13px}.cash-details>p{margin:12px 0}.cash-row{display:flex;justify-content:space-between;gap:16px;padding:16px 0;border-top:1px solid var(--line);line-height:1.7}.cash-row small{color:#b6c9c0;font-size:12px}.empty{font-size:14px;color:#b6c9c0}.backtest-table{font-variant-numeric:tabular-nums}.diagnostics button:focus-visible,.diagnostics summary:focus-visible{outline:2px solid #83f7bc;outline-offset:3px}@media(max-width:700px){.decisions{grid-template-columns:1fr}.trade-facts{grid-template-columns:1fr 1fr}.trade-item>summary>span+span{float:none;display:block}.cash-row{flex-direction:column;gap:6px}.execution{grid-template-columns:1fr}.diagnostics>summary>span{display:block;margin-left:0}.diagnostics .trade-item{padding:12px}}
</style>
