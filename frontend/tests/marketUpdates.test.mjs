import test from 'node:test'
import assert from 'node:assert/strict'
import { readFileSync } from 'node:fs'
import { createMarketUpdates, marketUpdatesTarget, marketUpdatesErrorText, marketChangeLabel, marketChangeValue } from '../src/marketUpdates.ts'

const time = '2026-09-09T08:00:00Z'
const summary = id => ({ id, evaluatedAt: time, publishedAt: time, summary: `기록 ${id}`, quality: 'PARTIAL',
  ruleVersion: 'composite-regime-v1.2', market: 'BTCUSDT', schemaVersion: 'analysis-publication-v1' })
const change = (id, overrides = {}) => ({ id, kind: 'QUALITY', key: 'funding', title: 'Funding 자료 상태', before: '미확인',
  after: '정산 관측 지연', publicationId: 'two', evaluatedAt: time, occurredAt: null, historical: false, ...overrides })
const feed = (overrides = {}) => ({ schemaVersion: 'market-updates-v1', status: 'READY', market: 'BTCUSDT',
  baseline: summary('one'), latest: summary('three'), through: summary('two'), comparedPublications: 1,
  hasMore: true, changes: [change('change-one')], notes: ['공용 발행 기록의 비교 범위예요.'], ...overrides })
const firstFeed = () => feed({ status: 'BASELINE_REQUIRED', baseline: null, through: null, changes: [], comparedPublications: 0, hasMore: false })
const ok = value => ({ ok: true, status: 200, json: async () => value })
const bad = status => ({ ok: false, status, json: async () => ({}) })
const csrf = () => ok({ headerName: 'X-CSRF-TOKEN', token: 'fixture-token' })
const ack = (publicationId = 'two', advanced = true) => ok({ publicationId, advanced, acknowledgedAt: time })
const deferred = () => { let resolve; const promise = new Promise(r => { resolve = r }); return { promise, resolve } }

test('최초 조회와 자동 조회는 개인 기준을 만들거나 확인 POST를 보내지 않는다', async () => {
  const calls = []
  const updates = createMarketUpdates(7, async (url, init) => { calls.push({ url, init }); return ok(firstFeed()) }, () => {})
  await updates.load(); await updates.load('poll')
  assert.equal(updates.state().feed.status, 'BASELINE_REQUIRED')
  assert.equal(marketUpdatesTarget(updates.state().feed).id, 'three')
  assert.equal(calls.length, 2)
  assert.ok(calls.every(call => call.url === '/api/v1/market/updates' && call.init.method === 'GET'))
  assert.ok(calls.every(call => call.init.headers['X-Market-Updates-Account'] === '7'))
})

test('명시 시작은 화면에 표시한 latest ID만 CSRF POST하고 새 기준을 조회한다', async () => {
  const calls = []; let reads = 0
  const updates = createMarketUpdates(7, async (url, init) => {
    calls.push({ url, init })
    return url.endsWith('/csrf') ? csrf() : url.endsWith('/acknowledgement') ? ack('three')
      : ok(++reads === 1 ? firstFeed() : feed({ baseline: summary('three'), through: summary('three'), changes: [], comparedPublications: 0 }))
  }, () => {})
  await updates.load(); await updates.acknowledge('three')
  const post = calls.find(call => call.init.method === 'POST')
  assert.deepEqual(JSON.parse(post.init.body), { publicationId: 'three' })
  assert.equal(post.init.headers['X-CSRF-TOKEN'], 'fixture-token')
  assert.equal(post.init.credentials, 'same-origin')
  assert.equal(post.init.headers['X-Market-Updates-Account'], '7')
  assert.equal(updates.state().feed.baseline.id, 'three')
  assert.equal(marketUpdatesTarget(updates.state().feed), null)
})

