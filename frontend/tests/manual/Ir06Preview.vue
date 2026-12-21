<script setup lang="ts">
import { onMounted, ref } from 'vue'
import PublicationHistory from '../../src/components/PublicationHistory.vue'
import type { PublicationRecord, PublicationSummary } from '../../src/publicationHistory'
const mode = ref('success')
const dialog = ref<HTMLDialogElement | null>(null)
const modes = [['success', '저장 성공·보류 근거'], ['storage-error', '저장 실패·이전 정상 기록'], ['empty', '첫 발행 대기·빈 목록'], ['disabled', '발행 꺼짐'], ['auth', '로그인 만료'], ['status-error', '발행 상태 조회 실패'], ['detail-error', '상세 조회 실패'], ['legacy', '미지원 기록 형식'], ['race', '빠른 선택·응답 역순']]
const date = (i: number) => new Date(Date.parse('2026-09-09T03:00:00Z') - i * 300_000).toISOString()
const rows: PublicationSummary[] = Array.from({ length: 22 }, (_, i) => ({ id: `fixture-record-${i}`, evaluatedAt: date(i), publishedAt: date(i),
  summary: i % 2 ? '상승 조건 우세 · 관측 위험 높음 · 일부 자료 확인 필요' : '중립·조건 혼재 · 관측 위험 주의 · 일부 데이터 부족',
  quality: 'PARTIAL', ruleVersion: 'composite-regime-v1.2', market: 'BINANCE_SPOT/BTCUSDT', schemaVersion: 'analysis-publication-v1' }))
