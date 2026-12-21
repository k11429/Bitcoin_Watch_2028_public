<script setup lang="ts">
import { computed, ref, shallowRef, watch } from 'vue'
import AssistantLauncher from './AssistantLauncher.vue'
import SignalExplanationDialog from './SignalExplanationDialog.vue'
import type { SignalDetailTab } from '../signalExplanation'
import { marketKey, parseAltSignal, parseSignal, timestamp, useWorkspaceFeed, type WatchMarket, type SignalResult, type SpotSignalView } from '../researchWorkspace'
import { regimeRisk } from '../regime'
const emit = defineEmits<{ expired: [] }>()
const props = defineProps<{ market?: WatchMarket; accountId?: number; refreshRevision?: number }>()
// Parent keys each market: a changed selection disposes requests and all prior scores.
const url = props.market ? `/api/me/watchlist/signal?${new URLSearchParams({ provider: props.market.provider, symbol: props.market.symbol })}` : '/api/v1/market/signal'
const { data: feed, loading, error, now, load, explanationContextId } = useWorkspaceFeed<{ result: SignalResult; progress?: SpotSignalView }>(url,
  v => { if (props.market) { const progress = parseAltSignal(v, props.accountId!, props.market); return { result: progress.result, progress } } return { result: parseSignal(v) } },
  () => emit('expired'), props.market ? props.accountId : undefined)
const data = computed(() => feed.value?.result)
watch(() => props.refreshRevision, () => { void load() })
const stale = computed(() => !!error.value || (!!data.value && (now.value - Date.parse(data.value.asOf) > 90_000 || Date.parse(data.value.asOf) > now.value + 5000)))
const progressLabel = computed(() => ({ LOADING: '캔들 준비 중', READY: '원천 조회 완료 · 계산 가능 여부는 아래에서 확인', STALE: '마지막 자료 · 재조회 중', NOT_LISTED: '거래 지원 미확인', DISABLED: '수집 비활성', SOURCE_UNAVAILABLE: '원천 조회 실패 · 재시도 대기', BUSY: '다른 종목 수집 중 · 재시도 대기' }[feed.value?.progress?.status ?? ''] ?? '자료 확인 중'))
const label = computed(() => stale.value ? '다시 확인 필요' : ({ HELD: '판단 보류', INTEREST: '관심 조건', WATCH: '관망', RISK: '위험 경고' }[data.value?.state ?? ''] ?? '분석 대기'))
const tone = computed(() => stale.value || data.value?.state === 'HELD' ? 'held' : data.value?.state === 'RISK' ? 'risk' : data.value?.state === 'INTEREST' ? 'interest' : 'watch')
const detailOpen = ref(false), detailTab = ref<SignalDetailTab>('risk')
const detailData = shallowRef<SignalResult | null>(null), detailOpener = shallowRef<HTMLElement | null>(null)
function openDetail(tab: SignalDetailTab, event: MouseEvent) {
  if (!data.value) return
  detailData.value = data.value // Freeze this response; polling must not replace an open explanation.
  detailTab.value = tab
  detailOpener.value = event.currentTarget instanceof HTMLElement ? event.currentTarget : null
  detailOpen.value = true
}
const detailStale = computed(() => !!detailData.value && (!!error.value || now.value - Date.parse(detailData.value.asOf) > 90_000 || Date.parse(detailData.value.asOf) > now.value + 5000))
watch(data, value => { if (!value) { detailOpen.value = false; detailData.value = null } })
</script>

