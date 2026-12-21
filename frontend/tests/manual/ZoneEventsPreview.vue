<script setup lang="ts">
import { nextTick, onMounted, onUnmounted, ref, watch } from 'vue'
import ZoneEvents from '../../src/components/ZoneEvents.vue'
import type { ZoneEvent } from '../../src/zoneEvents'

const root = ref<HTMLElement | null>(null)
const previewWidth = ref('fluid')
const actionNote = ref('‘근거 보기’ 버튼은 이 검증 페이지 안에서만 동작해요.')
const pageWidth = ref({ client: 0, scroll: 0 })
interface Measurement {
  name: string; heading: string; background: string; color: string; client: number; scroll: number
  headerHeight: number; headerPadding: string; headerBackground: string; headerColor: string
  buttonBackground: string; buttonColor: string; buttonWidth: number | null
}
const measurements = ref<Measurement[]>([])
let active = true

const base: ZoneEvent = {
  id: 'fixture-support-confirmed', zoneId: 'fixture-zone-support', zoneVersion: 'fixture-zone-v1', ruleVersion: 'fixture-event-v1',
  provider: 'BINANCE_SPOT', symbol: 'BTCUSDT', timeframe: '4h', type: 'SUPPORT', lower: 98500.25, upper: 99250.75,
  firstPivotTime: '2026-09-01T00:00:00Z', pivotConfirmedAt: '2026-09-02T00:00:00Z',
  crossingCandleOpenTime: '2026-09-08T20:00:00Z', crossingClose: 98123.45, occurredAt: '2026-09-09T00:00:00Z',
  evidenceAvailableAt: '2026-09-09T04:00:01Z', firstDetectedAt: '2026-09-09T04:00:05Z', historicalReconstruction: true,
  state: 'CONFIRMED', confirmedAt: '2026-09-09T04:00:00Z', invalidatedAt: null, expiredAt: null,
  evaluatedThrough: '2026-09-09T04:00:00Z', quality: 'READY',
  explanation: '가상 자료: 지지 구간 아래에서 캔들이 마감했고, 바로 다음 캔들도 경계 아래에서 마감했습니다. 실제 투자 판단이 아닙니다.',
}
const events: ZoneEvent[] = [
  base,
  { ...base, id: 'fixture-resistance-break', zoneId: 'fixture-zone-resistance', type: 'RESISTANCE', lower: 105000, upper: 105750,
    crossingClose: 106000, state: 'BREAK', confirmedAt: null, historicalReconstruction: false,
    explanation: '가상 자료: 저항 구간 위에서 첫 캔들이 마감했습니다. 다음 봉을 확인하기 전이며 실제 매매 신호가 아닙니다.' },
  { ...base, id: 'fixture-support-return', state: 'INVALIDATED', occurredAt: '2026-09-08T00:00:00Z', invalidatedAt: '2026-09-08T08:00:00Z',
    explanation: '가상 자료: 지지 경계 안쪽으로 돌아온 상태입니다. 과거 기록을 확인하기 위한 종료 사례입니다.' },
]
const partial: ZoneEvent[] = [{ ...base, id: 'fixture-partial', quality: 'MISSING_CANDLES',
  explanation: '가상 자료: 일부 시간대 봉이 없어 현재 사건 상태의 근거를 충분히 확인하지 못했습니다.' }]

