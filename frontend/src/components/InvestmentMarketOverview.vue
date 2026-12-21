<script setup lang="ts">
import { computed, onMounted, onBeforeUnmount, ref, watch } from 'vue'
import { parseTimingFeed } from '../timing'
import { explanationId } from '../assistant'
import type { TimingFeed } from '../timing'
import InvestmentRuleComparison from './InvestmentRuleComparison.vue'
import InvestmentBacktest from './InvestmentBacktest.vue'
import '../investment.css'
import { ruleViewTitles, ruleViewDescriptions, type RuleView } from '../ruleComparison'
import {timestamp,type WatchMarket} from '../researchWorkspace'
import {isAltRuleMarket,ruleSourceLabel} from '../ruleMarkets'
import {ruleRefreshState} from '../ruleRefresh'
import RuleRefreshDialog from './RuleRefreshDialog.vue'
const props=defineProps<{provider:'UPBIT'|'BINANCE_SPOT';mode?:RuleView;market?:WatchMarket;accountId?:number;refreshRevision?:number}>()
const emit=defineEmits<{expired:[];venue:[provider:'UPBIT'|'BINANCE_SPOT']}>()
const mode=computed(()=>props.mode??'comparison')
const symbol=computed(()=>props.market?.symbol??(props.provider==='UPBIT'?'KRW-BTC':'BTCUSDT'))
const isAlt=computed(()=>isAltRuleMarket(props.provider,symbol.value))
const asset=computed(()=>props.market?.asset??'BTC')
const feed=ref<TimingFeed|null>(null),busy=ref(false),error=ref(''),now=ref(Date.now())
const explanationContextId=ref<string|null>(null)
const progress=computed(()=>ruleRefreshState(feed.value,busy.value,error.value))
const showProgress=ref(false)
const refreshButton=ref<HTMLButtonElement|null>(null)
// One automatic notice per blocking collection episode, not on every status poll.
watch(()=>progress.value.blocking,(blocking,_,cleanup)=>{
  if(!blocking){showProgress.value=false;return}
  const pending=setTimeout(()=>{showProgress.value=true},350)
  cleanup(()=>clearTimeout(pending))
})
watch(()=>progress.value.active,active=>{if(!active)showProgress.value=false})
let disposed=false,request:AbortController|null=null,timer:ReturnType<typeof setInterval>|undefined,refresh:ReturnType<typeof setInterval>|undefined
async function load() {
  if(busy.value||disposed)return
  busy.value=true;request=new AbortController()
  const timeout=setTimeout(()=>request?.abort(),20000)
  try {
    if(isAlt.value&&!props.accountId)throw new Error('관심종목 분석에는 현재 계정 확인이 필요해요.')
    const params=new URLSearchParams({provider:props.provider,symbol:symbol.value})
    const headers:Record<string,string>=isAlt.value?{'X-Watchlist-Account':String(props.accountId)}:{}
    const response=await fetch('/api/v1/market/timing?'+params,{cache:'no-store',signal:request.signal,headers})
    if(disposed)return
    if(response.status===401||response.status===403||response.status===409||response.status===412){emit('expired');throw new Error('로그인 상태가 바뀌었어요. 다시 확인해 주세요.')}
    if(isAlt.value&&response.status===400)throw new Error('알트 규칙 분석을 열지 못했어요. 현재 서버의 알트 지원 적용 여부와 선택한 시장을 확인해 주세요.')
    if(isAlt.value&&response.status===404)throw new Error('관심목록에서 삭제됐거나 분석 대상을 확인하지 못했어요. 종목 목록을 새로고침해 주세요.')
    if(!response.ok)throw new Error('시장 분석을 불러오지 못했어요. 새로고침으로 다시 확인해 주세요.')
    const next=parseTimingFeed(await response.json(),props.provider,symbol.value,props.accountId)
    if(!disposed){feed.value=next;explanationContextId.value=explanationId(response);now.value=Date.now();error.value=''}
  }catch(e){if(!disposed){explanationContextId.value=null;error.value=e instanceof Error&&e.name!=='AbortError'?e.message:'응답을 기다리는 시간이 길어졌어요. 다시 확인해 주세요.'}}
  finally{clearTimeout(timeout);if(!disposed)busy.value=false}
}
onMounted(()=>{void load();timer=setInterval(()=>{now.value=Date.now();if(document.visibilityState==='visible'&&isAlt.value&&feed.value?.source?.refreshing)void load()},15000);refresh=setInterval(()=>{if(document.visibilityState==='visible')void load()},60000)})
watch(()=>props.refreshRevision,()=>{void load()})
onBeforeUnmount(()=>{disposed=true;request?.abort();if(timer)clearInterval(timer);if(refresh)clearInterval(refresh)})
</script>
<template>
 <section class="research-page investment-page panel rule-workspace" :aria-label="ruleViewTitles[mode]">
  <div v-if="!market" class="rule-market-selection"><label for="rule-market-provider">분석 시장</label><select id="rule-market-provider" :value="provider" @change="emit('venue',($event.target as HTMLSelectElement).value as 'UPBIT'|'BINANCE_SPOT')"><option value="BINANCE_SPOT">Binance 현물 · BTC / USDT</option><option value="UPBIT">Upbit · BTC / KRW</option></select><span>개인 보유 기준과는 별도의 시장 분석</span></div>
  <section class="investment-overview" aria-labelledby="investment-overview-title">
    <header class="research-heading"><div><span class="eyebrow">{{asset}} · {{symbol}} · {{ provider === 'UPBIT' ? 'UPBIT / KRW' : 'BINANCE / USDT' }} · 기간별 기술적 분석</span><h2 id="investment-overview-title">{{ruleViewTitles[mode]}}</h2><p>{{ruleViewDescriptions[mode]}}</p></div><button ref="refreshButton" type="button" :disabled="busy" @click="load">{{busy?'분석 중…':'시장 분석 새로고침'}}</button></header>
    <div v-if="progress.active" class="rule-refresh-inline"><p role="status"><span class="rule-refresh-dot" aria-hidden="true"></span>{{asset}} {{progress.collecting?'분석 자료 갱신 중':'분석 결과 확인 중'}}<small>{{progress.blocking?'최신 자료 확인 후 판단을 표시해요.':'기존 결과를 보면서 기다릴 수 있어요.'}}</small></p><button type="button" aria-haspopup="dialog" @click="showProgress=true">갱신 진행 보기</button></div>
    <aside v-if="isAlt" class="rule-alt-scope" aria-label="알트 규칙 적용 범위">
      <strong>{{asset}} 가격 규칙 · 종목별 성과 검증 전</strong>
      <p>세 규칙은 {{asset}} 자체의 가격·거래량을 분석해요. 추세 방향·매매 시점은 같은 종목의 상위 기간도 확인하며, 횡보장 반등은 선택 기간의 연속 마감봉 62개로 독립 판단해요. BTC 종합 Regime이나 알트 Signal 점수를 대신하는 분석은 아니에요.</p>
      <div class="rule-source-status" role="status"><span>{{ruleSourceLabel(error?undefined:feed?.source?.status)}}{{!error&&feed?.source?.refreshing?' · 갱신 중':''}}</span><template v-if="feed?.source&&!error"><span v-for="(count,tf) in feed.source.candleCounts" :key="tf">수집 {{tf==='4h'?'4시간':tf==='1d'?'일간':'주간'}} {{count}}개</span></template></div>
      <p v-if="feed?.source&&!error" class="rule-source-clock">원천 조회 {{timestamp(feed.source.fetchedAt)}}<template v-if="feed.source.refreshing"> · 수집 중에는 15초마다 상태를 확인해요.</template></p>
      <p v-if="!error&&feed?.source?.status==='READY'&&feed.source.candleCounts['1w']!<201" class="rule-weekly-history">주간 이력 {{feed.source.candleCounts['1w']}}개 · 추세 200개 / 시점 201개 필요. 갱신 대기가 아닌 계산 이력 부족이에요.</p>
      <details><summary>수집 방식·주봉 부족·적용 한계</summary><p>상장 이력이 짧거나 마감 봉이 빠지면 보류해요. 주간 추세에는 200개 주봉, 주간 시점에는 201개가 필요하고 일간 시점 진입도 주간 방향을 확인해요. 횡보장 반등에는 최소 62개의 연속 마감봉이 필요하며 MA200·상위 주봉 200개를 필수로 요구하지 않아요. 부족한 주봉을 BTC 자료로 대신하지 않아요.</p><p>이 화면을 조회할 때 최대 250개의 마감 봉을 주기별로 수집해요. 거래가 없던 기간의 봉을 만들거나 상장 전 자료를 채우지 않아요. 수집 완료와 모든 주기의 계산 가능 여부는 달라요.</p><p>유동성·호가 차이·상장 위험·거래 비용은 이 가격 규칙에 모두 반영되지 않아요. 연구용 분석이며 매수 추천이나 종목별 수익성 검증 결과가 아니에요.</p><ul v-if="!error"><li v-for="note in feed?.application?.notes??[]" :key="note">{{note}}</li></ul></details>
    </aside>
    <p v-if="error" role="alert" class="research-warning">{{error}}</p>
    <InvestmentRuleComparison :feed="feed" :now="now" :failed="!!error" :explanation-context-id="explanationContextId" :mode="mode" :market-key="`${provider}:${symbol}`" :backtest-available="true" />
  </section>
  <div v-show="mode==='comparison'"><InvestmentBacktest :key="`${accountId}:${provider}:${symbol}`" :provider="provider" :market="market" :account-id="accountId" @expired="emit('expired')" /></div>
 </section>
 <RuleRefreshDialog :open="showProgress&&progress.active" :asset="asset" :symbol="symbol" :provider="provider" :source="error?null:feed?.source" :collecting="progress.collecting" :return-focus="refreshButton" @dismiss="showProgress=false" />