test('다음 발행이 폴링에서 보이더라도 표시 중인 비교 묶음과 확인 대상은 그대로다', async () => {
  let reads = 0; const calls = []
  const updates = createMarketUpdates(7, async (url, init) => {
    calls.push({ url, init })
    return url.endsWith('/csrf') ? csrf() : url.endsWith('/acknowledgement') ? ack()
      : ok(++reads === 1 ? feed() : feed({ latest: summary('four'), through: summary('three'), changes: [change('new')] }))
  }, () => {})
  await updates.load(); await updates.load('poll')
  assert.equal(updates.state().feed.through.id, 'two')
  assert.equal(updates.state().pendingFeed.through.id, 'three')
  await updates.acknowledge('three') // Not the displayed batch.
  assert.equal(calls.filter(call => call.init.method === 'POST').length, 0)
  await updates.acknowledge('two')
  assert.equal(JSON.parse(calls.find(call => call.init.method === 'POST').init.body).publicationId, 'two')
})

test('읽는 중 최신 발행이 늘어나도 CSRF 응답 후 원래 표시한 ID만 저장한다', async () => {
  const pendingCsrf = deferred(), calls = []
  const updates = createMarketUpdates(7, async (url, init) => {
    calls.push({ url, init })
    return url.endsWith('/csrf') ? pendingCsrf.promise : url.endsWith('/acknowledgement') ? ack() : ok(feed())
  }, () => {})
  await updates.load()
  const saving = updates.acknowledge('two')
  await updates.load('poll'); await updates.acknowledge('three')
  pendingCsrf.resolve(csrf()); await saving
  assert.equal(calls.filter(call => call.init.method === 'POST').length, 1)
  assert.equal(JSON.parse(calls.find(call => call.init.method === 'POST').init.body).publicationId, 'two')
})

test('반복 조회는 같은 변화 ID를 추가하지 않고 중복 원문 충돌은 거절한다', async () => {
  let current = feed({ changes: [change('same'), change('same')] })
  const updates = createMarketUpdates(7, async () => ok(current), () => {})
  await updates.load(); await updates.load('poll'); await updates.load()
  assert.equal(updates.state().feed.changes.length, 1)
  assert.equal(updates.state().pendingFeed, null)
  current = feed({ changes: [change('same'), change('same', { after: '다른 값' })] })
  await updates.load()
  assert.equal(updates.state().error, 'ERROR')
  assert.equal(updates.state().feed.changes.length, 1)
})

test('동시에 요청한 GET과 확인 POST는 각각 한 번만 전송한다', async () => {
  const reading = deferred(), posting = deferred(); const calls = []
  const updates = createMarketUpdates(7, async (url, init) => {
    calls.push({ url, init })
    return url.endsWith('/csrf') ? csrf() : url.endsWith('/acknowledgement') ? posting.promise : reading.promise
  }, () => {})
  const one = updates.load(), two = updates.load('poll')
  assert.equal(calls.length, 1)
  reading.resolve(ok(feed())); await Promise.all([one, two])
  const saving = updates.acknowledge('two'), duplicate = updates.acknowledge('two')
  await Promise.resolve(); await Promise.resolve()
  posting.resolve(ack()); await Promise.all([saving, duplicate])
  assert.equal(calls.filter(call => call.init.method === 'POST').length, 1)
})

test('다른 기기에서 더 최근까지 확인했다면 뒤로 돌리지 않고 서버 기준을 다시 읽는다', async () => {
  let reads = 0
  const updates = createMarketUpdates(7, async url => url.endsWith('/csrf') ? csrf()
    : url.endsWith('/acknowledgement') ? ack('five', false) : ok(++reads === 1 ? feed()
      : feed({ baseline: summary('five'), through: summary('five'), latest: summary('five'), changes: [], comparedPublications: 0 })), () => {})
  await updates.load(); await updates.acknowledge('two')
  assert.equal(updates.state().feed.baseline.id, 'five')
  assert.match(updates.state().notice, /더 최근 기준을 과거로 되돌리지/)
})

test('POST 응답 유실과 서버 오류는 반영 미확인으로 표시하고 목록·대상을 유지한다', async () => {
  for (const result of [() => { throw Error('connection lost') }, () => bad(500),
    () => ok({ publicationId: 'two' }), () => ack('unshown-record', true)]) {
    let posts = 0
    const updates = createMarketUpdates(7, async url => url.endsWith('/csrf') ? csrf()
      : url.endsWith('/acknowledgement') ? (posts++, result()) : ok(feed()), () => {})
    await updates.load(); await updates.acknowledge('two'); await updates.load('poll')
    assert.equal(updates.state().acknowledgementError, 'UNCERTAIN')
    assert.equal(updates.state().feed.through.id, 'two')
    assert.equal(updates.state().feed.changes.length, 1)
    assert.equal(posts, 1)
    assert.match(marketUpdatesErrorText('UNCERTAIN'), /반영 여부.*자동으로 다시 보내지/)
  }
})

