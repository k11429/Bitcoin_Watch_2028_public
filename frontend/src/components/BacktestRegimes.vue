<script setup lang="ts">
import {computed,ref,useId,watch} from 'vue'
import type {BacktestReport} from '../backtest'
import {percent,backtestTime as timestamp,backtestStrategyTitle} from '../backtest'
import {number,pp} from '../backtestDiagnostics'
import {regimeStates,regimeLabel,sampleLabel} from '../backtestRegimes'
import type {RegimeState} from '../backtestRegimes'
const props=defineProps<{report:BacktestReport}>()
const titleId=useId(),selected=ref('timing'),limit=ref(10)
const analysis=computed(()=>props.report.regimeAnalysis)
const current=computed(()=>analysis.value?.strategies.find(s=>s.id===selected.value))
const title=computed(()=>backtestStrategyTitle(props.report.strategies.find(s=>s.id===selected.value)))
const segments=computed(()=>[...(analysis.value?.segments??[])].reverse())
const currency=computed(()=>props.report.request.provider==='UPBIT'?'KRW':'USDT')
const duration=computed(()=>({'4h':'60봉 = 10일 · 5봉 = 20시간','1d':'60봉 = 60일 · 5봉 = 5일','1w':'60봉 = 60주 · 5봉 = 5주'}[props.report.request.timeframe]))
function group(id:string,state:RegimeState){return analysis.value?.strategies.find(s=>s.id===id)?.groups.find(g=>g.state===state)}
function segmentContribution(id:string,start:number,end:number){const s=props.report.strategies.find(s=>s.id===id);return s?(s.equity[end]!.value-s.equity[start]!.value)*100:0}
watch(()=>props.report,()=>{selected.value='timing';limit.value=10})
</script>
<template>
 <details class="regime-backtest" :aria-labelledby="titleId">
  <summary :id="titleId">어떤 장세에서 수익과 손실이 났을까? <span>상승형 · 하락형 · 횡보·혼재</span></summary>
  <div v-if="!analysis" class="regime-body"><p>이전 결과에는 장세 분석이 없어요. 백테스트를 다시 실행하면 볼 수 있어요.</p></div>
  <div v-else class="regime-body">
   <p>직전 마감 가격과 평균선으로 나눈 <strong>가격 흐름별 비교</strong>예요. Funding·VIX·MVRV 등을 합친 ‘종합 BTC Regime’의 과거 재현은 아니에요.</p>
   <details class="regime-help"><summary>장세 기준과 수익 기여는 어떻게 읽나요?</summary>
    <ul><li><strong>상승형</strong>: 직전 종가가 60봉 평균선 위이고, 평균선도 5봉 전보다 올라 있어요.</li><li><strong>하락형</strong>: 직전 종가가 60봉 평균선 아래이고, 평균선도 5봉 전보다 내려 있어요.</li><li><strong>횡보·혼재</strong>: 두 방향이 다르거나 같은 값이에요. 변동성이 작거나 박스권이라는 뜻은 아니에요.</li><li><strong>분류 보류</strong>: 계산에 필요한 65봉이 부족해요. 횡보로 대신 표시하지 않아요.</li></ul>
    <p>{{report.request.timeframe}} 기준 {{duration}}예요. 다음 봉이 시작되기 전에 알 수 있던 자료만 사용하며, 수익 결과로 장세를 정하지 않아요.</p>
    <p><strong>전체 수익 기여(%p)</strong>는 그 장세 동안 기존 비용 차감 평가액이 시작 자금 대비 얼마나 늘거나 줄었는지예요. 모든 장세의 기여를 더하면 기존 전체 수익률과 같아요. 예를 들어 상승형 +12%p, 하락형 −5%p, 횡보·혼재 +1%p라면 전체 +8%예요. 설명용 예시예요.</p>
    <p>장세마다 새로 투자한 독립 수익률이 아니에요. 한 거래가 여러 장세를 지나면 실제 평가액 변화도 각각 나눠요. 최초 진입 비용과 마지막 보유분의 예상 청산 비용을 포함하며, 장세 경계에서 강제로 사고팔지 않아요.</p>
   </details>
   <div class="backtest-scroll" tabindex="0" aria-label="장세별 전체 수익 기여 비교">
    <table class="backtest-table"><caption>전체 수익 기여 · 초기 자금 기준 %p · {{report.strategies.length}}가지 방식에 같은 장세 적용</caption>
     <thead><tr><th scope="col">가격 흐름</th><th scope="col">관측 범위</th><th v-for="s in report.strategies" :key="s.id" scope="col">{{backtestStrategyTitle(s)}}</th></tr></thead>
     <tbody><tr v-for="state in regimeStates" :key="state"><th scope="row">{{regimeLabel(state)}}</th><td>{{number(group('hold',state)?.bars??0)}}봉<small>{{number(group('hold',state)?.episodes??0)}}개 연속 구간</small></td><td v-for="s in report.strategies" :key="s.id"><template v-if="group(s.id,state)?.bars">{{pp(group(s.id,state)!.contributionPp)}}<small>보유 {{percent(100*group(s.id,state)!.heldBars/group(s.id,state)!.bars)}}</small></template><template v-else>—<small>해당 장세 없음</small></template></td></tr></tbody>
     <tfoot><tr><th scope="row">합계</th><td>{{number(report.evaluatedBars)}}봉</td><td v-for="s in report.strategies" :key="s.id">{{pp(s.returnPercent)}}</td></tr></tfoot>
    </table>
   </div>
   <p>합계는 위 백테스트의 전체 수익률과 같아요. 보유 비율은 해당 장세의 봉 중 매매 물량을 보유한 비율이며, 현금 대기도 관측 범위에 포함해요. 반올림으로 화면 합계가 조금 다를 수 있어요.</p>
   <details class="entry-cohorts"><summary>진입 당시 장세별 거래 · 기간별 기여와 다른 집계</summary>
    <p>거래 전체를 <strong>진입 당시 장세</strong>로 묶은 표예요. 청산까지 장세가 달라질 수 있으므로 위의 기간별 수익 기여와 같은 뜻은 아니에요. 평가 중 거래는 승률에서 제외해요.</p>
    <div class="regime-buttons" role="group" aria-label="장세별 거래 규칙 선택"><button v-for="s in report.strategies" :key="s.id" type="button" :aria-pressed="selected===s.id" @click="selected=s.id">{{backtestStrategyTitle(s)}}</button></div>
    <div class="backtest-scroll" tabindex="0" aria-label="진입 당시 장세별 종료 거래"><table class="backtest-table"><caption>{{title}} · 진입 장세별 거래 결과</caption><thead><tr><th scope="col">진입 장세</th><th scope="col">종료 / 진입</th><th scope="col">종료 거래 결과</th><th scope="col">과거 승률</th></tr></thead><tbody><tr v-for="g in current?.groups" :key="g.state"><th scope="row">{{regimeLabel(g.state)}}</th><td>{{g.completedTrades}} / {{g.entries}}<small>평가 중 {{g.openTrades}}건</small></td><td>{{g.wins}}승 {{g.losses}}패 {{g.breakevens}}보합<small>{{selected==='hold'?'매도 없이 보유하는 비교 기준':sampleLabel(g.assessment)}}</small></td><td>{{selected==='hold'?'해당 없음':g.winRate===null?'—':percent(g.winRate)}}</td></tr></tbody></table></div>
    <p>봉 수와 연속 구간 수는 독립 거래 표본 수가 아니에요. 종료 30건 미만은 표본 부족이며, 30건 이상도 다음 거래의 성공 확률이나 수익성 검증 완료를 뜻하지 않아요.</p>
   </details>
   <details class="regime-periods"><summary>장세 구간과 분류 근거 · {{segments.length}}개 구간</summary>
    <p>최근 구간부터 보여줘요. 근거는 각 구간이 시작될 때의 마감 자료예요. 구간 수익 기여도 초기 자금 기준이며, 해당 구간에 새로 진입한 수익률은 아니에요.</p>
    <details v-for="s in segments.slice(0,limit)" :key="s.startIndex" class="regime-period"><summary>{{regimeLabel(s.state)}} · {{s.endIndex-s.startIndex}}봉 <span>{{timestamp(s.from)}} → {{timestamp(s.through)}}</span></summary>
     <p>분류 근거 시각 {{timestamp(s.evidence.asOf)}}</p>
     <dl v-if="s.evidence.price!==null" class="regime-evidence"><div><dt>직전 마감 가격</dt><dd>{{number(s.evidence.price)}} {{currency}}</dd></div><div><dt>당시 MA60</dt><dd>{{number(s.evidence.ma60!)}} {{currency}}</dd></div><div><dt>5봉 전 MA60</dt><dd>{{number(s.evidence.previousMa60!)}} {{currency}}</dd></div></dl><p v-else>65봉이 확보되지 않아 분류를 보류했어요.</p>
     <ul><li v-for="rule in report.strategies" :key="rule.id">{{backtestStrategyTitle(rule)}} · 전체 수익 기여 {{pp(segmentContribution(rule.id,s.startIndex,s.endIndex))}}</li></ul>
    </details>
    <button v-if="segments.length>limit" type="button" @click="limit+=10">이전 구간 10개 더 보기 · {{limit}} / {{segments.length}}</button>
   </details>
   <p class="regime-limit">가격 기준을 고정한 과거 분해예요. 장세 분류 자체의 유효성·비용 변경·미사용 기간·미래 성과를 검증 완료한 것은 아니에요.</p>
  </div>
 </details>
