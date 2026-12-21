<script setup lang="ts">
import RecordedIndicatorChanges from './RecordedIndicatorChanges.vue'
import MarketDataEvidence from './MarketDataEvidence.vue'
import { dataQualityLabel } from '../dataQuality'
import { recordedMarketDomains } from '../marketDataEvidence'
import { publicationTime, recordedValue, type PublicationRecord } from '../publicationHistory'
defineProps<{ record: PublicationRecord }>()
</script>

<template>
  <article class="publication-record">
    <div class="recorded-heading"><h4>{{ record.regime.summary }}</h4><span class="recorded-tag">당시 저장 결과</span></div>
    <p class="recorded-meta">평가 {{ publicationTime(record.evaluatedAt) }}<br>발행 {{ publicationTime(record.publishedAt) }} · {{ record.market }}</p>
    <p>{{ dataQualityLabel(record.regime.quality) }} · 당시 데이터 확보율 {{ record.regime.coveragePercent }}% <span class="recorded-meta">({{ record.regime.quality }})</span></p>
    <p class="recorded-meta">과거 기록의 상태예요. 지금의 시세·자료 상태를 나타내지 않아요.</p>
    <section v-if="record.regime.conflicts.length || record.regime.warnings.length" class="recorded-warnings">
      <h5>당시에 저장된 상충 근거·경고·한계</h5>
      <ul><li v-for="(text, i) in record.regime.conflicts" :key="`conflict:${i}`">{{ text }}</li><li v-for="(text, i) in record.regime.warnings" :key="`warning:${i}`">{{ text }}</li></ul>
    </section>
    <details>
      <summary>당시 영역별 근거·판단 보류</summary>
      <section v-for="area in record.regime.areas" :key="area.id" class="recorded-area">
        <h5>{{ area.label }} <span class="recorded-meta">{{ dataQualityLabel(area.quality) }} · {{ area.coveragePercent }}% ({{ area.quality }})</span></h5>
        <p>{{ area.summary }}</p>
        <ul v-if="area.reasons.length"><li v-for="(reason, i) in area.reasons" :key="`${reason.id}:${i}`">{{ reason.text }}</li></ul>
        <p v-else>당시 저장된 개별 근거가 없어요.</p>
        <MarketDataEvidence v-if="area.id === 'CRYPTO' && (area.quality !== 'READY' || area.reasons.length < 4)" :domains="recordedMarketDomains(record.regime.inputs)" historical />
        <p class="recorded-meta">저장된 영역 역할: {{ area.role }}</p>
      </section>
    </details>
    <details><summary>당시 지표 변화·흐름과 보류 사유</summary><RecordedIndicatorChanges :report="record.dynamics" /></details>
    <details>
      <summary>당시 지지 이탈·저항 돌파 사건</summary>
      <p>이후 확인·복귀·정정이 발생해도 이 화면은 발행할 때 저장한 사건 상태를 유지해요.</p>
      <p v-if="!record.inputs.zoneEvents.length">당시에 저장된 사건 조회 범위가 없어요.</p>
      <section v-for="(ledger, index) in record.inputs.zoneEvents" :key="index" class="recorded-area">
        <h5>{{ recordedValue(ledger.scope) }} <span class="recorded-meta">당시 조회 상태 {{ ledger.status }}</span></h5>
        <p class="recorded-meta">당시 사건 평가 {{ publicationTime(ledger.ledgerEvaluatedAt) }}</p><p>{{ ledger.note }}</p>
        <p v-if="!ledger.events.length">{{ ledger.status === 'RECORDED' ? '당시 이 조회 범위에는 저장된 사건이 없어요. 사건이 없었다는 증명은 아니에요.' : '당시 사건 상태를 충분히 확인하지 못했어요. 사건이 없었다는 뜻은 아니에요.' }}</p>
        <details v-for="event in ledger.events" :key="event.id">
          <summary>{{ event.type === 'SUPPORT' ? '지지 이탈' : '저항 돌파' }} · {{ publicationTime(event.occurredAt) }} · 당시 {{ event.state }}</summary>
          <p>{{ event.explanation }}</p>
          <dl>
            <div><dt>당시 사건 상태 / 자료 상태</dt><dd>{{ event.state }} / {{ event.quality }}</dd></div>
            <div><dt>Zone 범위 / 돌파·이탈 종가</dt><dd>{{ recordedValue(event.lower) }} ~ {{ recordedValue(event.upper) }} / {{ recordedValue(event.crossingClose) }}</dd></div>
            <div><dt>사건 시각 / 최초 감지</dt><dd>{{ publicationTime(event.occurredAt) }} / {{ publicationTime(event.firstDetectedAt) }}</dd></div>
            <div><dt>근거 확보 / 평가 종료</dt><dd>{{ publicationTime(event.evidenceAvailableAt) }} / {{ publicationTime(event.evaluatedThrough) }}</dd></div>
            <div><dt>확인 / 복귀 / 추적 종료</dt><dd>{{ publicationTime(event.confirmedAt) }} / {{ publicationTime(event.invalidatedAt) }} / {{ publicationTime(event.expiredAt) }}</dd></div>
            <div><dt>과거 구간 재구성</dt><dd>{{ event.historicalReconstruction ? '예' : '아니오' }}</dd></div>
            <div><dt>사건 / Zone 버전 / 규칙</dt><dd>{{ event.id }} / {{ event.zoneVersion }} / {{ event.ruleVersion }}</dd></div>
          </dl>
        </details>
      </section>
    </details>
    <details>
      <summary>발행 버전·설정·입력 식별자</summary>
      <dl>
        <div><dt>발행 기록</dt><dd>{{ record.id }}</dd></div>
        <div><dt>기록 형식 / 발행 종류</dt><dd>{{ record.schemaVersion }} / {{ record.kind }}</dd></div>
        <div><dt>종합 입력 식별자</dt><dd>{{ record.snapshotId }}</dd></div>
        <div><dt>설정 버전</dt><dd>{{ record.configurationVersion }}</dd></div>
        <div v-for="(value, key) in record.ruleVersions" :key="`rule:${key}`"><dt>{{ key }}</dt><dd>{{ recordedValue(value) }}</dd></div>
      </dl>
      <details><summary>당시 설정</summary><dl><div v-for="(value, key) in record.settings" :key="key"><dt>{{ key }}</dt><dd>{{ recordedValue(value) }}</dd></div></dl></details>
      <p>당시 봉 {{ record.inputs.candles.length }}개 · 수집 실행 {{ record.inputs.collectionRunIds.length }}개 · 관측 버전 {{ record.inputs.observationVersionIds.length }}개</p>
      <details><summary>수집 실행·관측 버전 식별자</summary><p>수집 실행: {{ record.inputs.collectionRunIds.join(' · ') || '저장된 식별자 없음' }}</p><p>관측 버전: {{ record.inputs.observationVersionIds.join(' · ') || '저장된 식별자 없음' }}</p></details>
      <details><summary>저장된 봉 버전 식별자</summary><ul><li v-for="(candle, i) in record.inputs.candles" :key="i">{{ recordedValue(candle.timeframe) }} · {{ recordedValue(candle.versionId) }} · 수신 {{ publicationTime(typeof candle.receivedAt === 'string' ? candle.receivedAt : null) }}</li></ul></details>
    </details>
    <section v-if="record.notes.length" class="recorded-notes"><h5>이 기록의 보존 범위·한계</h5><ul><li v-for="(note, index) in record.notes" :key="index">{{ note }}</li></ul></section>
  </article>
