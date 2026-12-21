import test from 'node:test'
import assert from 'node:assert/strict'
import { readFileSync } from 'node:fs'
import { createPublicationHistory, publicationSchema, publicationScopeNote, publicationTime, publicationErrorText, publicationCaptureText, recordedNumber, recordedValue } from '../src/publicationHistory.ts'

const stamp = '2026-09-09T03:00:00Z'
const summary = id => ({ id, evaluatedAt: stamp, publishedAt: stamp, summary: `당시 판단 ${id}`, quality: 'PARTIAL', ruleVersion: 'composite-old', market: 'BTCUSDT', schemaVersion: publicationSchema })
const record = id => ({ ...summary(id), kind: 'SCHEDULED_CAPTURE', snapshotId: `snapshot:${id}`, configurationVersion: 'settings-old',
  ruleVersions: { compositeRegime: 'composite-old', indicatorPath: 'path-old' }, settings: { sample: 'preserved' }, notes: ['당시 한계 원문'],
  regime: { asOf: stamp, summary: `당시 판단 ${id}`, ruleVersion: 'composite-old', direction: 'SIDEWAYS', risk: 'UNKNOWN', cycle: 'UNKNOWN',
    quality: 'PARTIAL', coveragePercent: 50, areas: [{ id: 'MACRO', label: '거시 경제', role: 'RISK', quality: 'PARTIAL', coveragePercent: 50, summary: '당시 요약 원문', reasons: [{ id: 'VIX', text: '당시 근거 원문' }] }],
    conflicts: ['당시 상충 원문'], warnings: ['당시 경고 원문'], inputs: {} },
  dynamics: { asOf: stamp, ruleVersion: 'dynamics-old', appliedToRegime: false, note: '당시 변화 한계 원문', metrics: [{ id: 'VIX', area: 'MACRO', label: 'VIX', provider: 'OLD_SOURCE', currentQuality: 'READY',
    changes: [{ window: '1d', status: 'INSUFFICIENT_HISTORY', direction: 'UNKNOWN', previous: null, current: null, difference: null, differenceUnit: '', changePercent: null, from: null, to: null, samples: 0, consecutiveChanges: 0, interpretation: '당시 비교 보류 원문', evidenceIds: [] }],
    path: { status: 'INSUFFICIENT_HISTORY', policyVersion: 'path-old', interval: '1d', stepUnit: '포인트', latestStep: null, typicalStep: null, magnitudeRatio: null, noiseBand: null, direction: 'UNKNOWN', consecutiveSteps: 0, transition: 'UNKNOWN', precedingSteps: 0, baselineSamples: 0, baselineFrom: null, baselineTo: null, from: null, to: null, evidenceIds: [], explanation: '당시 흐름 보류 원문' } }] },
  inputs: { candles: [], zoneEvents: [{ scope: 'BINANCE_SPOT/BTCUSDT/4h', status: 'NOT_EVALUATED', ledgerEvaluatedAt: null, events: [], note: '당시 사건 미평가' }], collectionRunIds: [], observationVersionIds: [] } })
const capture = status => ({ publicationCapture: { enabled: status !== 'DISABLED', status, attemptedAt: stamp, succeededAt: status === 'WAITING' ? null : stamp, lastPublicationId: status === 'WAITING' ? null : 'a', intervalSeconds: 300 } })
const ok = value => ({ ok: true, status: 200, json: async () => value })
const bad = status => ({ ok: false, status, json: async () => ({}) })
const deferred = () => { let resolve; const promise = new Promise(r => { resolve = r }); return { promise, resolve } }
const withStatus = fetcher => (url, init) => url.endsWith('/history/status') ? Promise.resolve(ok(capture('SUCCESS'))) : fetcher(url, init)

