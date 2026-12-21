<script setup lang="ts">
import { computed, onMounted, onBeforeUnmount, ref } from 'vue'
import { emptyPlan, planForm, planPayload, parseInvestmentFeed, parseInvestmentDecision, decisionStale, type DecimalField, type InvestmentFeed, type InvestmentDecision, type PlanForm } from '../investment'
import { timestamp } from '../researchWorkspace'
import InvestmentDecisionView from './InvestmentDecisionView.vue'
import '../investment.css'
const props = defineProps<{ accountId: number }>()
const emit = defineEmits<{ expired: [] }>()
const feed = ref<InvestmentFeed | null>(null), form = ref(emptyPlan())
const decision = ref<InvestmentDecision | null>(null), historical = ref(false)
const busy = ref(false), error = ref(''), notice = ref(''), now = ref(Date.now())
const editing = ref(true)
let disposed = false, controller: AbortController | null = null, timer: ReturnType<typeof setInterval> | undefined
let pendingRequest: { revision: number; id: string } | null = null
const currency = computed(() => form.value.provider === 'UPBIT' ? 'KRW' : 'USDT')
const dirty = computed(() => feed.value?.plan ? JSON.stringify(form.value) !== JSON.stringify(planForm(feed.value.plan.values)) : true)
const stale = computed(() => !!decision.value && (decisionStale(decision.value, now.value) || dirty.value || decision.value.planRevision !== feed.value?.plan?.revision || !!error.value))
const holdings: { key: DecimalField; label: string; hint: string; required?: boolean }[] = [
  { key: 'coreQuantity', label: '장기 보유 수량 · BTC', hint: '쉽게 매도하지 않을 물량. 없으면 0.', required: true },
  { key: 'tradingQuantity', label: '매매용 보유 수량 · BTC', hint: '익절·재진입에 사용할 물량. 없으면 0.', required: true },
  { key: 'averageCost', label: '전체 BTC 평균단가', hint: '선택 입력. 평가손익 표시용.' },
]
const capacityFields: { key: DecimalField; label: string; hint: string }[] = [
  { key: 'cash', label: '사용 가능 현금', hint: '다른 계획에 예약하지 않은 현금.' },
  { key: 'otherAssets', label: '다른 자산 평가액', hint: '이 BTC와 현금은 제외. 없으면 0.' },
  { key: 'maxWeightPercent', label: 'BTC 최대 비중 · %', hint: '등록한 총자산 중 BTC 비중 상한.' },
  { key: 'lossBudget', label: '매매 물량 손실 한도', hint: '기준가격부터 손실 제한가까지의 한도. 장기 물량 제외.' },
  { key: 'feePercent', label: '편도 수수료율 · %', hint: '본인 거래 수수료. 매수·매도에 동일 적용.' },
]
const levels: { key: DecimalField; label: string; hint: string }[] = [
  { key: 'buyBelow', label: '추매 검토 상한 가격', hint: '이 가격 이하 + 회복·위험·한도 조건 충족 시 검토.' },
  { key: 'takeProfit', label: '매매 물량 익절 가격', hint: '이 가격 이상이면 일부 익절 검토.' },
  { key: 'stopLoss', label: '매매 물량 손실 제한 가격', hint: '이 가격 이하이면 손실 제한 조건 표시. 실시간 손절 주문은 아님.' },
]
function changeVenue(event: Event) {
  form.value = emptyPlan((event.target as HTMLSelectElement).value as PlanForm['provider'])
  notice.value = '통화 혼동을 막기 위해 입력란을 비웠어요. 새 시장의 수량과 금액을 입력한 뒤 저장해 주세요.'
}
function requestId() {
  const bytes = crypto.getRandomValues(new Uint8Array(16))
  bytes[6] = (bytes[6]! & 15) | 64; bytes[8] = (bytes[8]! & 63) | 128
  const s = Array.from(bytes, b => b.toString(16).padStart(2, '0')).join('')
  return s.slice(0,8)+'-'+s.slice(8,12)+'-'+s.slice(12,16)+'-'+s.slice(16,20)+'-'+s.slice(20)
}
async function api(path = '', method = 'GET', body?: unknown) {
  const headers: Record<string,string> = { 'X-Investment-Account': String(props.accountId) }
  if (method !== 'GET') {
    const response = await fetch('/api/v1/auth/csrf', { cache: 'no-store', signal: controller!.signal })
    if (!response.ok) throw new Error('보안 토큰을 불러오지 못했어요.')
    const token = await response.json()
    if (typeof token.headerName !== 'string' || typeof token.token !== 'string') throw new Error('보안 토큰을 확인하지 못했어요.')
    headers[token.headerName] = token.token; headers['Content-Type'] = 'application/json'
  }
  const response = await fetch('/api/me/investment' + path, { method, headers, cache: 'no-store', signal: controller!.signal, ...(body === undefined ? {} : { body: JSON.stringify(body) }) })
  if ([401,403,412].includes(response.status)) { if (!disposed) { feed.value = null; decision.value = null; form.value = emptyPlan(); emit('expired') }; throw new Error('로그인 계정을 다시 확인해 주세요.') }
  if (response.status === 409) throw new Error('다른 화면에서 투자 기준이 변경됐어요. 입력값을 확인한 후 ‘저장 기준 다시 불러오기’를 눌러 주세요.')
  if (response.status === 429) { pendingRequest = null; throw new Error('같은 기준의 판단은 1분 간격으로 저장할 수 있어요. 잠시 후 다시 평가해 주세요.') }
  if (!response.ok) {
    const value = await response.json().catch(() => null)
    throw new Error(response.status === 400 && typeof value?.message === 'string' ? value.message : '요청을 완료하지 못했어요. 연결을 확인하고 다시 시도해 주세요.')
  }
  return response.json()
}
async function perform(action: () => Promise<void>) {
  if (busy.value || disposed) return
  busy.value = true; error.value = ''; notice.value = ''; controller = new AbortController()
  try { await action() } catch (e) { if (!disposed) error.value = e instanceof Error ? e.message : '요청 처리 중 문제가 발생했어요.' }
  finally { if (!disposed) busy.value = false }
}
async function refreshFeed(reset: boolean) {
  const next = parseInvestmentFeed(await api(), props.accountId)
  if (disposed) return
  feed.value = next
  if (reset) { form.value = next.plan ? planForm(next.plan.values) : emptyPlan(); editing.value = !next.plan; pendingRequest = null; decision.value = null }
}
function load() { return perform(() => refreshFeed(true)) }
function save() { return perform(async () => {
  const next = parseInvestmentFeed(await api('', 'PUT', planPayload(form.value, feed.value?.plan?.revision ?? 0)), props.accountId)
  if (disposed) return
  feed.value = next; form.value = planForm(next.plan!.values); editing.value = false; pendingRequest = null; decision.value = null
  notice.value = '투자 기준을 저장했어요. ‘현재 기준으로 판단 저장’을 누르면 당시 근거와 함께 기록해요.'
}) }
function evaluate() { return perform(async () => {
  const revision = feed.value?.plan?.revision
  if (!revision || dirty.value) throw new Error('입력한 기준을 먼저 저장해 주세요.')
  if (!pendingRequest || pendingRequest.revision !== revision) pendingRequest = { revision, id: requestId() }
  const next = parseInvestmentDecision(await api('/evaluate','POST',{ revision, requestId: pendingRequest.id }),props.accountId,revision)
  if (disposed) return
  decision.value = next; historical.value = false; pendingRequest = null; now.value = Date.now()
  notice.value = '판단을 기록했어요. 실제 거래한 뒤에는 보유 수량과 현금을 직접 수정해 주세요.'
  await refreshFeed(false)
}) }
function openHistory(id: string) { return perform(async () => {
  const next = parseInvestmentDecision(await api('/history/' + encodeURIComponent(id)),props.accountId)
  if (!disposed) { decision.value = next; historical.value = true; notice.value = '선택한 기록의 당시 기준과 근거를 보고 있어요.' }
}) }
onMounted(() => { void load(); timer = setInterval(() => now.value = Date.now(), 15_000) })
onBeforeUnmount(() => { disposed = true; controller?.abort(); if (timer) clearInterval(timer) })
</script>
<template>
  <section class="investment-page panel" aria-labelledby="investment-title">
    <header class="research-heading"><div><span class="eyebrow">MY BTC PLAN · 장기와 매매를 따로</span><h2 id="investment-title">내 투자 판단</h2><p>보유 기준을 저장하고, 장기 유지·추가 매수·매매 물량 매도를 각각 확인해요.</p></div></header>
    <h2>내 보유 물량으로 판단하기</h2>
    <p class="investment-market-note">내 보유량과 저장한 가격·위험 기준을 별도로 적용해요. 시장 분석은 상단의 ‘추세 방향 규칙’·‘매매 시점 규칙’·‘두 규칙 비교’ 탭에서 확인해요. 개인 판단은 두 규칙을 자동 합산한 결과가 아니며, 매매 시점 규칙은 아직 직접 연결하지 않았어요.</p>
    <p class="investment-intro">첫 버전은 BTC 한 시장을 지원해요. 개인 가격 판단은 <strong>4시간 마감 종가</strong> 기준이고, 버튼을 누를 때 기록돼요. 보유량·현금은 직접 입력하며 주문을 실행하지 않아요.</p>
    <p role="status" aria-live="polite">{{ busy ? '처리 중…' : notice }}</p><p v-if="error" class="research-warning" role="alert">{{ error }}</p>
    <div class="investment-actions"><button type="button" :disabled="busy || !feed?.plan || dirty" @click="evaluate">현재 기준으로 판단 저장</button><span v-if="feed?.plan">저장 기준 {{feed.plan.revision}}번 · 장기 {{feed.plan.values.coreQuantity}} BTC / 매매 {{feed.plan.values.tradingQuantity}} BTC</span></div>
    <InvestmentDecisionView v-if="decision" :decision="decision" :historical="historical" :stale="stale" />
    <details :open="editing" class="investment-plan-editor" @toggle="editing = ($event.target as HTMLDetailsElement).open"><summary>{{ feed?.plan ? '내 보유량·투자 기준 수정' : '내 보유량·투자 기준 입력' }}{{dirty ? ' · 저장 전' : ''}}</summary>
    <button type="button" :disabled="busy" @click="load">저장 기준 다시 불러오기{{ dirty && feed?.plan ? ' · 작성 중 입력을 되돌려요' : '' }}</button>
    <form class="investment-form" @submit.prevent="save">
      <fieldset :disabled="busy || !feed">
        <legend>1. 내 BTC 보유 기준</legend>
        <label>거래소 · 기준 통화<select :value="form.provider" @change="changeVenue"><option value="UPBIT">Upbit · KRW-BTC · 원화</option><option value="BINANCE_SPOT">Binance 현물 · BTCUSDT · USDT</option></select><small>시장을 바꾸면 입력값을 비워요. 자동 환산하지 않아요.</small></label>
        <p>수량은 BTC, 아래 금액은 모두 <strong>{{ currency }}</strong>예요. 빈칸은 미설정, 0은 없음으로 구분해요.</p>
        <div class="investment-fields"><label v-for="field in holdings" :key="field.key">{{ field.label }}<input v-model="form[field.key]" inputmode="decimal" autocomplete="off" :required="field.required" :aria-label="field.label"><small>{{ field.hint }}</small></label></div>
      </fieldset>
      <fieldset :disabled="busy || !feed"><legend>2. 추가 투입 한도</legend><p>이 항목과 손실 제한 가격을 모두 입력하면 현금·비중·매매 손실 한도에서 추가 가능한 최대값을 계산해요.</p>
        <div class="investment-fields"><label v-for="field in capacityFields" :key="field.key">{{ field.label }}<input v-model="form[field.key]" inputmode="decimal" autocomplete="off" :aria-label="field.label"><small>{{ field.hint }}</small></label></div>
      </fieldset>
      <fieldset :disabled="busy || !feed"><legend>3. 내가 정한 가격 조건</legend><p>입력값은 본인의 계획이에요. 프로그램이 수익성을 검증한 추천 가격은 아니에요.</p>
        <div class="investment-fields"><label v-for="field in levels" :key="field.key">{{ field.label }}<input v-model="form[field.key]" inputmode="decimal" autocomplete="off" :aria-label="field.label"><small>{{ field.hint }}</small></label></div>
        <label>장기 보유 이유·재검토 조건<textarea v-model="form.thesis" maxlength="500" rows="3" placeholder="내가 장기 보유하는 이유와 다시 확인할 조건을 적어 주세요."></textarea><small>메모 내용은 자동 해석하거나 AI로 전송하지 않아요.</small></label>
        <label>장기 보유 재검토 날짜 · 선택<input v-model="form.reviewDate" type="date"><small>한국 날짜 기준. 날짜가 오면 재검토할 항목으로 표시해요.</small></label>
      </fieldset>
      <div class="investment-actions"><button type="submit" :disabled="busy || !feed || !dirty">투자 기준 저장</button><span>{{ dirty ? '아직 저장하지 않은 입력이 있어요.' : '기준 ' + feed?.plan?.revision + '번 · ' + timestamp(feed?.plan?.updatedAt) }}</span></div>
    </form>
    </details>
    <div v-if="!decision" class="research-empty"><strong>{{ feed?.plan ? '저장된 기준으로 판단을 남겨보세요.' : '장기·매매 물량부터 각각 입력해 주세요.' }}</strong><p>미보유 물량은 0으로 입력할 수 있어요. 가격·위험 기준이 부족한 항목은 대기·보류로 표시해요.</p></div>
    <section class="investment-history" aria-labelledby="investment-history-title"><h3 id="investment-history-title">최근 판단 기록</h3><p>최근 20건을 표시해요. 투자 기준을 바꿔도 과거 기록의 기준과 결과는 유지돼요.</p>
      <p v-if="!feed?.history.length">아직 저장한 판단이 없어요.</p>
      <ol><li v-for="item in feed?.history ?? []" :key="item.id"><button type="button" :disabled="busy" @click="openHistory(item.id)"><strong>{{ timestamp(item.evaluatedAt) }}</strong> · {{ item.market }} · 기준 {{ item.planRevision }}번<br>{{ item.core }} / {{ item.buy }} / {{ item.sell }}<small>{{ item.changes.join(' ') }}</small></button></li></ol>
    </section>
  </section>
</template>
