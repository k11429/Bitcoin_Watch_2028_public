<script setup lang="ts">
import { computed, onMounted, onUnmounted, ref } from 'vue'
import HelpHint from './HelpHint.vue'
import { parseSentiment, sentimentClass, sentimentStatus, sentimentSource, sentimentTime, sentimentBars, sentimentHelp, pointChange, changeReason } from '../cryptoSentiment'
import type { SentimentReport } from '../cryptoSentiment'

const data = ref<SentimentReport | null>(null)
const detail = ref<SentimentReport | null>(null)
const failed = ref(false)
const loading = ref(false)
const dialog = ref<HTMLDialogElement | null>(null)
const trigger = ref<HTMLButtonElement | null>(null)
const bars = computed(() => detail.value ? sentimentBars(detail.value) : [])
const historyNewestFirst = computed(() => [...(detail.value?.history ?? [])].reverse())
let active = true
let timer: number | undefined
let abort: AbortController | undefined
async function load() {
  if (loading.value) return
  loading.value = true
  abort = new AbortController()
  try {
    const response = await fetch('/api/v1/market/crypto-sentiment', { signal: abort.signal })
    if (!response.ok) throw new Error('Unavailable')
    const result = parseSentiment(await response.json())
    if (active) { data.value = result; failed.value = false }
  } catch { if (active) { failed.value = true; data.value = null } }
  finally { if (active) loading.value = false }
}
function open() { detail.value = data.value; dialog.value?.showModal() }
function close() { dialog.value?.close(); trigger.value?.focus() }
onMounted(() => { void load(); timer = window.setInterval(() => { void load() }, 60_000) })
onUnmounted(() => { active = false; abort?.abort(); window.clearInterval(timer); dialog.value?.close() })
</script>

