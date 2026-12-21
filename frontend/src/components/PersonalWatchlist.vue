<script setup lang="ts">
import { computed, ref } from 'vue'
import { marketKey, parseWatchFeed, percent, rowReady, timestamp, useWorkspaceFeed, type WatchMarket, type WatchRow } from '../researchWorkspace'
import MarketSearch from './MarketSearch.vue'
const props = defineProps<{ accountId: number }>()
const emit = defineEmits<{ expired: []; signal: [market: WatchMarket]; rules: [market: WatchMarket] }>()
const { data, loading, saving, error, notice, now, load, change } = useWorkspaceFeed('/api/me/watchlist', v => parseWatchFeed(v, props.accountId), () => emit('expired'), props.accountId)
const search = ref(''), venue = ref('ALL'), period = ref<7 | 30>(7), sort = ref('ADDED')
const rows = computed(() => {
  const result = (data.value?.items ?? []).filter(r => (venue.value === 'ALL' || r.market.provider === venue.value)
    && `${r.market.name} ${r.market.symbol}`.toLowerCase().includes(search.value.toLowerCase().trim()))
  if (sort.value === 'RELATIVE') result.sort((a, b) => {
    const av = comparable(a) ? comparison(a).relativePercent : null, bv = comparable(b) ? comparison(b).relativePercent : null
    return av == null ? bv == null ? 0 : 1 : bv == null ? -1 : bv - av
  })
  return result
})
const comparison = (r: WatchRow) => period.value === 7 ? r.sevenDays : r.thirtyDays
const ready = (r: WatchRow) => !error.value && rowReady(r, now.value)
const comparable = (r: WatchRow) => ready(r) && comparison(r).status === 'READY' && comparison(r).through != null
  && Date.parse(comparison(r).through!) === Math.floor(now.value / 86_400_000) * 86_400_000
const price = (r: WatchRow) => r.quote ? new Intl.NumberFormat('ko-KR', { maximumFractionDigits: r.quote.price < 1 ? 12 : r.market.quote === 'KRW' ? 2 : 8 }).format(r.quote.price) + ' ' + r.market.quote : '—'
const state = (r: WatchRow) => ready(r) ? '시세 확인' : ({ LOADING: '자료 불러오는 중', NOT_LISTED: '현재 거래 지원 미확인', DISABLED: '수집 비활성', SOURCE_UNAVAILABLE: '원천 조회 실패', STALE: '시세 지연' }[r.status] ?? '시세 재확인 필요')
async function add(m: WatchMarket) { await change('POST', m) }
async function remove(m: WatchMarket) { await change('DELETE', m) }
</script>

