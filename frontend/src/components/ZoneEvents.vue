<script setup lang="ts">
import { computed } from 'vue'
import { visibleZoneEvents, zoneEventLabel, zoneEventQualityLabel, zoneEventExplanation, type ZoneEvent } from '../zoneEvents'

const props = withDefaults(defineProps<{
  events?: ZoneEvent[]; quality?: string; warnings?: string[]; unit: string; compact?: boolean
}>(), { events: () => [], quality: 'NOT_EVALUATED', warnings: () => [], compact: false })
const emit = defineEmits<{ details: [] }>()
const shown = computed(() => visibleZoneEvents(props.events, props.compact ? 2 : 12))
const price = (value: number) => new Intl.NumberFormat('ko-KR', { maximumFractionDigits: 2 }).format(value)
const time = (value: string | null) => value ? new Intl.DateTimeFormat('ko-KR', {
  timeZone: 'Asia/Seoul', month: '2-digit', day: '2-digit', hour: '2-digit', minute: '2-digit',
}).format(new Date(value)) + ' KST' : '—'
</script>

<template>
  <section class="zone-events" :class="{ compact }" aria-label="최근 지지 이탈·저항 돌파">
    <header><strong>{{ zoneEventQualityLabel(quality) }}</strong><button v-if="compact" type="button" @click="emit('details')">근거 보기 →</button></header>
    <p v-if="quality === 'ERROR' || quality === 'UNSUPPORTED'" class="event-problem">{{ zoneEventExplanation(warnings[0] ?? '') }}</p>
    <p v-else-if="quality === 'PARTIAL'" class="event-problem">{{ zoneEventExplanation(warnings[0] ?? '') }} 기록이 비어도 이탈·돌파가 전혀 없었다고 볼 수는 없어요.</p>
    <p v-else-if="!shown.length" class="event-empty">{{ quality === 'INSUFFICIENT_DATA' ? '확인된 고점·저점(Pivot)과 이후 연속으로 마감된 캔들이 더 필요해요.' : '분석 범위에서 기록된 지지 이탈·저항 돌파가 없어요.' }}</p>
    <article v-for="event in shown" :key="event.id" :class="{ inactive: event.state === 'INVALIDATED' || event.state === 'EXPIRED' }">
      <div class="event-heading"><b>{{ zoneEventLabel(event) }}</b><span>{{ event.timeframe }} · {{ time(event.occurredAt) }}</span></div>
      <p>당시 구간 {{ price(event.lower) }} ~ {{ price(event.upper) }} {{ unit }}<template v-if="!compact"> · 첫 이탈·돌파 종가 {{ price(event.crossingClose) }}</template></p>
      <template v-if="!compact">
        <p>{{ zoneEventExplanation(event.explanation) }}</p>
        <dl><div><dt>고점·저점 확인</dt><dd>{{ time(event.pivotConfirmedAt) }}</dd></div><div><dt>2개 캔들 연속 확인</dt><dd>{{ time(event.confirmedAt) }}</dd></div><div><dt>현재 근거 수신 완료</dt><dd>{{ time(event.evidenceAvailableAt) }}</dd></div><div><dt>처음 기록한 시각</dt><dd>{{ time(event.firstDetectedAt) }}</dd></div></dl>
        <small>마감된 캔들으로 확인한 기록이에요. 당시 실시간으로 포착했다는 뜻은 아니에요. 기준 경계는 처음 기록한 뒤 고정하므로 현재 가까운 지지·저항 구간과 다를 수 있어요.</small>
      </template>
    </article>
    <p v-if="!compact" class="event-note">마감된 캔들(Closed candle)은 해당 시간 구간이 끝난 캔들을 뜻해요. 처음 지지 아래나 저항 위에서 마감한 뒤, 바로 다음 봉도 같은 경계 밖에서 마감하는지 확인해요. 경계 안쪽으로 돌아왔다가 다시 넘어야 새 기록으로 남겨요. 추적 범위 종료는 구간 효력이 사라졌다는 뜻이 아니며, 알림·매매 신호도 아니에요.</p>
    <p v-if="events.length > shown.length" class="event-note">{{ events.length }}개 중 {{ shown.length }}개 표시 · 추적 중인 기록 우선</p>
  </section>
</template>

<style scoped>
.zone-events { min-width: 0; border: 1px solid var(--line); background: var(--panel); border-radius: 6px; padding: 12px 14px; margin: 12px 0; color: var(--muted); font-size: var(--text-small); line-height: 1.55; }
.zone-events :is(p, small, b, strong, span, dt, dd) { word-break: keep-all; overflow-wrap: anywhere; }
.zone-events header, .event-heading { display: flex; align-items: center; justify-content: space-between; gap: 8px; flex-wrap: wrap; }
.zone-events>header { padding: 0; border: 0; background: transparent; }
.zone-events header strong { color: #edf4ef; font-size: var(--text-small); font-weight: 600; }
.zone-events header button { width: auto; height: auto; min-height: 24px; padding: 2px 0; border: 0; background: transparent; color: var(--mint); cursor: pointer; font-size: var(--text-caption); }
.zone-events article { padding: 9px 0; border-top: 1px solid var(--line); margin-top: 8px; }
.event-heading b { color: var(--warning); font-size: var(--text-small); font-weight: 600; }
.event-heading span, .zone-events small { font-size: var(--text-caption); color: var(--muted-dark); }
.zone-events p { margin: 4px 0; }
.zone-events dl { display: grid; grid-template-columns: minmax(0, 1fr) minmax(0, 1fr); gap: 5px 14px; margin: 9px 0; font-size: var(--text-caption); }
.zone-events dl div { display: flex; gap: 6px; flex-wrap: wrap; }
.zone-events dt { color: var(--muted-dark); } .zone-events dd { margin: 0; }
.zone-events .inactive .event-heading b { color: var(--muted-dark); }
.event-problem { color: var(--warning); } .event-note, .event-empty { color: var(--muted-dark); font-size: var(--text-caption); }
.compact { margin: 8px 0; padding: 8px 12px; } .compact article { margin-top: 5px; padding: 5px 0 0; }
@media (max-width: 600px) { .zone-events dl { grid-template-columns: 1fr; } }
</style>