</template>

<style scoped>
.publication-record { min-width: 0; margin-top: 12px; padding-top: 12px; border-top: 1px solid var(--line); font-size: .875rem; line-height: 1.6; }
.publication-record :is(p, li, dd, dt, summary, h4, h5, span) { overflow-wrap: anywhere; word-break: keep-all; }
.recorded-heading { display: flex; flex-wrap: wrap; align-items: center; gap: 6px 12px; }
h4 { margin: 0; color: #e9f5ee; font-size: .9375rem; }
h5 { margin: 0 0 5px; color: #e9f5ee; font-size: .875rem; }
p { margin: 6px 0; }
ul { padding-left: 20px; margin: 6px 0; }
.recorded-meta { font-size: .8125rem; font-weight: 400; color: var(--muted); }
.recorded-tag { border: 1px solid #536755; border-radius: 4px; padding: 1px 6px; color: #d0d8ad; font-size: .75rem; }
.recorded-warnings { margin: 12px 0; padding: 8px 12px; border-left: 2px solid var(--warning); background: #28271b; }
details { padding: 9px 0; border-top: 1px solid var(--line); }
summary { color: var(--mint); cursor: pointer; }
.recorded-area { margin-top: 8px; padding: 10px 0; border-top: 1px solid var(--line); }
.recorded-notes { margin-top: 10px; }
dl { margin: 8px 0; }
dl>div { display: grid; grid-template-columns: minmax(110px, 1fr) minmax(0, 3fr); gap: 4px 12px; margin: 4px 0; }
dt { color: #adc8bb; }
dd { margin: 0; min-width: 0; }
@media(max-width:550px) { dl>div { grid-template-columns: 1fr; gap: 0; } }
</style>