function measure() {
  if (!active || !root.value) return
  measurements.value = [...root.value.querySelectorAll<HTMLElement>('[data-fixture-case]')].flatMap(container => {
    const panel = container.querySelector<HTMLElement>('.zone-events')
    if (!panel) return []
    const header = panel.firstElementChild as HTMLElement | null
    const button = header?.querySelector<HTMLElement>('button')
    const panelStyle = getComputedStyle(panel)
    const headerStyle = header ? getComputedStyle(header) : null
    const buttonStyle = button ? getComputedStyle(button) : null
    return [{ name: container.dataset.fixtureCase ?? '검증 사례', heading: header?.querySelector('strong')?.textContent?.trim() ?? header?.textContent?.trim() ?? '제목 없음',
      background: panelStyle.backgroundColor, color: panelStyle.color, client: panel.clientWidth, scroll: panel.scrollWidth,
      headerHeight: Math.round(header?.getBoundingClientRect().height ?? 0), headerPadding: headerStyle?.padding ?? '미제공',
      headerBackground: headerStyle?.backgroundColor ?? '미제공', headerColor: headerStyle?.color ?? '미제공',
      buttonBackground: buttonStyle?.backgroundColor ?? '버튼 없음', buttonColor: buttonStyle?.color ?? '버튼 없음',
      buttonWidth: button ? Math.round(button.getBoundingClientRect().width) : null }]
  })
  pageWidth.value = { client: document.documentElement.clientWidth, scroll: document.documentElement.scrollWidth }
}
async function remeasure() { await nextTick(); measure() }
function detailsClicked() { actionNote.value = '가상 ‘근거 보기’ 동작 확인 완료 · 아래 상세 사례를 확인해 주세요.' }
watch(previewWidth, remeasure)
onMounted(async () => {
  window.addEventListener('resize', remeasure)
  await nextTick()
  measure()
  await document.fonts.ready
  await remeasure()
})
onUnmounted(() => { active = false; window.removeEventListener('resize', remeasure) })
</script>

<template>
  <main ref="root" class="zone-preview">
    <div class="fixture-intro">
      <span>개발용 · 가상 자료</span><h1>지지·저항 사건 화면 검증</h1>
      <p>실제 ZoneEvents 컴포넌트의 색상·제목·좁은 폭을 확인해요. API·로그인·DB에 접근하지 않으며 모달을 자동으로 열지 않아요.</p>
      <div class="fixture-controls">
        <label>사례 영역 너비 <select v-model="previewWidth"><option value="fluid">현재 화면에 맞춤</option><option value="375">375px 좁은 영역</option><option value="320">320px 좁은 영역</option></select></label>
        <button type="button" @click="remeasure">현재 스타일 다시 측정</button>
      </div>
      <p class="fixture-note">좁은 영역 선택은 컨테이너 폭 검증이에요. 실제 모바일 미디어 조건은 브라우저 창을 320px 또는 375px로 줄여 확인하세요.</p>
      <p role="status">{{ actionNote }}</p>
    </div>

    <div class="fixture-stage" :style="{ width: previewWidth === 'fluid' ? '100%' : previewWidth + 'px' }">
      <section data-fixture-case="대시보드 compact" class="fixture-case">
        <h2>대시보드 · 요약</h2>
        <ZoneEvents :events="events" quality="READY" unit="USDT" compact @details="detailsClicked" />
      </section>
      <section data-fixture-case="indicator-dialog 안 상세" class="fixture-case">
        <h2>상세 · 기존 팝업 표면</h2>
        <section class="indicator-dialog fixture-dialog-surface" aria-label="가상 Zone 상세 표면">
          <header><div><span>가상 상세 헤더</span><h2>지지·저항 사건 근거</h2></div></header>
          <div class="fixture-detail-body"><ZoneEvents :events="events" quality="READY" unit="USDT" /></div>
        </section>
      </section>
      <section data-fixture-case="READY 빈 목록" class="fixture-case">
        <h2>정상 조회 · 기록된 사건 없음</h2>
        <ZoneEvents :events="[]" quality="READY" unit="USDT" compact @details="detailsClicked" />
      </section>
      <section data-fixture-case="PARTIAL 일부 근거 부족" class="fixture-case">
        <h2>일부 근거 확인 필요</h2>
        <ZoneEvents :events="partial" quality="PARTIAL" :warnings="['가상 자료: 일부 기간의 마감된 캔들이 누락되어 사건 기록이 완전하지 않을 수 있어요.']" unit="USDT" compact @details="detailsClicked" />
      </section>
      <section data-fixture-case="ERROR 조회 실패" class="fixture-case">
        <h2>사건 조회 실패</h2>
        <ZoneEvents :events="[]" quality="ERROR" :warnings="['가상 오류: 저장된 사건 기록을 조회하지 못했어요. 사건이 없었다는 뜻은 아니에요.']" unit="USDT" compact @details="detailsClicked" />
      </section>
    </div>

    <section class="fixture-measurements" aria-labelledby="measurements-title">
      <h2 id="measurements-title">현재 DOM 측정</h2>
      <p role="status">페이지 폭 {{ pageWidth.client }}px / 내용 폭 {{ pageWidth.scroll }}px · {{ pageWidth.scroll > pageWidth.client + 1 ? '가로 넘침 확인 필요' : '페이지 가로 넘침 없음' }}</p>
      <div class="measurement-grid"><article v-for="item in measurements" :key="item.name">
        <h3>{{ item.name }}</h3><p>{{ item.heading }}</p>
        <dl>
          <div><dt>컴포넌트 배경 / 글자</dt><dd>{{ item.background }} / {{ item.color }}</dd></div>
          <div><dt>컴포넌트 폭 / 내용 폭</dt><dd>{{ item.client }}px / {{ item.scroll }}px · {{ item.scroll > item.client + 1 ? '가로 넘침' : '넘침 없음' }}</dd></div>
          <div><dt>내부 제목 높이 / 여백</dt><dd>{{ item.headerHeight }}px / {{ item.headerPadding }}</dd></div>
          <div><dt>내부 제목 배경 / 글자</dt><dd>{{ item.headerBackground }} / {{ item.headerColor }}</dd></div>
          <div><dt>근거 버튼 배경 / 글자</dt><dd>{{ item.buttonBackground }} / {{ item.buttonColor }}</dd></div>
          <div><dt>근거 버튼 폭</dt><dd>{{ item.buttonWidth === null ? '버튼 없음' : item.buttonWidth + 'px' }}</dd></div>
        </dl>
      </article></div>
    </section>
  </main>