test('정기 발행 목록과 상태, 선택 상세는 읽기 전용으로 가져오고 실시간 API를 호출하지 않는다', async () => {
  const calls = []
  const history = createPublicationHistory(async (url, init) => {
    calls.push({ url, init })
    return ok(url.endsWith('/status') ? capture('SUCCESS') : url.includes('?limit=20') ? [summary('a')] : record('a'))
  }, () => {})
  await history.loadList()
  assert.equal(history.state().record.id, 'a')
  assert.equal(history.state().capture.status, 'SUCCESS')
  assert.deepEqual(calls.map(c => c.url).sort(), ['/api/v1/market/history/publications?limit=20', '/api/v1/market/history/publications/a', '/api/v1/market/history/status'].sort())
  assert.ok(calls.every(c => !c.init.method || c.init.method === 'GET'))
  assert.match(publicationScopeNote, /공용 판단 기록.*실시간 조회 결과나 내가 읽은 기록이 아니/)
})

test('빈 목록은 정상 빈 상태이며 현재 Regime을 가짜 과거 기록으로 대신하지 않는다', async () => {
  const history = createPublicationHistory(withStatus(async () => ok([])), () => {})
  await history.loadList()
  assert.deepEqual(history.state().entries, [])
  assert.equal(history.state().record, null)
  assert.equal(history.state().listError, null)
  assert.equal(history.state().detailLoading, false)
})

test('이전 기록을 cursor로 추가하면서 중복을 억제하고 선택과 당시 본문을 유지한다', async () => {
  const first = Array.from({ length: 20 }, (_, i) => summary(`a-${i}`))
  const requests = []
  const history = createPublicationHistory(withStatus(async url => {
    requests.push(url)
    return ok(url.includes('&before=') ? [first[19], summary('older')] : url.includes('?limit=20') ? first : record('a-0'))
  }), () => {})
  await history.loadList()
  assert.equal(history.state().hasMore, true)
  const selected = history.state().record
  await history.loadMore()
  assert.equal(history.state().entries.length, 21)
  assert.equal(history.state().entries.at(-1).id, 'older')
  assert.equal(history.state().record, selected)
  assert.equal(history.state().selectedId, 'a-0')
  assert.equal(history.state().hasMore, false)
  assert.ok(requests.includes('/api/v1/market/history/publications?limit=20&before=a-19'))
})

test('이전 기록 추가 실패는 기존 목록·선택을 유지하며 재시도할 수 있다', async () => {
  const first = Array.from({ length: 20 }, (_, i) => summary(`a-${i}`))
  let attempt = 0
  const history = createPublicationHistory(withStatus(async url => url.includes('&before=')
    ? ++attempt === 1 ? bad(500) : ok([summary('older')]) : ok(url.includes('?limit=20') ? first : record('a-0'))), () => {})
  await history.loadList(); await history.loadMore()
  assert.equal(history.state().moreError, 'ERROR')
  assert.equal(history.state().entries.length, 20)
  assert.equal(history.state().record.id, 'a-0')
  assert.equal(history.state().hasMore, true)
  await history.loadMore()
  assert.equal(history.state().moreError, null)
  assert.equal(history.state().entries.length, 21)
})

test('목록 새로 확인 뒤 도착한 오래된 더 보기 응답은 새 목록에 섞이지 않는다', async () => {
  const first = Array.from({ length: 20 }, (_, i) => summary(`a-${i}`))
  const older = deferred()
  let loads = 0
  const history = createPublicationHistory(withStatus(async url => url.includes('&before=') ? older.promise
    : ok(url.includes('?limit=20') ? ++loads === 1 ? first : [summary('new')] : record(url.split('/').at(-1)))), () => {})
  await history.loadList()
  const pending = history.loadMore()
  await history.loadList()
  older.resolve(ok([summary('old')])); await pending
  assert.deepEqual(history.state().entries.map(item => item.id), ['new'])
  assert.equal(history.state().record.id, 'new')
})

test('더 보기 중복 요청을 막고 인증 만료는 기존 기록도 비운다', async () => {
  const first = Array.from({ length: 20 }, (_, i) => summary(`a-${i}`))
  const older = deferred(); let calls = 0
  const history = createPublicationHistory(withStatus(url => url.includes('&before=') ? (calls++, older.promise)
    : Promise.resolve(ok(url.includes('?limit=20') ? first : record('a-0')))), () => {})
  await history.loadList()
  const one = history.loadMore(); const two = history.loadMore()
  assert.equal(calls, 1)
  older.resolve(bad(401)); await Promise.all([one, two])
  assert.equal(history.state().listError, 'AUTH')
  assert.equal(history.state().record, null)
  assert.deepEqual(history.state().entries, [])
})