</template>
<style scoped>
.regime-body{grid-template-columns:minmax(0,1fr)}.regime-body>details{min-width:0}.regime-body .backtest-scroll{max-width:100%}
.regime-backtest{min-width:0}.regime-backtest>summary{font-size:16px;line-height:1.8}.regime-backtest>summary>span{font-size:12px;font-weight:400;color:#b6c9c0;margin-left:8px}.regime-body{display:grid;gap:16px;margin-top:16px;min-width:0}.regime-body p,.regime-body li{font-size:13px;line-height:1.8;color:#b6c9c0}.regime-body p{margin:0}.regime-body strong{color:#edf7f1}.regime-help p+p{margin-top:12px}.regime-help summary,.entry-cohorts>summary,.regime-periods>summary{font-size:14px;line-height:1.8}.entry-cohorts>p,.regime-periods>p,.regime-period>p{margin:12px 0}.regime-buttons{display:flex;flex-wrap:wrap;gap:8px;margin:14px 0}.regime-buttons button{font-size:13px}.regime-buttons button[aria-pressed=true]{color:#effff6;border-color:#83f7bc;background:rgba(131,247,188,.12)}.regime-period{margin:10px 0;min-width:0}.regime-period summary{font-size:13px;line-height:1.8}.regime-period summary>span{display:block;font-size:12px;color:#b6c9c0;font-weight:400}.regime-evidence{display:grid;grid-template-columns:repeat(3,minmax(0,1fr));gap:12px;font-size:13px;line-height:1.8}.regime-evidence dt{color:#b6c9c0}.regime-evidence dd{margin:4px 0;overflow-wrap:anywhere}.regime-limit{border-top:1px solid var(--line);padding-top:12px}.regime-backtest button:focus-visible,.regime-backtest summary:focus-visible{outline:2px solid #83f7bc;outline-offset:3px}.backtest-table{font-variant-numeric:tabular-nums}.backtest-table tfoot{border-top:1px solid var(--line)}@media(max-width:700px){.regime-backtest>summary>span{display:block;margin:0}.regime-evidence{grid-template-columns:1fr}.regime-period{padding:12px}}
</style>