test('확인 성공 뒤 GET이 실패해도 같은 범위의 중복 확인을 보내지 않는다', async () => {
  let reads = 0, posts = 0
  const updates = createMarketUpdates(7, async url => url.endsWith('/csrf') ? csrf()
    : url.endsWith('/acknowledgement') ? (posts++, ack()) : ++reads === 1 ? ok(feed()) : bad(503), () => {})
  await updates.load(); await updates.acknowledge('two'); await updates.acknowledge('two')
  assert.equal(updates.state().acknowledgedTarget, 'two')
  assert.equal(updates.state().error, 'ERROR'); assert.equal(posts, 1)
})

test('401은 표시한 개인정보를 비우고 403은 보안 실패로 구분한다', async () => {
  for (const status of [401, 403]) {
    let expired = 0, reads = 0
    const updates = createMarketUpdates(7, async () => ++reads === 1 ? ok(feed()) : bad(status), () => {}, () => expired++)
    await updates.load(); await updates.load()
    assert.equal(updates.state().feed, null)
    assert.equal(updates.state().error, status === 401 ? 'AUTH' : 'FORBIDDEN')
    assert.equal(expired, status === 401 ? 1 : 0)
  }
})

test('CSRF 실패·잘못된 토큰·POST 권한 실패는 확인 완료로 표시하지 않는다', async () => {
  for (const tokenResponse of [bad(403), ok({ headerName: 'X Bad', token: 'a' }), ok({ headerName: 'X-CSRF-TOKEN', token: 'a\nb' })]) {
    let posts = 0
    const updates = createMarketUpdates(7, async url => url.endsWith('/csrf') ? tokenResponse
      : url.endsWith('/acknowledgement') ? (posts++, ack()) : ok(feed()), () => {})
    await updates.load(); await updates.acknowledge('two')
    assert.equal(posts, 0); assert.equal(updates.state().acknowledgementError, 'FORBIDDEN')
  }
  const updates = createMarketUpdates(7, async url => url.endsWith('/csrf') ? csrf()
    : url.endsWith('/acknowledgement') ? bad(403) : ok(feed()), () => {})
  await updates.load(); await updates.acknowledge('two')
  assert.equal(updates.state().acknowledgementError, 'FORBIDDEN'); assert.equal(updates.state().acknowledgedTarget, null)
})

test('로그아웃·화면 해제 뒤 늦은 GET 성공과 401은 새 로그인에 영향을 주지 않는다', async () => {
  for (const response of [ok(feed()), bad(401)]) {
    const waiting = deferred(); const emitted = []; let expired = 0
    const updates = createMarketUpdates(7, async () => waiting.promise, value => emitted.push(value), () => expired++)
    const loading = updates.load(); updates.dispose()
    const count = emitted.length
    waiting.resolve(response); await loading
    assert.equal(emitted.length, count); assert.equal(expired, 0); assert.equal(updates.state().feed, null)
  }
})

test('해제된 CSRF 결과로 POST하지 않고 전송 중 해제된 POST 결과도 UI에 반영하지 않는다', async () => {
  for (const stage of ['csrf', 'post']) {
    const waiting = deferred(); const emitted = []; let posts = 0
    const updates = createMarketUpdates(7, async url => url.endsWith('/csrf') ? stage === 'csrf' ? waiting.promise : csrf()
      : url.endsWith('/acknowledgement') ? (posts++, waiting.promise) : ok(feed()), value => emitted.push(value))
    await updates.load()
    const saving = updates.acknowledge('two')
    await Promise.resolve(); await Promise.resolve()
    updates.dispose(); const count = emitted.length
    waiting.resolve(stage === 'csrf' ? csrf() : ack()); await saving
    assert.equal(emitted.length, count); assert.equal(posts, stage === 'csrf' ? 0 : 1)
  }
})