function payload(row: PublicationSummary): PublicationRecord {
  return { ...row, kind: 'SCHEDULED_CAPTURE', snapshotId: 'fixture-snapshot-00000000-0000-0000-0000-000000000000', configurationVersion: 'fixture-configuration-v1',
    ruleVersions: { compositeRegime: 'composite-regime-v1.2', trend: 'trend-v2.1', derivatives: 'derivatives-fixture', environment: 'environment-fixture', indicatorDynamics: 'dynamics-fixture', indicatorPath: 'path-fixture', zoneEvents: 'events-fixture' },
    settings: { intervalSeconds: '300', candlePolicy: 'fixture-closed-only', scope: 'BINANCE_SPOT/BTCUSDT' }, notes: ['가상 자료로 화면만 확인합니다. 실제 시세·투자 판단·발행 이력과 무관합니다.', '발행 전 미관측 구간을 당시에 알고 있던 자료로 소급하지 않습니다.'],
    regime: { asOf: row.evaluatedAt, summary: row.summary, ruleVersion: row.ruleVersion, direction: 'SIDEWAYS', risk: 'CAUTION', cycle: 'NEUTRAL', quality: 'PARTIAL', coveragePercent: 60,
      areas: [ { id: 'MACRO', label: '거시 경제', role: '위험 맥락', quality: 'PARTIAL', coveragePercent: 50, summary: '당시 VIX는 위험 주의 구간이며 금리 관측은 지연됐습니다.', reasons: [{ id: 'MACRO:VIX', text: '당시 저장 원문: VIX 22.5 · 관측 위험 주의.' }] },
        { id: 'DERIVATIVES', label: 'Funding·OI', role: '파생 위험', quality: 'PARTIAL', coveragePercent: 50, summary: '가격·OI 해석은 가능하지만 Funding 정산 주기 미확인으로 환산 경고는 보류했습니다.', reasons: [{ id: 'DERIVATIVES:BINANCE', text: '당시 저장 원문: 가격 상승·OI 증가. Funding 환산은 UNVERIFIED_INTERVAL.' }] } ],
      conflicts: ['상승 조건과 위험 경고는 동시에 나타날 수 있어요.'], warnings: ['당시 일부 자료 부족으로 위험이 없다고 결론 내리지 않았습니다.'], inputs: {} },
    dynamics: { asOf: row.evaluatedAt, ruleVersion: 'dynamics-fixture', appliedToRegime: false, note: '당시에 저장된 변화 설명입니다. 현재 조건으로 다시 계산하지 않습니다.', metrics: [
      { id: 'VIX', area: 'MACRO', label: '미국 주식시장 예상 변동성 VIX', provider: 'FIXTURE', currentQuality: 'READY', changes: [
        { window: '1d', status: 'READY', direction: 'UP', previous: 20.5, current: 22.5, difference: 2, differenceUnit: '포인트', changePercent: 9.75609756, from: '2026-09-08T00:00:00Z', to: '2026-09-09T00:00:00Z', samples: 2, consecutiveChanges: 1, interpretation: '당시 저장 설명: 예상 변동성 증가이며 BTC 가격 방향을 뜻하지 않습니다.', evidenceIds: ['fixture-vix-before', 'fixture-vix-after'] } ],
        path: { status: 'INSUFFICIENT_HISTORY', policyVersion: 'path-fixture', interval: '1d', stepUnit: '포인트', latestStep: null, typicalStep: null, magnitudeRatio: null, noiseBand: null, direction: 'UNKNOWN', consecutiveSteps: 0, transition: 'UNKNOWN', precedingSteps: 0, baselineSamples: 2, baselineFrom: null, baselineTo: null, from: null, to: null, evidenceIds: [], explanation: '당시 저장 보류 이유: 연속 이력이 부족해 변화폭·지속성 분류를 보류했습니다.' } },
      { id: 'FUNDING_RATE', area: 'DERIVATIVES', label: 'Funding', provider: 'FIXTURE', currentQuality: 'PARTIAL', changes: [{ window: '1d', status: 'UNVERIFIED_INTERVAL', direction: 'UNKNOWN', previous: null, current: null, difference: null, differenceUnit: '%p', changePercent: null, from: null, to: null, samples: 0, consecutiveChanges: 0, interpretation: '당시 저장 보류 이유: Funding 정산 주기 적용 근거가 없어 변화 해석에 사용하지 않았습니다.', evidenceIds: [] }] }
    ] },
    inputs: { candles: [{ timeframe: '4h', versionId: 'fixture-candle-version-' + 'abcd'.repeat(30), receivedAt: row.evaluatedAt }], collectionRunIds: ['fixture-run-before', 'fixture-run-current'], observationVersionIds: ['fixture-observation-' + 'abcd'.repeat(30)],
      zoneEvents: [{ scope: 'BINANCE_SPOT/BTCUSDT/4h', status: 'READY', ledgerEvaluatedAt: row.evaluatedAt, note: '이 발행 시각에 저장된 사건 상태입니다.', events: [{
        id: 'fixture-zone-event', zoneId: 'fixture-zone', zoneVersion: 'fixture-zone-version', ruleVersion: 'zone-event-fixture', provider: 'BINANCE_SPOT', symbol: 'BTCUSDT', timeframe: '4h', type: 'RESISTANCE', lower: 98000, upper: 99000, firstPivotTime: '2026-09-01T00:00:00Z', pivotConfirmedAt: '2026-09-02T00:00:00Z', crossingCandleOpenTime: '2026-09-08T20:00:00Z', crossingClose: 99500.125,
        occurredAt: '2026-09-09T00:00:00Z', evidenceAvailableAt: '2026-09-09T00:00:01Z', firstDetectedAt: '2026-09-09T00:00:03Z', historicalReconstruction: false, state: 'BREAK', confirmedAt: null, invalidatedAt: null, expiredAt: null, evaluatedThrough: '2026-09-09T00:00:00Z', quality: 'READY', explanation: '당시 저장 설명: 저항 위에서 첫 확정봉이 관측됐습니다. 이후 상태를 이 기록에 덮어쓰지 않습니다.'
      }] }, { scope: 'UPBIT/KRW-BTC/1M', status: 'NOT_EVALUATED', ledgerEvaluatedAt: null, events: [], note: '당시 이 범위의 사건은 평가되지 않았습니다.' }] } }
}
const fixtureFetch: typeof fetch = async (input, init) => {
  const url = String(input)
  if (init?.method && init.method !== 'GET') throw new Error('Read-only fixture')
  if (mode.value === 'auth') return new Response('{}', { status: 401 })
  if (url.endsWith('/history/status')) {
    if (mode.value === 'status-error') return new Response('{}', { status: 500 })
    const status = mode.value === 'storage-error' ? 'STORAGE_ERROR' : mode.value === 'empty' ? 'WAITING' : mode.value === 'disabled' ? 'DISABLED' : 'SUCCESS'
    return Response.json({ publicationCapture: { enabled: status !== 'DISABLED', status, attemptedAt: date(0), succeededAt: mode.value === 'empty' ? null : date(1), lastPublicationId: mode.value === 'empty' ? null : rows[1]!.id, intervalSeconds: 300 } })
  }
  if (url.includes('/publications?')) return Response.json(mode.value === 'empty' ? [] : url.includes('&before=') ? rows.slice(20) : rows.slice(0, 20))
  if (mode.value === 'detail-error') return new Response('{}', { status: 500 })
  const row = rows.find(item => url.endsWith('/' + item.id))
  if (!row) return new Response('{}', { status: 404 })
  if (mode.value === 'race') await new Promise(resolve => window.setTimeout(resolve, row.id.endsWith('-0') ? 1200 : 100))
  return Response.json(mode.value === 'legacy' ? { ...payload(row), schemaVersion: 'future-v2' } : payload(row))
}
onMounted(() => dialog.value?.showModal())
</script>

<template>
  <main style="padding: 24px"><h1>가상 데이터·당시 판단 기록 검증</h1><p>실제 API·로그인·DB에 접근하지 않는 화면 검증입니다.</p><button @click="dialog?.showModal()">검증 팝업 열기</button></main>
  <dialog ref="dialog" class="indicator-dialog publication-preview" aria-labelledby="preview-title">
    <header><div><span>IR-06 · 가상 데이터 검증 전용</span><h2 id="preview-title">종합 BTC Regime · 판단 근거</h2></div><button type="button" aria-label="검증 팝업 닫기" @click="dialog?.close()">×</button></header>
    <div class="fixture-body"><label>검증 사례 <select v-model="mode"><option v-for="item in modes" :key="item[0]" :value="item[0]">{{ item[1] }}</option></select></label><PublicationHistory :key="mode" :fetcher="fixtureFetch" /></div>
  </dialog>
</template>

<style scoped>
.publication-preview { margin: auto; padding: 0; width: min(920px, calc(100% - 28px)); color: var(--muted); }
.publication-preview::backdrop { background: #000b; }
.fixture-body { padding: 16px 20px; min-width: 0; }
.fixture-body>label { display: block; margin-bottom: 18px; font-size: .875rem; }
select { max-width: 100%; padding: 6px 10px; border: 1px solid var(--line); background: #172c21; color: #e8f4ed; font: inherit; }
</style>