</template>

<style scoped>
.zone-preview { width: min(1100px, calc(100% - 24px)); margin: 0 auto; padding: 20px 0 36px; color: var(--muted); font-size: .875rem; }
.fixture-intro>span { color: var(--mint); font-size: .8125rem; }
h1 { margin: 6px 0 10px; font-size: 1.5rem; color: #edf5ef; }
h2 { margin: 0 0 8px; font-size: 1rem; color: #e7f4ec; }
h3 { margin: 0; font-size: .875rem; color: #e7f4ec; }
p { margin: 7px 0; }
.fixture-controls { display: flex; align-items: center; flex-wrap: wrap; gap: 8px 12px; margin: 12px 0; }
.fixture-controls label { display: flex; align-items: center; flex-wrap: wrap; gap: 6px; }
.fixture-controls :is(select, button) { min-width: 0; max-width: 100%; border: 1px solid var(--line); border-radius: 4px; background: #14271e; color: #e3f1e8; padding: 6px 9px; font: inherit; }
.fixture-note { font-size: .8125rem; }
.fixture-stage { max-width: 100%; min-width: 0; margin: 24px 0; }
.fixture-case { min-width: 0; margin: 20px 0; }
.fixture-dialog-surface { width: 100%; max-height: none; padding: 0; overflow: visible; }
.fixture-dialog-surface>header { padding: 14px 16px; }
.fixture-dialog-surface>header h2 { margin-top: 5px; font-size: 1rem; }
.fixture-detail-body { min-width: 0; padding: 0 10px; }
.fixture-measurements { margin-top: 24px; padding-top: 16px; border-top: 1px solid var(--line); }
.measurement-grid { display: grid; grid-template-columns: repeat(2, minmax(0, 1fr)); gap: 12px; margin-top: 12px; }
.measurement-grid>article { min-width: 0; padding: 12px; border: 1px solid var(--line); border-radius: 6px; background: #102018; font-size: .8125rem; }
.zone-preview :is(h1, h2, h3, p, dt, dd) { word-break: keep-all; overflow-wrap: anywhere; }
dl { margin: 8px 0 0; }
dl>div { margin: 6px 0; }
dt { color: #b2cabb; }
dd { margin: 2px 0 0; }
@media(max-width:650px) { .measurement-grid { grid-template-columns: minmax(0,1fr); } .zone-preview { width: calc(100% - 16px); } }
</style>