test('빠른 기록 선택에서 늦게 도착한 이전 상세를 무시하고 이전 상세를 즉시 비운다', async () => {
  const a = deferred(), b = deferred()
  const history = createPublicationHistory(url => url.endsWith('/a') ? a.promise : b.promise, () => {})
  const first = history.select('a')
  const second = history.select('b')
  assert.equal(history.state().record, null)
  assert.equal(history.state().selectedId, 'b')
  b.resolve(ok(record('b'))); await second
  a.resolve(ok(record('a'))); await first
  assert.equal(history.state().record.id, 'b')
})

test('목록 새로 확인이 진행 중이던 상세와 오래된 목록 응답을 무효화한다', async () => {
  const oldList = deferred(), oldDetail = deferred()
  let lists = 0
  const history = createPublicationHistory(withStatus(url => url.includes('?limit=20')
    ? ++lists === 1 ? oldList.promise : Promise.resolve(ok([summary('new')]))
    : url.endsWith('/old') ? oldDetail.promise : Promise.resolve(ok(record('new')))), () => {})
  const oldLoad = history.loadList()
  const oldSelection = history.select('old')
  await history.loadList()
  oldList.resolve(ok([summary('old')])); oldDetail.resolve(ok(record('old')))
  await Promise.all([oldLoad, oldSelection])
  assert.equal(history.state().record.id, 'new')
  assert.equal(history.state().entries[0].id, 'new')
})

test('상세 401은 앞서 보여주던 비공개 기록과 목록을 비운다', async () => {
  let expired = false
  const history = createPublicationHistory(withStatus(async url => expired ? bad(401) : ok(url.includes('?limit=20') ? [summary('a')] : record('a'))), () => {})
  await history.loadList(); expired = true
  await history.select('b')
  assert.equal(history.state().listError, 'AUTH')
  assert.equal(history.state().record, null)
  assert.deepEqual(history.state().entries, [])
  assert.match(publicationErrorText('AUTH'), /로그인/)
})

test('발행 상태 401도 동일하게 자료를 비우며 뒤늦은 정상 목록을 복원하지 않는다', async () => {
  const list = deferred()
  const history = createPublicationHistory(url => url.endsWith('/status') ? Promise.resolve(bad(401)) : list.promise, () => {})
  const pending = history.loadList()
  await Promise.resolve()
  list.resolve(ok([summary('a')]))
  await pending
  assert.equal(history.state().listError, 'AUTH')
  assert.deepEqual(history.state().entries, [])
})

test('404·조회 실패·미지원 버전은 각각 명시하고 과거 화면에 현재값을 넣지 않는다', async () => {
  for (const [response, expected] of [[bad(404), 'NOT_FOUND'], [bad(500), 'ERROR'], [ok({ ...record('a'), schemaVersion: 'future-v2' }), 'UNSUPPORTED'], [ok({ ...record('a'), kind: 'USER_VIEW' }), 'UNSUPPORTED']]) {
    const history = createPublicationHistory(async () => response, () => {})
    await history.select('a')
    assert.equal(history.state().detailError, expected)
    assert.equal(history.state().record, null)
  }
  assert.match(publicationErrorText('UNSUPPORTED'), /현재 값으로 대신 표시하지/)
})

test('손상된 본문·다른 ID 응답·잘못된 목록은 정상 기록으로 취급하지 않는다', async () => {
  for (const payload of [{ ...record('a'), dynamics: { metrics: null } }, record('wrong'), { ...record('a'), inputs: null }]) {
    const history = createPublicationHistory(async () => ok(payload), () => {})
    await history.select('a')
    assert.equal(history.state().detailError, 'ERROR')
    assert.equal(history.state().record, null)
  }
  const history = createPublicationHistory(withStatus(async () => ok({ items: [] })), () => {})
  await history.loadList()
  assert.equal(history.state().listError, 'ERROR')
})

test('접힘·컴포넌트 해제 이후 도착한 결과는 반영하지 않는다', async () => {
  for (const action of ['cancel', 'dispose']) {
    const response = deferred()
    const history = createPublicationHistory(() => response.promise, () => {})
    const task = history.select('a')
    history[action]()
    response.resolve(ok(record('a'))); await task
    assert.equal(history.state().record, null)
    assert.equal(history.state().detailLoading, false)
  }
})

