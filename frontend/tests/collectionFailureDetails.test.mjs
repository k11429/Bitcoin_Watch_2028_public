import test from 'node:test'
import assert from 'node:assert/strict'
import { createServer } from 'vite'
import { createSSRApp } from 'vue'
import { renderToString } from 'vue/server-renderer'
import { collectionIds, parseCollectionQuality, collectionFailureLabel, collectionFailureHelp, followingSuccessLabel, qualityOutcome } from '../src/collectionQuality.ts'
const id = n => `00000000-0000-0000-0000-${String(n).padStart(12, '0')}`
function fixture() {
  const report = { version: 'collection-quality-v3', from: '2026-09-09T00:00:00Z', asOf: '2026-09-10T00:00:00Z', windowHours: 24,
    rows: collectionIds.map(collector => ({ collector, label: collector, recordedRuns: 0, successes: 0, sourceFailures: 0, storageFailures: 0,
      firstAttemptAt: null, lastAttemptAt: null, lastSuccessAt: null, lastRecordedStatus: 'NO_RECORDS', longestGap: null, runtimeStorageError: false,
      failureDetails: { total: 0, limit: 5, omitted: 0, items: [] } })), notes: [] }
  Object.assign(report.rows[5], { recordedRuns: 3, successes: 1, sourceFailures: 1, storageFailures: 1,
    firstAttemptAt: '2026-09-09T12:00:00Z', lastAttemptAt: '2026-09-09T23:00:00Z', lastSuccessAt: '2026-09-09T13:00:01Z', lastRecordedStatus: 'STORAGE_ERROR',
    longestGap: { from: '2026-09-09T13:00:00Z', to: '2026-09-09T23:00:00Z', seconds: 36000 }, runtimeStorageError: true,
    failureDetails: { total: 2, limit: 5, omitted: 0, items: [
      { id: id(3), attemptedAt: '2026-09-09T23:00:00Z', completedAt: '2026-09-09T23:00:01Z', status: 'STORAGE_ERROR', followingSuccess: null },
      { id: id(1), attemptedAt: '2026-09-09T12:00:00Z', completedAt: '2026-09-09T12:00:01Z', status: 'SOURCE_ERROR',
        followingSuccess: { id: id(2), attemptedAt: '2026-09-09T13:00:00Z', completedAt: '2026-09-09T13:00:01Z' } }
    ] } })
  return report
}
test('신형 실패 상세의 개수·상태·정렬·ID와 구형 응답 호환을 검증한다', () => {
  assert.equal(parseCollectionQuality(fixture()).rows[5].failureDetails.total, 2)
  for (const change of [r => delete r.failureDetails, r => r.failureDetails.total = 1, r => r.failureDetails.limit = 6,
    r => r.failureDetails.omitted = 1, r => r.failureDetails.items.reverse(), r => r.failureDetails.items[0].id = id(1),
    r => r.failureDetails.items[0].status = 'SUCCESS', r => r.failureDetails.items[0].status = 'SOURCE_ERROR',
    r => r.failureDetails.items[0].id = 'invalid', r => delete r.failureDetails.items[0].followingSuccess]) {
    const f = fixture(); change(f.rows[5]); assert.throws(() => parseCollectionQuality(f))
  }
  for (const version of ['collection-quality-v1', 'collection-quality-v2']) {
    const old = fixture(); old.version = version; old.rows.forEach(r => delete r.failureDetails)
    if (version.endsWith('v1')) old.rows = old.rows.slice(0, 6)
    assert.ok(parseCollectionQuality(old))
  }
})
test('후속 성공은 실패 종료 이후 새 시도여야 하며 미래·겹침·실패 ID 재사용은 거부한다', () => {
  for (const change of [f => f.attemptedAt = '2026-09-09T12:00:00Z', f => f.attemptedAt = '2026-09-09T12:00:01Z',
    f => f.completedAt = '2026-09-09T12:59:59Z', f => f.completedAt = '2026-09-10T00:00:01Z', f => f.id = id(1), f => f.id = id(3)]) {
    const f = fixture(); change(f.rows[5].failureDetails.items[1].followingSuccess); assert.throws(() => parseCollectionQuality(f))
  }
  const f = fixture(); f.rows[5].failureDetails.items[0].completedAt = '2026-09-09T22:59:59Z'; assert.throws(() => parseCollectionQuality(f))
})
test('마이크로초 순서를 보존하고 같은 밀리초의 후속 성공을 잘못 버리지 않는다', () => {
  const f = fixture(), row = f.rows[5]
  row.failureDetails.items[1].completedAt = '2026-09-09T12:00:00.123400Z'
  Object.assign(row.failureDetails.items[1].followingSuccess, { attemptedAt: '2026-09-09T12:00:00.123500Z', completedAt: '2026-09-09T12:00:00.123600Z' })
  assert.ok(parseCollectionQuality(f))
  row.failureDetails.items[1].followingSuccess.attemptedAt = '2026-09-09T12:00:00.123399Z'
  assert.throws(() => parseCollectionQuality(f))
  const edge = fixture(); edge.from = '2026-09-09T00:00:00.000001Z'; assert.throws(() => parseCollectionQuality(edge))
})
test('과거 후속 성공을 현재 정상이나 장애 해소로 표현하지 않는다', () => {
  const row = fixture().rows[5], [recent, earlier] = row.failureDetails.items
  assert.match(qualityOutcome(row), /저장 오류 미해결/)
  assert.equal(followingSuccessLabel(earlier), '이후 저장 성공 확인')
  assert.equal(followingSuccessLabel(recent), '집계 구간 내 후속 성공 미확인')
  assert.equal(collectionFailureLabel(earlier), '원천 조회 실패'); assert.equal(collectionFailureLabel(recent), '저장 실패')
  assert.match(collectionFailureHelp(earlier), /세부 원인을 구분할 수는 없어요/)
  assert.match(collectionFailureHelp(recent), /단정하지 않아요/)
})