<template>
  <section class="sentiment-strip" aria-label="가상자산 시장 심리 참고">
    <button ref="trigger" class="sentiment-open" type="button" aria-haspopup="dialog" @click="open">
      <span>가상자산 공포·탐욕 <span aria-hidden="true">ⓘ</span></span>
      <strong v-if="data?.latest">{{ data.status !== 'READY' ? '마지막 저장값 ' : '' }}{{ data.latest.value }}<small>/100 · {{ sentimentClass(data.latest.classification) }}</small></strong>
      <span v-else>{{ failed ? '조회 확인 필요' : sentimentStatus(data?.status ?? 'WAITING') }}</span>
    </button>
    <span v-if="data?.status === 'READY'" class="strip-changes">전일 {{ pointChange(data.changes[0]!.points) }} · 7일 {{ pointChange(data.changes[1]!.points) }}</span>
    <span v-else-if="data?.latest" class="unavailable">{{ sentimentStatus(data.status) }}</span>
    <small>BTC 대상 · 점수 미반영 · <a :href="sentimentSource" target="_blank" rel="noopener noreferrer">Alternative.me ↗</a></small>
  </section>
  <Teleport to="body">
    <dialog ref="dialog" class="sentiment-dialog" aria-labelledby="sentiment-title" @cancel.prevent="close">
      <header><div><span>가상자산 시장 심리 · BTC 참고 지표</span><h2 id="sentiment-title">공포·탐욕 지수</h2></div><button type="button" autofocus aria-label="공포·탐욕 설명 닫기" @click="close">×</button></header>
      <div class="sentiment-body">
        <p v-if="!detail" role="status">{{ failed ? '서버 응답을 확인하지 못했어요. 창을 닫고 잠시 후 다시 열어주세요.' : '첫 자료를 수집하고 있어요. 잠시 후 다시 열어주세요.' }}</p>
        <template v-else>
          <div class="sentiment-headline"><div><span>{{ detail.status === 'READY' ? '현재 원천 점수' : '마지막 저장값 · 현재 해석 보류' }}</span><p class="score">{{ detail.latest?.value ?? '—' }}<small> / 100</small></p></div><div><strong>{{ detail.latest ? sentimentClass(detail.latest.classification) : '자료 없음' }}</strong><p :class="{ unavailable: detail.status !== 'READY' }">{{ sentimentStatus(detail.status) }}</p></div></div>
          <div v-if="detail.latest" class="sentiment-meter" role="img" :aria-label="`0은 극단적 공포, 100은 극단적 탐욕. 마지막 점수 ${detail.latest.value}`"><span :style="{ left: `${detail.latest.value}%` }" /></div>
          <div class="meter-labels"><span>0 · 극단적 공포</span><span>100 · 극단적 탐욕</span></div>
          <p class="reference-note">Regime·Signal·근거 확보율에 합산하지 않는 참고 자료예요. 알트 개별 심리나 매매 성공 확률은 아니에요.</p>
          <p v-if="detail.error" class="unavailable" role="status">{{ detail.error }}</p>
          <p v-if="detail.status === 'STALE'" class="unavailable">원천 기준이 48시간 또는 수신 확인이 12시간을 넘었어요. 이전 값을 현재 정상 자료로 해석하지 않아요.</p>
          <div class="sentiment-changes"><article v-for="change in detail.changes" :key="change.days"><span>{{ change.days === 1 ? '전일' : `${change.days}일 전` }} 대비</span><strong>{{ pointChange(change.points) }}</strong><small>{{ changeReason(change) }}</small><HelpHint v-if="change.status === 'READY'" label="비교 근거" :text="`원천 UTC 날짜 기준 양 끝 값의 차이예요.\n\n기준 ${sentimentTime(change.baselineAt)} · ${change.baselineValue}점 → 최신 ${sentimentTime(detail.latest?.at)} · ${detail.latest?.value}점\n\n점수 차이이며 % 수익률이 아니에요. 중간의 모든 날짜가 있다는 뜻도 아니에요.`" /></article></div>
          <section class="sentiment-history" aria-label="최근 30일 점수 흐름"><h3>최근 30일 흐름 <small>막대 높이 0~100 · 빈 칸은 자료 없음</small></h3><div class="history-bars" role="img" aria-label="최근 30일 점수 막대. 정확한 날짜별 수치는 아래 날짜별 원천 점수에서 확인할 수 있어요."><span v-for="bar in bars" :key="bar.day" class="bar-column" :title="`${bar.day} UTC: ${bar.point?.value ?? '자료 없음'}`"><i v-if="bar.point" :style="{ height: `${Math.max(1, bar.point.value)}%` }" /><i v-else class="missing" /></span></div><p class="averages">7일 평균 <strong>{{ detail.average7d ?? '자료 부족/보류' }}</strong> · 30일 평균 <strong>{{ detail.average30d ?? '자료 부족/보류' }}</strong></p></section>
          <dl class="sentiment-times"><div><dt>원천 기준 시각</dt><dd>{{ sentimentTime(detail.latest?.at) }}</dd></div><div><dt>실제 수신</dt><dd>{{ sentimentTime(detail.receivedAt) }}</dd></div><div><dt>최근 수집 시도</dt><dd>{{ sentimentTime(detail.lastAttemptAt) }}</dd></div><div><dt>다음 수집 예정</dt><dd>{{ sentimentTime(detail.nextAttemptAt) }}</dd></div></dl>
          <p>최근 원천 응답 {{ detail.availableDays }}일치 · 일별 지표를 6시간마다 확인해요. 실패 시 15분 후 재시도하며 원천 제공 범위 내 최근 최대 366개 일별 자료를 보충해요.</p>
          <details><summary>날짜별 원천 점수 · 최근 31일</summary><table><thead><tr><th>원천 날짜 (UTC)</th><th>점수</th><th>원천 분류</th></tr></thead><tbody><tr v-for="point in historyNewestFirst" :key="point.at"><td>{{ point.at.slice(0,10) }}</td><td>{{ point.value }}</td><td>{{ sentimentClass(point.classification) }}</td></tr></tbody></table></details>
        </template>
        <details><summary>지표의 의미·산출 방식과 한계</summary><section class="sentiment-help"><h3>지표 읽는 방법</h3><div v-for="section in sentimentHelp" :key="section.title"><h4>{{ section.title }}</h4><p>{{ section.body }}</p></div></section></details>
        <p>원천 날짜와 실제 최초 공개 시각은 같다고 가정하지 않아요. 과거 자료를 지금 가져온 것은 당시 알고 있었다는 뜻이 아니며 백테스트에 소급 반영하지 않아요.</p>
        <a :href="sentimentSource" target="_blank" rel="noopener noreferrer">데이터 출처: Alternative.me · 정의 및 원천 이력 ↗</a>
      </div>
    </dialog>
  </Teleport>
</template>

