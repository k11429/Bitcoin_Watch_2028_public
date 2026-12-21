<script setup lang="ts">
import {computed,onBeforeUnmount,ref} from 'vue'
import BacktestMethodHelp from './BacktestMethodHelp.vue'
import BacktestDiagnostics from './BacktestDiagnostics.vue'
import BacktestRegimes from './BacktestRegimes.vue'
import {parseBacktestJob,percent,curvePoints,backtestTime as timestamp,backtestStrategyTitle,backtestStrategyColor,isAltBacktest,historyStatusLabel} from '../backtest'
import type {BacktestRequest,BacktestReport,BacktestJob} from '../backtest'
import type {WatchMarket} from '../researchWorkspace'
const props=defineProps<{provider:'UPBIT'|'BINANCE_SPOT';market?:WatchMarket;accountId?:number}>()
const emit=defineEmits<{expired:[]}>()
const today=new Date().toISOString().slice(0,10)
const timeframe=ref('1d'),from=ref('2022-01-01'),through=ref(today),fee=ref('0.05'),slippage=ref('0.02')
const busy=ref(false),error=ref(''),result=ref<BacktestReport|null>(null)
const job=ref<BacktestJob|null>(null)
const symbol=computed(()=>props.market?.symbol??(props.provider==='UPBIT'?'KRW-BTC':'BTCUSDT'))
const asset=computed(()=>props.market?.asset??'BTC')
const isAlt=computed(()=>isAltBacktest({provider:props.provider,symbol:symbol.value}))
const history=computed(()=>job.value?.history)
const phase=computed(()=>job.value?.status==='COLLECTING'?'장기 이력 수집 중':busy.value&&!job.value&&isAlt.value?'장기 이력 준비 중':busy.value?'과거 조건 계산 중':job.value?.status==='FAILED'?'작업을 완료하지 못했어요':'과거 비교 결과')
const methodHelp=ref<InstanceType<typeof BacktestMethodHelp>|null>(null)
let disposed=false,controller:AbortController|null=null,poll:ReturnType<typeof setTimeout>|undefined
const limits=computed(()=>{const values=result.value?.strategies.flatMap(s=>s.equity.map(p=>p.value))??[1];return {min:Math.min(1,...values),max:Math.max(1.01,...values)}})
async function json(path:string,init:RequestInit={}){
 if(disposed)throw new Error('다른 분석 화면으로 이동했어요.')
 controller=new AbortController()
 const timeout=setTimeout(()=>controller?.abort(),20000)
 try{
  const headers=new Headers(init.headers)
  if(isAlt.value){if(!props.accountId)throw new Error('관심종목 백테스트에는 현재 계정 확인이 필요해요.');headers.set('X-Watchlist-Account',String(props.accountId))}
  const response=await fetch(path,{...init,headers,cache:'no-store',signal:controller.signal})
  if(disposed)throw new Error('다른 분석 화면으로 이동했어요.')
  if([401,403,409,412].includes(response.status)){emit('expired');throw new Error('로그인을 다시 확인해 주세요.')}
  if(response.status===429)throw new Error('다른 과거 비교가 진행 중이에요. 완료 후 다시 실행해 주세요.')
  if(response.status===404)throw new Error('작업이 만료됐거나 현재 관심목록에서 이 종목을 확인하지 못했어요. 다시 확인해 주세요.')
  if(response.status===400){const problem=await response.json().catch(()=>null);const message=problem?.detail??problem?.message;throw new Error(typeof message==='string'&&message.length<=500?message:'분석 기간·종목과 장기 이력 수집 한도를 확인해 주세요.')}
  if(!response.ok)throw new Error('과거 비교 요청을 완료하지 못했어요. 기간과 연결을 확인해 주세요.')
  return await response.json()
 }finally{clearTimeout(timeout)}
}
function failed(e:unknown){if(!disposed){error.value=e instanceof Error?e.message:'과거 비교를 확인하지 못했어요.';busy.value=false}}
function accept(value:unknown,request:BacktestRequest){
 if(disposed)return
 const next=parseBacktestJob(value,request,props.accountId)
 job.value=next
 if(next.status==='COMPLETED'){result.value=next.result;busy.value=false}
 else if(next.status==='FAILED'){error.value=next.error??'과거 비교를 완료하지 못했어요.';busy.value=false}
 else poll=setTimeout(()=>{void json('/api/v1/market/backtests/'+next.id).then(v=>accept(v,request)).catch(failed)},2000)
}
async function resume(){if(busy.value||disposed||!job.value)return;busy.value=true;error.value='';try{accept(await json('/api/v1/market/backtests/'+job.value.id),job.value.request)}catch(e){failed(e)}}
async function run(){
 if(busy.value||disposed)return
 busy.value=true;error.value='';result.value=null;job.value=null
 try{
  if(!/^\d+(\.\d{1,4})?$/.test(fee.value)||!/^\d+(\.\d{1,4})?$/.test(slippage.value))throw new Error('비용은 0~1 사이의 숫자로 입력해 주세요.')
  const request:BacktestRequest={provider:props.provider,symbol:symbol.value,timeframe:timeframe.value,from:from.value,through:through.value,feePercent:Number(fee.value),slippagePercent:Number(slippage.value)}
  if(request.feePercent>1||request.slippagePercent>1||!from.value||!through.value||from.value>through.value||through.value>today)throw new Error('과거 기간과 편도 비용 0~1%를 확인해 주세요.')
  const token=await json('/api/v1/auth/csrf')
  if(typeof token.headerName!=='string'||typeof token.token!=='string')throw new Error('보안 토큰을 확인하지 못했어요.')
  accept(await json('/api/v1/market/backtests',{method:'POST',headers:{'Content-Type':'application/json',[token.headerName]:token.token},body:JSON.stringify(request)}),request)
 }catch(e){failed(e)}
}
function download(){
 if(!result.value)return
 const url=URL.createObjectURL(new Blob([JSON.stringify(result.value,null,2)],{type:'application/json'}))
 const a=document.createElement('a');a.href=url;a.download=result.value.request.provider+'-'+result.value.request.symbol+'-backtest-'+result.value.inputHash.slice(0,12)+'.json';a.click();setTimeout(()=>URL.revokeObjectURL(url),1000)
}
onBeforeUnmount(()=>{disposed=true;controller?.abort();if(poll)clearTimeout(poll)})
</script>
<template>
 <section class="investment-backtest" aria-labelledby="backtest-title">
  <header class="research-heading"><div><span class="eyebrow">{{asset}} · {{symbol}} · {{provider==='UPBIT'?'Upbit / KRW':'Binance / USDT'}} · 과거 검증</span><h2 id="backtest-title">이 규칙은 과거에 어땠을까?</h2><p>매매 시점 규칙·추세 방향 규칙·횡보장 반등 규칙과 단순 보유를 같은 조건으로 비교해요.</p></div></header>
  <aside v-if="isAlt" class="backtest-history-intro"><strong>{{asset}} 장기 이력으로 비교해요</strong><p>실행하면 선택한 거래소의 {{asset}} 과거 봉을 DB에 보관한 뒤 계산해요. 최근 분석용 250개 캐시와는 별도이며, 같은 종목의 상위 기간도 함께 확보해요.</p><p>첫 실행은 수집 시간이 걸릴 수 있어요. 다음 실행에는 보관 자료를 재사용하고 필요한 범위를 이어 받아요. 상장 전이나 거래가 없었던 기간의 봉을 만들지 않아요.</p></aside>
  <BacktestMethodHelp ref="methodHelp" :range-available="!result||result.version==='btc-backtest-v2'" />
  <form class="backtest-form" @submit.prevent="run">
   <label>분석 봉<select v-model="timeframe" :disabled="busy"><option value="4h">4시간</option><option value="1d">일간</option><option value="1w">주간</option></select></label>
   <label>요청 시작 · UTC<input v-model="from" type="date" min="2017-01-01" :max="through" :disabled="busy" required /></label>
   <label>요청 종료 · UTC<input v-model="through" type="date" :min="from" :max="today" :disabled="busy" required /></label>
   <label>편도 수수료 · %<input v-model="fee" type="number" min="0" max="1" step="0.0001" :disabled="busy" required /></label>
   <label>불리한 체결 차이 · %<input v-model="slippage" type="number" min="0" max="1" step="0.0001" :disabled="busy" required /></label>
   <button type="submit" :disabled="busy">{{busy?phase+'…':isAlt?'장기 이력 수집·백테스트 실행':'백테스트 실행'}}</button>
  </form>
  <p class="investment-market-note">입력한 비용은 비교용 가정이에요. 실제 수수료에 맞게 바꿀 수 있어요. 저장된 자료 범위에서 계산하며, 실제 평가 기간은 준비 봉을 제외해 더 짧을 수 있어요. 최근 결과 8개는 서버 재시작 전까지 보관해요.</p>
  <p v-if="isAlt" class="investment-market-note">수집 범위는 준비 봉을 포함해 주기당 최대 12,000개예요. 상위 주간 200개가 없는 신생 종목은 장기 수집을 마쳐도 일간·주간 비교가 보류될 수 있어요. 다른 종목의 자료로 대체하지 않아요. 이 기능은 과거 재생이며 별도 미사용 기간 검증 완료를 뜻하지 않아요.</p>
  <p v-if="error" role="alert" class="research-warning">{{error}}</p>
  <button v-if="error&&job&&['COLLECTING','RUNNING'].includes(job.status)&&!busy" type="button" @click="resume">진행 다시 확인</button>
  <section v-if="history" class="backtest-history-progress" aria-label="장기 이력 수집 진행">
   <strong role="status">{{historyStatusLabel(history.status)}}</strong><p>범위 조회 {{history.completedRanges}} / {{history.totalRanges}} · 누적 수집 {{history.fetchedPages}}페이지 · 보관 {{history.storedCandles.toLocaleString('ko-KR')}}개</p>
   <div class="backtest-history-ranges"><article v-for="range in history.ranges" :key="range.timeframe"><h3>{{range.timeframe==='4h'?'4시간':range.timeframe==='1d'?'일간':'주간'}} <small>{{historyStatusLabel(range.status)}}</small></h3><strong>{{range.candles.toLocaleString('ko-KR')}}개 보관</strong><p>요청 수집 범위 · 준비 구간 포함<br>{{timestamp(range.from)}} ~ {{timestamp(range.through)}}</p></article></div>
   <p class="investment-market-note">개수는 완료율이 아니에요. 원천 조회를 마쳐도 봉 누락·준비 이력·정밀도 검사를 통과해야 결과를 보여줘요. 화면을 옮겨도 이미 시작한 서버 작업과 저장된 자료는 삭제되지 않아요.</p><ul><li v-for="note in history.notes" :key="note">{{note}}</li></ul>
  </section>
  <p v-if="busy" role="status">{{job?.status==='COLLECTING'?'선택 종목의 과거 자료를 수집·보관하고 있어요.':'마감 봉 순서대로 과거를 재생하고 있어요.'}} 화면의 현재 시장 분석은 계속 이용할 수 있어요.</p>
  <div v-if="result" class="backtest-result">
   <p v-if="result.version==='btc-backtest-v1'" class="investment-market-note">이전 v1 결과 · 기존 세 방식의 저장 수치는 그대로 표시해요. 횡보장 반등은 새 규칙 서버 적용 후 다시 실행한 v2 결과에서 비교할 수 있어요.</p>
   <div class="backtest-result-heading"><div><strong>{{result.status==='RESEARCH_ONLY'?'과거 비교 결과 · 수익 확률 검증 전':'자료 부족으로 비교 보류'}}</strong><p>실제 평가 {{timestamp(result.evaluationFrom)}} ~ {{timestamp(result.evaluationThrough)}}<br>평가 {{result.evaluatedBars}}봉 · {{result.request.timeframe}} · 수수료 {{result.request.feePercent}}% / 체결 차이 {{result.request.slippagePercent}}%</p></div><button type="button" @click="download">결과·거래 내역 저장</button></div>
   <p v-if="result.status!=='RESEARCH_ONLY'" class="research-warning">{{result.notes[0]}}</p>
   <div v-if="result.strategies.length"><button type="button" aria-haspopup="dialog" @click="methodHelp?.open($event)">비교 방식·표 읽는 법</button></div>
   <div class="backtest-scroll" v-if="result.strategies.length">
    <table class="backtest-table">
     <caption>매매용 자금의 가상 운용 비교 · 종료 거래만 승률 집계 · 단순 보유는 수익률로 비교</caption>
     <thead><tr><th scope="col">규칙</th><th scope="col">비용 차감 수익률</th><th scope="col">최대 낙폭</th><th scope="col">종료 거래 / 진입</th><th scope="col">과거 승률</th><th scope="col">보유 시간 비율</th></tr></thead>
     <tbody><tr v-for="s in result.strategies" :key="s.id">
      <th scope="row" :style="{color:backtestStrategyColor(s.id)}">{{backtestStrategyTitle(s)}}<small v-if="s.openPosition">{{s.id==='hold'?'종료 가격으로 보유 가치 평가':'종료 시 보유 중 · 승률에서 제외'}}</small></th>
      <td>{{percent(s.returnPercent)}}</td><td>{{percent(s.maxDrawdownPercent)}}</td>
      <td>{{s.completedTrades}} / {{s.entries}}<small v-if="s.id==='hold'">매수 {{s.entries}}회 · 매도 없음</small></td>
      <td v-if="s.id==='hold'">해당 없음<small>매도 없이 보유하는 비교 기준</small></td>
      <td v-else>{{percent(s.winRate)}}<small>{{s.wins}}승 {{s.losses}}패 {{s.breakevens}}보합 · {{s.completedTrades<30?'표본 부족':'과거 관측값'}}</small></td>
      <td>{{percent(s.exposurePercent)}}</td>
     </tr></tbody>
    </table>
   </div>
   <figure v-if="result.strategies.length" class="backtest-chart"><figcaption>초기 자금 1 대비 평가액 · 마지막 보유분의 예상 매도 비용 포함</figcaption><div class="backtest-legend" aria-label="전략별 선 색상"><span v-for="s in result.strategies" :key="s.id" :style="{color:backtestStrategyColor(s.id)}"><i :style="{background:backtestStrategyColor(s.id)}" aria-hidden="true"></i>{{backtestStrategyTitle(s)}}</span></div><svg viewBox="0 0 1000 200" role="img" :aria-label="result.strategies.map(backtestStrategyTitle).join(', ')+'의 평가액 비교 선 그래프'"><line x1="20" y1="170" x2="980" y2="170" stroke="#50665b" /><polyline v-for="s in result.strategies" :key="s.id" :points="curvePoints(s,limits.min,limits.max)" fill="none" :stroke="backtestStrategyColor(s.id)" stroke-width="2.5" /><text x="22" y="14">{{limits.max.toFixed(2)}}배</text><text x="22" y="195">{{limits.min.toFixed(2)}}배</text></svg><small>낙폭은 마감 평가 기준이며 봉 안의 더 큰 하락은 포함하지 않아요.</small></figure>
   <p v-if="result.outcomes.length" class="investment-market-note">아래 7일·30일 관측은 매매 시점 규칙의 BUY_REVIEW 표본만 사용해요. 횡보장 반등 규칙의 성과 관측값이 아니에요.</p>
   <div class="backtest-outcomes" v-if="result.outcomes.length"><article v-for="o in result.outcomes" :key="o.days"><h3>매매 시점 매수 조건 후 {{o.days}}일 이후 첫 마감</h3><strong>{{o.completed<30?'확률 판단 보류':percent(o.observedRate)+' · 과거 수익 비율'}}</strong><p>완성 표본 {{o.completed}}건 중 비용 차감 수익 {{o.profitable}}건</p><small>겹치는 표본 {{o.skippedOverlap}}건 제외 · 아직 {{o.days}}일이 지나지 않은 표본 {{o.unfinished}}건 제외</small><p>{{o.completed<30?'표본 30건 미만이에요. 현재 매수의 성공 확률로 표시하지 않아요.':'과거 표본의 관측 비율이에요. 다음 거래의 성공 확률이나 검증 완료를 뜻하지 않아요.'}}</p></article></div>
   <BacktestDiagnostics v-if="result.strategies.length" :key="result.inputHash" :report="result" />
   <BacktestRegimes v-if="result.strategies.length" :key="'regimes:'+result.inputHash" :report="result" />
   <details><summary>자료 범위와 검증의 한계</summary><ul><li v-for="c in result.coverage" :key="c.timeframe">{{c.timeframe}} {{c.candles}}봉 · {{timestamp(c.from)}} ~ {{timestamp(c.through)}}</li></ul><ul><li v-for="n in result.notes" :key="n">{{n}}</li></ul><small>분석 시각 {{timestamp(result.asOf)}} · 규칙 {{result.timingVersion}} / {{result.version}} · 입력 {{result.inputHash.slice(0,12)}}</small></details>
  </div>
 </section>