test('동일 후속 성공 ID의 시각 충돌과 표시된 실패와의 동시 결과를 거부한다', () => {
  const f = fixture(), row = f.rows[5], items = row.failureDetails.items
  Object.assign(items[0], { attemptedAt: '2026-09-09T12:30:00Z', completedAt: '2026-09-09T12:30:01Z' })
  items[0].followingSuccess = { ...items[1].followingSuccess }
  assert.ok(parseCollectionQuality(f))
  items[0].followingSuccess.completedAt = '2026-09-09T13:00:00.999999Z'
  assert.throws(() => parseCollectionQuality(f))
  items[0].followingSuccess = null
  Object.assign(items[0], { attemptedAt: items[1].followingSuccess.attemptedAt, completedAt: items[1].followingSuccess.completedAt })
  assert.throws(() => parseCollectionQuality(f))
})

test('조회 경계와 기록 간격도 밀리초 반올림 없이 검증한다', () => {
  const f = fixture(), row = f.rows[0]
  Object.assign(row, { recordedRuns: 2, successes: 2, firstAttemptAt: '2026-09-09T23:59:59.999400Z', lastAttemptAt: '2026-09-09T23:59:59.999600Z',
    lastSuccessAt: '2026-09-09T23:59:59.999700Z', lastRecordedStatus: 'SUCCESS',
    longestGap: { from: '2026-09-09T23:59:59.999400Z', to: '2026-09-09T23:59:59.999600Z', seconds: 0 } })
  f.from = '2026-09-08T23:59:59.999800Z'; f.asOf = '2026-09-09T23:59:59.999800Z'
  assert.ok(parseCollectionQuality(f))
  row.lastAttemptAt = f.asOf; assert.throws(() => parseCollectionQuality(f))
})
test('최근 5개 제한과 생략 개수는 전체 실패 횟수와 일치해야 한다', () => {
  const f = fixture(), row = f.rows[5]
  row.recordedRuns = 8; row.successes = 0; row.sourceFailures = 8; row.storageFailures = 0; row.lastSuccessAt = null
  row.failureDetails = { total: 8, limit: 5, omitted: 3, items: Array.from({ length: 5 }, (_, i) => ({
    id: id(i + 10), attemptedAt: `2026-09-09T${23 - i}:00:00Z`, completedAt: `2026-09-09T${23 - i}:00:01Z`, status: 'SOURCE_ERROR', followingSuccess: null })) }
  assert.equal(parseCollectionQuality(f).rows[5].failureDetails.omitted, 3)
  row.failureDetails.items.pop(); assert.throws(() => parseCollectionQuality(f))
})
test('Vue는 실패 상세를 접어서 표시하고 현재 오류·후속 성공·이전 응답을 구분한다', async () => {
  const server = await createServer({ server: { middlewareMode: true, hmr: false }, appType: 'custom', logLevel: 'error' })
  try {
    const { default: Component } = await server.ssrLoadModule('/src/components/IndicatorCollectionQuality.vue')
    const render = data => renderToString(createSSRApp(Component, { initialState: { data: parseCollectionQuality(data), loading: false, error: null } }))
    const html = await render(fixture())
    for (const label of ['실패 기록 2회', '시도 시작', '실패 기록', '이후 저장 성공 확인', '후속 성공 미확인', '현재 프로세스에서 저장 오류 미해결', '지표 정상화나 현재 장애 해소를 뜻하지는']) assert.ok(html.includes(label), label)
    assert.match(html, /<details[^>]*class="failure-details"/); assert.doesNotMatch(html, /<details[^>]*\bopen\b|NaN|undefined/)
    const old = fixture(); old.version = 'collection-quality-v2'; old.rows.forEach(r => delete r.failureDetails)
    const oldHtml = await render(old); assert.match(oldHtml, /이전 응답에는 실패 상세가 없어요/); assert.doesNotMatch(oldHtml, /이후 저장 성공 확인/)
  } finally { await server.close() }
})