test('기준 유실은 변화 없음과 구분하며 명시 재설정 대상은 최신 기록이다', async () => {
  const updates = createMarketUpdates(7, async () => ok(feed({ status: 'BASELINE_UNAVAILABLE', baseline: null, through: null,
    changes: [], comparedPublications: 0 })), () => {})
  await updates.load()
  assert.equal(updates.state().feed.status, 'BASELINE_UNAVAILABLE')
  assert.equal(marketUpdatesTarget(updates.state().feed).id, 'three')
})

test('미지원·손상 응답과 미래 변경 종류를 정상 목록으로 추측하지 않는다', async () => {
  for (const data of [feed({ schemaVersion: 'v2' }), feed({ status: 'UNKNOWN' }), feed({ through: null }),
    feed({ changes: [change('bad', { kind: 'FUTURE_KIND' })] }), feed({ changes: [change('bad', { historical: 'false' })] }),
    feed({ comparedPublications: -1 }), feed({ notes: [null] })]) {
    const updates = createMarketUpdates(7, async () => ok(data), () => {})
    await updates.load()
    assert.ok(updates.state().error); assert.equal(updates.state().feed, null)
    assert.equal(marketUpdatesTarget(updates.state().feed), null)
  }
})

test('과거 사건·경고 미관측·규칙 변경을 새 실시간 호재나 안전으로 명명하지 않는다', () => {
  assert.equal(marketChangeLabel(change('old', { kind: 'ZONE_NEW', historical: true })), '과거 사건 추가 확인')
  assert.equal(marketChangeLabel(change('old', { kind: 'ZONE_HISTORY' })), '과거 사건 추가 확인')
  assert.equal(marketChangeLabel(change('old-state', { kind: 'ZONE_STATE', historical: true })), '과거 사건 상태 변경')
  assert.equal(marketChangeLabel(change('ended', { kind: 'WARNING_ENDED' })), '경고 미관측 전환')
  assert.equal(marketChangeLabel(change('config', { kind: 'CONFIGURATION' })), '분석 규칙·설정 변경')
})

test('범위가 확인되는 상태 코드만 설명하고 미확인·기준 변경 원문은 추정하지 않는다', () => {
  const row = Object.freeze(change('direction', { kind: 'STATE', key: 'regime.direction', before: 'SIDEWAYS', after: 'UPTREND' }))
  assert.equal(marketChangeValue(row, row.before, 'before'), '중립·조건 혼재')
  assert.equal(marketChangeValue(row, row.after, 'after'), '상승 조건 우세')
  assert.equal(row.before, 'SIDEWAYS')
  assert.equal(marketChangeValue(change('funding'), 'UNVERIFIED_INTERVAL', 'after'), '정산 주기 검증 대기')
  assert.equal(marketChangeValue(change('zone', { kind: 'ZONE_STATE' }), 'INVALIDATED · READY', 'after'), '경계 안쪽 복귀 · 데이터 정상')
  assert.equal(marketChangeValue(change('unknown'), 'NEW_UNKNOWN_STATE', 'before'), '상태 확인 필요 (NEW_UNKNOWN_STATE)')
  assert.equal(marketChangeValue(change('configuration', { kind: 'CONFIGURATION' }), 'VERSION_4', 'before'), 'VERSION_4')
  assert.equal(marketChangeValue(change('null'), null, 'before'), '이전 기록 없음')
})

test('기준과 최신 기록을 모두 읽지 못하면 보류를 표시하고 새 기준 버튼 대상을 만들지 않는다', async () => {
  const updates = createMarketUpdates(7, async () => ok(feed({ status: 'BASELINE_UNAVAILABLE', baseline: null, latest: null,
    through: null, changes: [], comparedPublications: 0 })), () => {})
  await updates.load()
  assert.equal(updates.state().feed.status, 'BASELINE_UNAVAILABLE')
  assert.equal(marketUpdatesTarget(updates.state().feed), null)
})

