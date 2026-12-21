<script setup lang="ts">
import {computed,ref,watch} from 'vue'
import {parseWatchFeed,useWorkspaceFeed,type WatchMarket} from '../researchWorkspace'
import {defaultRuleMarkets,ruleMarketChoices,ruleMarketKey} from '../ruleMarkets'
import type {RuleView} from '../ruleComparison'
import InvestmentMarketOverview from './InvestmentMarketOverview.vue'
const props=defineProps<{accountId:number;provider:'UPBIT'|'BINANCE_SPOT';mode:RuleView;initialMarket?:WatchMarket|null;refreshRevision?:number}>()
const emit=defineEmits<{expired:[];market:[market:WatchMarket];watchlist:[]}>()
const {data,loading,error,load}=useWorkspaceFeed('/api/me/watchlist',v=>parseWatchFeed(v,props.accountId),()=>emit('expired'),props.accountId)
const defaultMarket=()=>defaultRuleMarkets.find(m=>m.provider===props.provider)!
const selected=ref(ruleMarketKey(props.initialMarket??defaultMarket()))
watch(()=>props.initialMarket,m=>{selected.value=ruleMarketKey(m??defaultMarket())})
const choices=computed(()=>ruleMarketChoices(data.value?.items.map(r=>r.market)??[]))
const target=computed(()=>choices.value.find(m=>ruleMarketKey(m)===selected.value))
const isDefault=computed(()=>defaultRuleMarkets.some(m=>ruleMarketKey(m)===selected.value))
// A transient list refresh failure must not close an open conversation. The analysis
// endpoint rechecks membership itself; a successful deletion or account switch removes it.
const allowed=computed(()=>target.value&&(isDefault.value||!!data.value))
function select(value:string){const m=choices.value.find(m=>ruleMarketKey(m)===value);if(m){selected.value=value;emit('market',m)}}
</script>
<template>
 <section class="research-page panel rule-selector" aria-label="규칙 분석 종목 선택">
  <div class="rule-selector-controls"><label for="rule-asset">분석 종목</label><select id="rule-asset" :value="selected" @change="select(($event.target as HTMLSelectElement).value)"><option v-if="!target" :value="selected" disabled>선택한 관심종목 확인 필요</option><option v-for="m in choices" :key="ruleMarketKey(m)" :value="ruleMarketKey(m)">{{m.asset}} · {{m.name}} · {{m.provider==='UPBIT'?'Upbit':'Binance'}} / {{m.quote}}</option></select><button type="button" :disabled="loading" @click="load">종목 목록 새로고침</button><button type="button" @click="emit('watchlist')">관심종목 관리</button></div>
  <p>BTC와 내가 등록한 관심종목에 같은 가격 규칙을 적용해요. 종목을 바꾸면 해당 종목의 4시간·일간·주간을 분석해요.</p>
  <p v-if="error" role="alert" class="research-warning">{{error}} 마지막으로 확인한 목록을 유지해요. 분석 요청마다 서버에서 현재 계정의 등록 여부를 다시 확인해요.</p>
  <p v-else-if="loading&&!data" role="status">등록한 분석 종목을 확인하고 있어요.</p>
  <p v-else-if="!target" role="status" class="research-warning">관심목록에서 삭제됐거나 현재 계정에 등록되지 않은 종목이에요. 다른 종목을 선택하거나 관심종목을 확인해 주세요.</p>
 </section>
 <InvestmentMarketOverview v-if="allowed&&target" :key="`${accountId}:${ruleMarketKey(target)}`" :account-id="accountId" :refresh-revision="refreshRevision" :provider="target.provider" :market="target" :mode="mode" @expired="emit('expired')" />
</template>
<style scoped>
.rule-selector{padding:18px 24px;margin-bottom:16px}.rule-selector-controls{display:flex;align-items:center;flex-wrap:wrap;gap:10px}.rule-selector-controls label{margin:0;font-size:14px}.rule-selector-controls select{width:auto;min-width:220px;max-width:100%;padding:8px 12px}.rule-selector-controls button{padding:8px 12px;font-size:13px}.rule-selector p{font-size:13px;color:var(--muted);margin:10px 0 0;overflow-wrap:anywhere}.rule-selector .research-warning{color:#e7bb7d}@media(max-width:600px){.rule-selector{padding:14px}.rule-selector-controls select{width:100%;min-width:0}}
</style>
