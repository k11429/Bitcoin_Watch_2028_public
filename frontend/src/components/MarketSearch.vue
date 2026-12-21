<script setup lang="ts">
import { onMounted, onUnmounted, ref, watch } from 'vue'
import { marketKey, parseMarketSearch, timestamp, type MarketSearchResult, type WatchMarket } from '../researchWorkspace'
const props = defineProps<{ registered: string[]; disabled: boolean; saving: boolean }>()
const emit = defineEmits<{ add: [market: WatchMarket]; expired: [] }>()
const provider = ref('UPBIT'), term = ref(''), selected = ref(''), offset = ref(0)
const data = ref<MarketSearchResult | null>(null), loading = ref(false), error = ref('')
let sequence = 0, request: AbortController | undefined, disposed = false
function invalidate() { ++sequence; request?.abort(); loading.value = false; data.value = null; selected.value = ''; offset.value = 0; error.value = '' }
watch([provider, term], invalidate)
async function search(page = 0) {
  const id = ++sequence, venue = provider.value, query = term.value.trim()
  request?.abort(); const controller = new AbortController(); request = controller
  loading.value = true; data.value = null; selected.value = ''; error.value = ''
  const timeout = setTimeout(() => controller.abort(), 12_000)
  try {
    const response = await fetch(`/api/v1/market/catalog?${new URLSearchParams({ provider: venue, q: query, offset: String(page) })}`, { signal: controller.signal, cache: 'no-store' })
    if (disposed || id !== sequence) return
    if (response.status === 401) { emit('expired'); throw new Error('다시 로그인해 주세요.') }
    if (!response.ok) throw new Error('거래소 지원 목록을 확인하지 못했어요. 잠시 후 검색을 다시 눌러 주세요.')
    const parsed = parseMarketSearch(await response.json(), venue, query)
    if (!disposed && id === sequence) { data.value = parsed; offset.value = page }
  } catch (e) { if (!disposed && id === sequence) error.value = e instanceof Error && e.name !== 'AbortError' ? e.message : '검색 시간이 초과됐어요. 다시 시도해 주세요.' }
  finally { clearTimeout(timeout); if (!disposed && id === sequence) loading.value = false }
}
function add() {
  const m = data.value?.markets.find(m => marketKey(m) === selected.value)
  if (m && !props.disabled && !loading.value && !props.registered.includes(marketKey(m))) emit('add', m)
}
onMounted(() => { void search() })
onUnmounted(() => { disposed = true; ++sequence; request?.abort() })
</script>

<template>
  <section class="market-search" aria-labelledby="market-search-title">
    <h3 id="market-search-title">관심 알트 검색 · 추가</h3>
    <p>Upbit KRW · Binance 현물 USDT 거래 지원 종목에서 직접 골라요. 검색 결과는 추천 순위가 아니에요.</p>
    <form class="watch-tools" @submit.prevent="search()">
      <label>거래소 <select v-model="provider"><option value="UPBIT">Upbit · KRW</option><option value="BINANCE_SPOT">Binance · USDT</option></select></label>
      <label for="market-query">종목 검색</label><input id="market-query" v-model="term" type="search" maxlength="40" placeholder="예: ADA, LINK, 에이다">
      <button type="submit" :disabled="loading">{{ loading ? '검색 중…' : '검색' }}</button>
    </form>
    <p v-if="error" class="research-warning" role="alert">{{ error }}</p>
    <div v-if="data" class="watch-add">
      <label for="watch-market">관심 시장 추가</label>
      <select id="watch-market" v-model="selected" :disabled="loading || saving"><option value="">{{ data.total ? '검색 결과에서 선택' : '검색 결과가 없어요' }}</option><option v-for="m in data.markets" :key="marketKey(m)" :value="marketKey(m)" :disabled="registered.includes(marketKey(m))">{{ m.name }} · {{ m.symbol }}{{ registered.includes(marketKey(m)) ? ' · 등록됨' : '' }}{{ data.cautionSymbols.includes(m.symbol) ? ' · 거래 유의' : '' }}</option></select>
      <button type="button" :disabled="disabled || loading || !selected || registered.includes(selected)" @click="add">{{ saving ? '저장 중…' : '관심목록에 등록' }}</button>
      <div class="search-pagination"><button type="button" :disabled="offset === 0 || loading" @click="search(Math.max(0, offset - 50))">이전</button><span>{{ data.total ? offset + 1 : 0 }}–{{ Math.min(offset + 50, data.total) }} / {{ data.total }}개</span><button type="button" :disabled="data.nextOffset === null || loading" @click="search(data.nextOffset ?? 0)">다음</button></div>
      <small>거래 지원 확인 {{ timestamp(data.checkedAt) }} · 최대 30분 캐시</small>
    </div>
    <p v-else role="status">{{ loading ? '거래소 지원 종목을 불러오고 있어요.' : '검색을 누르면 등록 가능한 종목을 보여드려요.' }}</p>
    <p class="research-footnote">등록하면 비교용 일봉과 분석용 4시간 마감 캔들을 자동으로 준비해요. 거래소 장애·신규 상장·거래 없는 구간은 자료 부족으로 표시돼요.</p>
  </section>
</template>