<template>
  <section class="research-page panel" aria-labelledby="signal-page-title">
    <header class="research-heading"><div><span class="eyebrow">{{ market?.asset ?? 'BTC' }} SIGNAL · RESEARCH PREVIEW</span><h2 id="signal-page-title">{{ market ? market.asset + ' ' : '' }}Signal 분석</h2><p>종목의 가격 조건과 BTC 시장환경에 따른 제한을 나눠 보여드려요.</p></div><button type="button" :disabled="loading" @click="load">{{ loading ? '계산 중…' : '분석 새로고침' }}</button></header>
    <p class="research-warning signal-disclaimer">검증 전 연구용 · 성공 확률이나 매매 권고가 아니에요. 실제 주문은 실행하지 않아요.</p>
    <p v-if="error" class="research-warning" role="alert">{{ error }}</p>
    <p v-if="feed?.progress" class="signal-progress" role="status">{{ progressLabel }}{{ feed.progress.refreshing ? ' · 갱신 중' : '' }} · 4시간 마감 캔들 {{ feed.progress.candleCount }} / 200개<br>마지막 조회 {{ timestamp(feed.progress.fetchedAt) }} · 재요청 가능 시각 {{ timestamp(feed.progress.retryAt) }}</p>
    <div v-if="!data && loading" class="research-empty" role="status">마감 캔들과 종합 시장 근거를 확인하고 있어요.</div>
    <template v-if="data">
      <AssistantLauncher :context-id="explanationContextId" :scope-key="market ? `signal:${market.provider}:${market.symbol}` : 'signal:BINANCE_SPOT:BTCUSDT'" initial-question="이 Signal 점수는 왜 이렇게 나왔어?" />
      <div class="signal-overview" :class="tone">
        <div class="signal-score"><span>{{ label }} <button class="signal-explain-trigger" type="button" aria-label="Signal 상태와 위험 경고의 상세 근거 보기" aria-haspopup="dialog" @click="openDetail('risk', $event)"><span aria-hidden="true">!</span></button></span><strong>{{ stale || data.score === null ? '—' : data.score }}<small v-if="!stale && data.score !== null"> / 100</small></strong><p>{{ data.score === null || stale ? '최종 점수 미제공' : '규칙 조건 점수' }} <button class="signal-explain-trigger" type="button" aria-label="Signal 점수 제한의 상세 근거 보기" aria-haspopup="dialog" @click="openDetail('score', $event)"><span aria-hidden="true">!</span></button></p></div>
        <dl><div><dt>분석 대상</dt><dd>{{ market ? marketKey(market) : 'Binance BTC / USDT' }} · 4시간</dd></div><div><dt>BTC 시장 위험</dt><dd>{{ regimeRisk(data.regimeRisk) }}</dd></div><div><dt>BTC 종합 근거 확보율</dt><dd>{{ data.regimeCoveragePercent }}% · 정확도 아님 <button class="signal-explain-trigger" type="button" aria-label="BTC 종합 근거 확보율의 상세 계산 보기" aria-haspopup="dialog" @click="openDetail('coverage', $event)"><span aria-hidden="true">!</span></button></dd></div><div><dt>캔들 기준</dt><dd>{{ data.candleCount }}개 · {{ timestamp(data.candleThrough) }} 마감</dd></div><div><dt>계산 시각</dt><dd>{{ timestamp(data.asOf) }}</dd></div></dl>
      </div>
      <p v-if="stale" class="research-warning">이전 분석의 유효 시간이 지났어요. 새로고침 후 확인해 주세요.</p>
      <section v-if="data.limitations.length" class="signal-limits" aria-label="점수 제한과 보류 사유"><h3>점수 제한·보류 이유 <button class="signal-explain-trigger" type="button" aria-label="점수 제한과 보류 사유 자세히 보기" aria-haspopup="dialog" @click="openDetail('score', $event)"><span aria-hidden="true">!</span></button></h3><ul><li v-for="reason in data.limitations" :key="reason">{{ reason }}</li></ul></section>
      <section class="signal-evidence" aria-labelledby="signal-evidence-title"><header><h3 id="signal-evidence-title">기술 조건별 근거</h3><span>제한 전 소계 {{ data.technicalSubtotal ?? '—' }} / 100 · 최종 Signal과 구분</span></header><p v-if="!data.evidence.length">필수 캔들·지표를 확보하면 조건별 점수를 표시해요.</p><article v-for="item in data.evidence" :key="item.id"><div><h4>{{ item.label }}</h4><p>{{ item.detail }}</p><small>{{ item.id }}</small></div><strong>{{ item.points }}<small> / {{ item.maximum }}</small></strong></article></section>
      <details class="signal-method"><summary>규칙·해석 범위 보기</summary><p>조건 점수 합산 → 시장 위험·자료 품질·과열·저항 거리의 상한 적용. 70점 이상이면서 제한 조건이 없을 때만 관심 상태예요. 낮은 점수는 매도 명령이 아니에요.</p><p v-for="note in data.notes" :key="note">{{ note }}</p><p>규칙 {{ data.ruleVersion }}<br>입력 해시 {{ data.inputHash }}<br>종합 판단 ID {{ data.regimeSnapshotId }}</p></details>
    </template>
  </section>
  <SignalExplanationDialog v-if="detailData" :open="detailOpen" :data="detailData" :initial-tab="detailTab" :stale="detailStale" :return-focus="detailOpener" @dismiss="detailOpen = false" />
</template>
<style scoped>
.signal-explain-trigger{display:inline-grid;place-items:center;vertical-align:middle;width:32px;height:32px;min-height:32px;margin-left:3px;padding:0;border:0;background:transparent;color:#ecc98d;cursor:pointer}.signal-explain-trigger>span{display:grid;place-items:center;width:19px;height:19px;border:1px solid currentColor;border-radius:50%;font-size:13px;line-height:1;font-weight:750}.signal-explain-trigger:hover{color:#fff0d3;background:#eac48c14;border-radius:7px}.signal-explain-trigger:focus-visible{outline:2px solid #b9e5c9;outline-offset:2px;border-radius:6px}
</style>