test('저장 실패·첫 발행 대기·발행 꺼짐은 기존 정상 기록과 별도 상태다', async () => {
  for (const status of ['STORAGE_ERROR', 'WAITING', 'DISABLED']) {
    const history = createPublicationHistory(async url => ok(url.endsWith('/status') ? capture(status) : url.includes('?limit=20') ? [summary('a')] : record('a')), () => {})
    await history.loadList()
    assert.equal(history.state().capture.status, status)
    assert.equal(history.state().record.id, 'a')
    assert.notEqual(publicationCaptureText(history.state().capture), '최근 발행 저장 성공')
  }
  assert.match(publicationCaptureText(capture('STORAGE_ERROR').publicationCapture), /이전 기록과 구분/)
})

test('발행 상태를 못 읽어도 당시 기록은 읽되 발행 정상으로 추정하지 않는다', async () => {
  const history = createPublicationHistory(async url => url.endsWith('/status') ? bad(500) : ok(url.includes('?limit=20') ? [summary('a')] : record('a')), () => {})
  await history.loadList()
  assert.equal(history.state().captureError, true)
  assert.equal(history.state().capture, null)
  assert.equal(history.state().record.id, 'a')
})

test('저장된 과거 버전의 설명·보류·사건 상태는 재해석이나 수정을 하지 않는다', async () => {
  const original = record('a')
  const before = JSON.stringify(original)
  const history = createPublicationHistory(async () => ok(original), () => {})
  await history.select('a')
  assert.equal(JSON.stringify(history.state().record), before)
  assert.equal(history.state().record.dynamics.metrics[0].path.policyVersion, 'path-old')
  assert.equal(history.state().record.inputs.zoneEvents[0].status, 'NOT_EVALUATED')
})

test('수치 포맷은 미제공과 실제 0을 구별하고 작은 값과 큰 숫자를 보존한다', () => {
  for (const n of [null, undefined, NaN, Infinity]) assert.equal(recordedNumber(n), '미제공')
  assert.equal(recordedNumber(0), '0')
  assert.equal(recordedNumber(1234567.125), '1,234,567.125')
  assert.match(recordedNumber(-0.00000000012), /-1.2E-10/)
  assert.equal(recordedValue('저장된 설명 원문'), '저장된 설명 원문')
  assert.equal(publicationTime('bad-date'), '미확인')
  assert.match(publicationTime(stamp), /12:00:00 KST/)
})

test('과거 변화 렌더러에는 live 조회·현재 path/change 규칙·복구 상태가 섞이지 않는다', () => {
  const component = readFileSync(new URL('../src/components/RecordedIndicatorChanges.vue', import.meta.url), 'utf8')
  assert.doesNotMatch(component, /useIndicatorDynamics|fetch\(|changeSections|pathSections|recovery|HelpHint/)
  assert.match(component, /change\.interpretation/)
  assert.match(component, /metric\.path\.explanation/)
  const details = readFileSync(new URL('../src/components/PublicationRecordDetails.vue', import.meta.url), 'utf8')
  assert.doesNotMatch(details, /regimeReasonText|regimeRiskHelp|zoneEventLabel|<dialog|fetch\(/)
  assert.match(details, /reason\.text/)
  assert.match(details, /event\.explanation/)
  assert.match(details, /사건이 없었다는 뜻은 아니/)
})

test('동결 Zone 기록 완료 계약은 RECORDED이며 빈 기록을 사건 부재 증명으로 표시하지 않는다', () => {
  const details = readFileSync(new URL('../src/components/PublicationRecordDetails.vue', import.meta.url), 'utf8')
  assert.match(details, /ledger\.status === 'RECORDED'/)
  assert.doesNotMatch(details, /ledger\.status === 'READY'/)
  assert.match(details, /당시 이 조회 범위에는 저장된 사건이 없어요\. 사건이 없었다는 증명은 아니에요\./)
  assert.match(details, /당시 사건 상태를 충분히 확인하지 못했어요\. 사건이 없었다는 뜻은 아니에요\./)
})