</template>

<style scoped>
.rule-market-selection{display:flex;flex-wrap:wrap;align-items:center;gap:10px;color:var(--muted);font-size:13px}
.rule-market-selection label{margin:0}.rule-market-selection select{width:auto;max-width:100%;padding:8px 12px}.rule-market-selection span{margin-left:auto}
.rule-alt-scope,.rule-alt-backtest{padding:16px 18px;border:1px solid #5d573c;border-radius:10px;background:rgba(231,187,125,.04);font-size:13px;line-height:1.7;overflow-wrap:anywhere}.rule-alt-scope strong{color:#e7bb7d}.rule-alt-scope p,.rule-alt-backtest p{color:var(--muted);margin:8px 0}.rule-alt-scope summary{color:var(--mint);margin-top:10px}.rule-source-status{display:flex;flex-wrap:wrap;gap:6px 14px;color:#dbeade;font-size:12px}.rule-alt-backtest h3{margin:0 0 8px;font-size:17px}
.rule-alt-scope .rule-source-clock{font-size:12px;margin:4px 0}
.rule-refresh-inline{display:flex;align-items:center;justify-content:space-between;flex-wrap:wrap;gap:10px;padding:12px 16px;margin:0 0 14px;border:1px solid #37634b;border-radius:10px;background:#10291d;color:#a5f0c3}.rule-refresh-inline p{margin:0;font-size:14px;font-weight:650}.rule-refresh-inline small{display:block;margin-top:4px;color:#afcbb9;font-size:12px;font-weight:400}.rule-refresh-inline button{padding:7px 11px;font-size:12px;color:#a5f0c3;background:#183a29;border:1px solid #477d5d;border-radius:7px}.rule-refresh-dot{display:inline-block;width:7px;height:7px;margin-right:8px;background:#9bf2bd;border-radius:50%}.rule-alt-scope .rule-weekly-history{color:#e7bb7d;font-size:12px}
@media(max-width:600px){.rule-market-selection span{width:100%;margin-left:0}.rule-workspace{padding:14px}}
</style>