<style scoped>
.sentiment-strip { display: flex; flex-wrap: wrap; align-items: center; gap: 8px 18px; padding: 10px 14px; border-top: 1px solid var(--line); color: var(--muted); font-size: 14px; }
.sentiment-open { display: flex; flex-wrap: wrap; align-items: center; gap: 8px 14px; border: 0; background: transparent; color: inherit; padding: 3px 0; font: inherit; cursor: pointer; text-align: left; }
.sentiment-open strong { color: #eef7f1; font-size: 19px; }.sentiment-open small { font-size: 14px; margin-left: 5px; }.sentiment-strip>small { margin-left: auto; font-size: 13px; }
a, summary { color: var(--mint, #83f7bc); }button:focus-visible,summary:focus-visible { outline: 2px solid var(--mint); outline-offset: 3px; }
.sentiment-dialog { box-sizing: border-box; width: min(780px,calc(100% - 24px)); max-height: 88dvh; margin: auto; padding: 0; border: 1px solid #405b4e; border-radius: 14px; background: #0d2118; color: #d7e4dd; overflow-y: auto; font-size: 14px; line-height: 1.6; word-break: keep-all; overflow-wrap: anywhere; }
.sentiment-dialog::backdrop { background: #000b; }.sentiment-dialog header { display: flex; align-items: center; justify-content: space-between; gap: 10px; position: sticky; top: 0; z-index: 2; padding: 15px 20px; background: #10281d; border-bottom: 1px solid #304b3d; }.sentiment-dialog header span { font-size: 13px; color: #9bc4af; }.sentiment-dialog h2 { font-size: 23px; margin: 3px 0 0; }.sentiment-dialog header button { width: 40px; height: 40px; flex-shrink: 0; color: #d7e4dd; border: 1px solid #405b4e; background: transparent; font-size: 28px; cursor: pointer; }
.sentiment-body { padding: 18px 20px; }.sentiment-body p { margin: 7px 0 12px; }.sentiment-headline { display: flex; align-items: center; justify-content: space-between; gap: 14px; }.sentiment-headline strong { font-size: 20px; }.score { font-size: 38px; line-height: 1.2; font-weight: 650; color: #eef7f1; }.score small { font-size: 17px; font-weight: 400; color: #a4c7b5; }
.sentiment-meter { position: relative; height: 8px; margin: 10px 5px 6px; border-radius: 8px; background: linear-gradient(90deg,#a96253,#c39f55,#a6b17b,#74b295,#509781); }.sentiment-meter span { position: absolute; top: -4px; height: 16px; width: 5px; background: white; border-radius: 2px; transform: translateX(-50%); box-shadow: 0 0 0 2px #0d2118; }.meter-labels { display: flex; justify-content: space-between; font-size: 12px; color: #a4c7b5; }.reference-note { padding: 10px 12px; border-left: 3px solid #6da58a; background: #ffffff05; }
.sentiment-changes { display: grid; grid-template-columns: repeat(3,minmax(0,1fr)); gap: 10px; margin: 15px 0; }.sentiment-changes article { display: flex; flex-direction: column; padding: 10px; border: 1px solid #304b3d; border-radius: 8px; }.sentiment-changes strong { font-size: 22px; color: #eef7f1; }.sentiment-changes small { font-size: 12px; }.sentiment-history h3,.sentiment-help h3 { font-size: 16px; margin: 14px 0 8px; }.sentiment-history h3 small { display: inline-block; font-size: 12px; font-weight: 400; color: #a4c7b5; }
.history-bars { display: flex; gap: 3px; height: 72px; border-bottom: 1px solid #405b4e; }.bar-column { flex: 1; height: 100%; display: flex; align-items: end; min-width: 0; }.bar-column i { width: 100%; border-radius: 2px 2px 0 0; background: #83b69c; }.bar-column i.missing { height: 3px; background: #b89657; }.averages { font-size: 13px; }.sentiment-times { display: grid; grid-template-columns: repeat(2,minmax(0,1fr)); gap: 6px 18px; font-size: 13px; }.sentiment-times>div { display: flex; flex-wrap: wrap; justify-content: space-between; gap: 3px 10px; }.sentiment-times dd { margin: 0; }.sentiment-times dt { color: #a4c7b5; }
.sentiment-help { display: grid; grid-template-columns: repeat(2,minmax(0,1fr)); gap: 5px 18px; border-top: 1px solid #304b3d; margin-top: 16px; }.sentiment-help h3 { grid-column: 1/-1; }.sentiment-help h4 { margin: 0; color: #a4c7b5; font-size: 13px; }.sentiment-help p { font-size: 13px; }.unavailable { color: #e0b66b; }details { font-size: 13px; }summary { cursor: pointer; }table { width: 100%; border-collapse: collapse; }th,td { padding: 5px; text-align: left; border-bottom: 1px solid #304b3d; }
@media(max-width:540px) { .sentiment-strip>small { margin-left: 0; }.sentiment-body { padding: 14px; }.sentiment-changes { gap: 6px; }.sentiment-changes article { padding: 8px 6px; }.sentiment-help,.sentiment-times { grid-template-columns: 1fr; }.sentiment-headline strong { font-size: 18px; } }
</style>