</template>

<style scoped>
.backtest-legend{display:flex;flex-wrap:wrap;gap:8px 18px;margin:10px 0;font-size:12px}.backtest-legend span{display:inline-flex;align-items:center;gap:7px}.backtest-legend i{width:18px;height:3px;display:inline-block}
.backtest-history-intro,.backtest-history-progress{padding:16px 18px;margin:0 0 18px;border:1px solid #375a45;border-radius:12px;background:#10241a;font-size:13px;line-height:1.7;overflow-wrap:anywhere}.backtest-history-intro>strong,.backtest-history-progress>strong{color:#9ce9ba;font-size:15px}.backtest-history-intro p,.backtest-history-progress p{margin:7px 0;color:#bdd2c5}.backtest-history-ranges{display:grid;grid-template-columns:repeat(2,minmax(0,1fr));gap:12px;margin:14px 0}.backtest-history-ranges article{padding:12px;border:1px solid #35513f;border-radius:8px;min-width:0}.backtest-history-ranges h3{font-size:14px;margin:0 0 8px}.backtest-history-ranges h3 small{display:block;margin-top:4px;color:#b6c7a3;font-size:12px;font-weight:400}.backtest-history-ranges article>strong{font-size:20px;color:#e3f2e9;font-variant-numeric:tabular-nums}.backtest-history-ranges p{font-size:12px}.backtest-history-progress ul{padding-left:18px;color:#b9cdbf;font-size:12px}@media(max-width:600px){.backtest-history-ranges{grid-template-columns:1fr}}
</style>
