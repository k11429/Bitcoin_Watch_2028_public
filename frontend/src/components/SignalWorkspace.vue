<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import SignalPanel from './SignalPanel.vue'
import { marketKey, parseWatchFeed, useWorkspaceFeed, type WatchMarket } from '../researchWorkspace'
const props = defineProps<{ accountId: number; initialMarket?: WatchMarket | null; refreshRevision?: number }>()
const emit = defineEmits<{ expired: [] }>()
const { data, loading, error, load } = useWorkspaceFeed('/api/me/watchlist', v => parseWatchFeed(v, props.accountId), () => emit('expired'), props.accountId)
const selected = ref(props.initialMarket ? marketKey(props.initialMarket) : 'BTC_DEFAULT')
const markets = computed(() => data.value?.items.map(r => r.market) ?? [])
const target = computed(() => markets.value.find(m => marketKey(m) === selected.value))
watch(data, value => { if (value && selected.value !== 'BTC_DEFAULT' && !value.items.some(r => marketKey(r.market) === selected.value)) selected.value = 'BTC_DEFAULT' })
</script>
<template>
  <div class="research-page panel signal-selector">
    <label for="signal-market">Signal 분석 종목</label>
    <select id="signal-market" v-model="selected" :disabled="loading || !!error"><option value="BTC_DEFAULT">BTC · Binance USDT · 기본 분석</option><option v-for="m in markets" :key="marketKey(m)" :value="marketKey(m)">{{ m.asset }} · {{ m.symbol }} · {{ m.provider === 'UPBIT' ? 'Upbit' : 'Binance' }}</option></select>
    <button type="button" :disabled="loading" @click="load">종목 목록 새로고침</button>
    <p>관심목록에 등록한 종목을 선택할 수 있어요. 모든 분석은 4시간 마감 캔들 기준이에요.</p>
    <p v-if="error" class="research-warning" role="alert">{{ error }}</p>
    <p v-else-if="loading && !data" role="status">내 분석 대상 종목을 확인하고 있어요.</p>
  </div>
  <SignalPanel v-if="selected === 'BTC_DEFAULT'" key="btc-default" :refresh-revision="refreshRevision" @expired="emit('expired')" />
  <SignalPanel v-else-if="target && !error" :key="marketKey(target)" :market="target" :account-id="accountId" :refresh-revision="refreshRevision" @expired="emit('expired')" />
</template>