<template>
  <section class="research-page panel" aria-labelledby="personal-watchlist-title">
    <header class="research-heading"><div><span class="eyebrow">MY WATCHLIST · RELATIVE PERFORMANCE</span><h2 id="personal-watchlist-title">관심종목 · BTC와 비교</h2><p>내가 등록한 시장을 같은 거래소의 BTC와 비교해요.</p></div><button type="button" :disabled="loading || saving" @click="load">{{ loading ? '조회 중…' : '새로고침' }}</button></header>
    <MarketSearch :registered="(data?.items ?? []).map(r => marketKey(r.market))" :disabled="!data || saving || !!error || data.items.length >= data.limit" :saving="saving" @add="add" @expired="emit('expired')" />
    <p>{{ data?.items.length ?? 0 }} / 10개 시장 · 계정별로 저장돼요.</p>
    <p class="research-notice" role="status" aria-live="polite">{{ notice }}</p><p v-if="error" class="research-warning" role="alert">{{ error }} 이전 목록의 값은 최신으로 표시하지 않아요.</p>
    <div class="watch-tools"><label>검색 <input v-model="search" type="search" placeholder="종목 이름 또는 코드"></label><label>거래소 <select v-model="venue"><option value="ALL">전체</option><option value="BINANCE_SPOT">Binance · USDT</option><option value="UPBIT">Upbit · KRW</option></select></label><label>비교 기간 <select v-model="period"><option :value="7">7일</option><option :value="30">30일</option></select></label><label>정렬 <select v-model="sort"><option value="ADDED">등록 순서</option><option value="RELATIVE">BTC 대비 성과순</option></select></label></div>
    <div v-if="!data && loading" class="research-empty" role="status">내 관심종목을 불러오고 있어요.</div>
    <div v-else-if="data && !data.items.length" class="research-empty"><strong>비교할 종목을 직접 골라보세요.</strong><p>위에서 거래소 지원 종목을 검색해 등록하면 시세·BTC 대비 성과·Signal 분석을 볼 수 있어요.</p></div>
    <p v-else-if="data && !rows.length" class="research-empty">검색 조건에 맞는 관심종목이 없어요.</p>
    <div class="watch-cards">
      <article v-for="row in rows" :key="marketKey(row.market)" class="watch-card">
        <header><div><span class="asset-code">{{ row.market.asset }}</span><h3>{{ row.market.name }}</h3><small>{{ row.market.provider === 'UPBIT' ? 'UPBIT' : 'BINANCE' }} · {{ row.market.symbol }}</small></div><button type="button" :disabled="saving || !!error" :aria-label="`${row.market.symbol} 관심종목 삭제`" @click="remove(row.market)">삭제</button></header>
        <div class="watch-quote"><strong>{{ price(row) }}</strong><span :class="{ 'research-warning': !ready(row) }">{{ !ready(row) && row.quote ? '마지막 수신값 · ' : '' }}{{ state(row) }}{{ row.refreshing ? ' · 갱신 중' : '' }}</span></div>
        <p v-if="row.quote" class="quote-change">{{ row.quote.changeBasis === 'UTC_PREVIOUS_CLOSE' ? 'UTC 전일 종가 대비' : '최근 24시간' }} <b :class="{ negative: row.quote.changePercent < 0 }">{{ ready(row) ? percent(row.quote.changePercent) : '—' }}</b></p>
        <div class="relative-main"><span>{{ row.market.asset === 'BTC' ? 'BTC 자체 비교' : 'BTC 대비 상대 성과' }} · {{ period }}일</span><strong :class="{ negative: (comparison(row).relativePercent ?? 0) < 0 }">{{ comparable(row) ? percent(comparison(row).relativePercent) : '비교 보류' }}</strong><small v-if="!comparable(row)">동일 날짜의 마감 가격 또는 최신 원천 확인이 부족해요.</small></div>
        <dl class="comparison-breakdown"><div><dt>이 종목</dt><dd>{{ comparable(row) ? percent(comparison(row).assetReturnPercent) : '—' }}</dd></div><div><dt>같은 거래소 BTC</dt><dd>{{ comparable(row) ? percent(comparison(row).btcReturnPercent) : '—' }}</dd></div></dl>
        <button type="button" class="watch-signal-link" :disabled="saving || !!error" @click="emit('signal', row.market)">{{ row.market.asset }} Signal 분석 →</button>
        <button type="button" class="watch-signal-link" :disabled="saving || !!error" @click="emit('rules', row.market)">{{ row.market.asset }} 추세·매매 시점 규칙 →</button>
        <details><summary>비교 기준·시각</summary><p>마감 가격 기준 {{ timestamp(comparison(row).from) }} → {{ timestamp(comparison(row).through) }}</p><p>시세 시각 {{ timestamp(row.quote?.eventAt) }}<br>일봉 조회 {{ timestamp(row.historyFetchedAt) }}<br>거래 지원 조회 {{ timestamp(row.listingCheckedAt) }}</p><p>상대 성과 = [(종목 종료가/시작가) ÷ (BTC 종료가/시작가) − 1] × 100. 같은 거래소·통화·UTC 일봉을 사용해요. 두 수익률을 단순히 뺀 값이 아니에요.</p></details>
      </article>
    </div>
    <p class="research-footnote">시세는 화면 조회 중 서버에서 최소 60초 간격으로 갱신해요. 7일·30일 성과는 오늘 진행 중인 일봉을 제외해요. 이 목록은 전체 알트시장이나 추천 순위가 아니며, 매수·매도와 연결되지 않아요. Signal은 연구용이고 알트 상세 차트는 후속 범위예요.</p>
  </section>
</template>