test('UI는 전체 항목을 렌더링하고 펼치기와 폴링으로 확인 POST를 호출하지 않는다', () => {
  const component = readFileSync(new URL('../src/components/MarketUpdates.vue', import.meta.url), 'utf8')
  assert.match(component, /v-for="change in feed\.changes"/)
  assert.doesNotMatch(component, /\.slice\(|Notification\(|serviceWorker/)
  assert.match(component, /updates\.load\('poll'\).*60_000/)
  assert.match(component, /changesOpen = \(\$event.currentTarget as HTMLDetailsElement\)\.open/)
  assert.match(component, /기존 기준 이후 구간은 비교하지 못한 채 새 기준으로 바뀌어요/)
  assert.match(component, /다음 기록이 남아 있어요/)
  assert.match(component, /이번에 비교한 관측 범위/)
  assert.match(component, /feed\.changes\.length > 0 && !changesOpen/)
  assert.match(component, /accountId: number/)
  assert.match(component, /createMarketUpdates\(props.accountId,/)
})

const accountChanged = () => ({ status: 409, ok: false, json: async () => ({ code: 'MARKET_UPDATES_ACCOUNT_CHANGED' }) })

test('계정 변경 GET 409는 이전 계정 화면과 대기 결과를 비우고 확인을 보내지 않는다', async () => {
  let reads = 0, expired = 0; const calls = []
  const updates = createMarketUpdates(7, async (url, init) => {
    calls.push({ url, init })
    return ++reads === 1 ? ok(feed()) : reads === 2 ? ok(feed({ through: summary('three') })) : accountChanged()
  }, () => {}, () => expired++)
  await updates.load(); await updates.load('poll')
  assert.ok(updates.state().feed); assert.ok(updates.state().pendingFeed)
  await updates.load(); await updates.acknowledge('two')
  assert.equal(updates.state().feed, null); assert.equal(updates.state().pendingFeed, null)
  assert.equal(updates.state().error, 'AUTH'); assert.equal(expired, 1)
  assert.ok(calls.every(call => call.init.headers['X-Market-Updates-Account'] === '7'))
  assert.equal(calls.filter(call => call.init.method === 'POST').length, 0)
})

test('다른 계정 쿠키의 새 CSRF를 받아도 원래 화면 계정을 고정하여 POST409로 거절한다', async () => {
  const calls = []; let expired = 0
  const updates = createMarketUpdates(7, async (url, init) => {
    calls.push({ url, init })
    return url.endsWith('/csrf') ? ok({ headerName: 'X-CSRF-TOKEN', token: 'new-account-token', accountId: 9 })
      : url.endsWith('/acknowledgement') ? accountChanged() : ok(feed())
  }, () => {}, () => expired++)
  await updates.load(); await updates.acknowledge('two')
  const post = calls.find(call => call.init.method === 'POST')
  assert.equal(post.init.headers['X-Market-Updates-Account'], '7')
  assert.equal(post.init.headers['X-CSRF-TOKEN'], 'new-account-token')
  assert.equal(updates.state().feed, null); assert.equal(updates.state().pendingFeed, null)
  assert.equal(updates.state().acknowledgedTarget, null); assert.equal(updates.state().notice, '')
  assert.equal(updates.state().error, 'AUTH'); assert.equal(expired, 1)
})

test('해제 뒤 늦은 계정 변경409는 새 계정 컴포넌트에 로그아웃을 전파하지 않는다', async () => {
  const waiting = deferred(); let expired = 0
  const oldAccount = createMarketUpdates(7, async () => waiting.promise, () => {}, () => expired++)
  const loading = oldAccount.load(); oldAccount.dispose()
  const newAccount = createMarketUpdates(9, async (_url, init) => {
    assert.equal(init.headers['X-Market-Updates-Account'], '9'); return ok(feed())
  }, () => {}, () => expired++)
  await newAccount.load()
  waiting.resolve(accountChanged()); await loading
  assert.equal(expired, 0); assert.equal(newAccount.state().feed.through.id, 'two')
})

test('계정 ID가 없거나 잘못되면 계정 검증 없는 요청을 시작하지 않는다', () => {
  for (const accountId of [undefined, null, 0, -1, 1.5, NaN, Infinity, '7']) {
    assert.throws(() => createMarketUpdates(accountId, async () => ok(feed()), () => {}), /valid updates account/)
  }
})

test('독립 경고 수준의 HIGH와 CAUTION도 기존 위험 설명으로 표시한다', () => {
  const row = change('severity', { kind: 'STATE', key: 'warning.BYBIT.DELEVERAGING.severity' })
  assert.equal(marketChangeValue(row, 'HIGH', 'before'), '관측 위험 높음')
  assert.equal(marketChangeValue(row, 'CAUTION', 'after'), '관측 위험 주의')
})
