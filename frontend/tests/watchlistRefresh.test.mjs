import test from 'node:test'
import assert from 'node:assert/strict'
import { readFile } from 'node:fs/promises'
import { createServer } from 'vite'
import { createSSRApp } from 'vue'
import { renderToString } from 'vue/server-renderer'
import { createWatchlistRefresh, ruleRefreshResult, refreshSummary } from '../src/watchlistRefresh.ts'
import { batchList, batchRules, batchSignal, ethMarket, shibMarket } from './fixtures/watchlist-refresh.mjs'

function harness(handle, markets = [ethMarket]) {
 let clock = Date.parse('2026-09-23T00:00:00Z'), state, expired = 0, completed = 0, outstanding = 0, max = 0
 const calls = [], updates = []
 const runner = createWatchlistRefresh({ accountId: 12, now: () => clock, update: s => { state = s; updates.push(s) }, expired: () => expired++, completed: () => completed++,
 sleep: async ms => { clock += ms }, fetch: async (input, init) => {
  const url = new URL(input, 'http://test'), at = new Date(clock).toISOString()
  calls.push({ url, init }); outstanding++; max = Math.max(max, outstanding)
  try {
   if (url.pathname === '/api/me/watchlist') return Response.json(batchList(markets, at))
   return await handle(url, at, init, calls)
  } finally { outstanding-- }
 } })
 return { runner, calls, updates, advance: ms => clock += ms, get state() { return state }, get expired() { return expired }, get completed() { return completed }, get max() { return max } }
}
const normal = (url, at) => { const market = url.searchParams.get('symbol') === 'SHIBUSDT' ? shibMarket : ethMarket; return Response.json(url.pathname.includes('timing') ? batchRules(market, at) : batchSignal(market, at)) }
test('전체 관심종목의 규칙과 Signal을 순서대로 확인하며 같은 계정 헤더를 유지한다', async () => {
 const h = harness(normal, [ethMarket, shibMarket]); await h.runner.start()
 assert.equal(h.max, 1); assert.equal(h.completed, 1); assert.equal(h.calls.length, 5)
 assert.deepEqual(h.calls.slice(1).map(c => c.url.searchParams.get('symbol')), ['ETHUSDT','ETHUSDT','SHIBUSDT','SHIBUSDT'])
 assert.ok(h.calls.every(c => c.init.headers['X-Watchlist-Account'] === '12' && c.init.cache === 'no-store' && c.init.method === undefined))
 assert.deepEqual(refreshSummary(h.state), { total: 2, done: 2, held: 0, failed: 0, waiting: 0, cancelled: 0 })
 assert.ok(h.state.rows.every(r => r.rules.phase === 'ready' && r.signal.phase === 'ready'))
})
test('최신 자료는 재사용하고 실행 중·60초 이내 반복 클릭을 합친다', async () => {
 const h = harness(normal); await Promise.all([h.runner.start(), h.runner.start()]); await h.runner.start()
 assert.equal(h.calls.length, 3); h.advance(60_000); await h.runner.start(); assert.equal(h.calls.length, 6)
})
test('진짜 수집 중이면 15초 상태 확인 후 다음 경로로 이동한다', async () => {
 let rules = 0
 const h = harness((url, at) => url.pathname.includes('timing') ? Response.json(batchRules(ethMarket, at, ++rules === 1 ? 'LOADING' : 'READY', rules === 1)) : normal(url, at))
 await h.runner.start(); assert.equal(rules, 2); assert.equal(h.calls.length, 4)
 assert.ok(h.updates.some(s => s.rows[0]?.rules.phase === 'running' && s.rows[0]?.rules.message.includes('서버 수집')))
 assert.equal(h.state.rows[0].rules.phase, 'ready')
})
test('주봉 부족과 Signal 판단 보류를 성공·수집 중·실패로 오표시하지 않는다', async () => {
 const h = harness((url, at) => {
  if (!url.pathname.includes('timing')) return Response.json(batchSignal(ethMarket, at, 'HELD'))
  const f = batchRules(ethMarket, at); f.source.candleCounts['1w'] = 118
  Object.assign(f.periods[2], {quality:'HELD',state:'HELD',score:null,entryScore:null,exitScore:null,rawEntryScore:null,metrics:null,parts:[],blockers:['주봉 부족']})
  return Response.json(f)
 }); await h.runner.start()
 assert.equal(h.calls.length, 3); assert.equal(h.state.rows[0].rules.phase, 'held'); assert.equal(h.state.rows[0].signal.phase, 'held')
 assert.match(h.state.rows[0].rules.notes.join(' '), /주간 이력 118개/); assert.equal(refreshSummary(h.state).failed, 0)
})
test('개별 경로의 HTTP 오류는 다른 경로·다음 종목을 막지 않는다', async () => {
 const h = harness((url, at) => url.pathname.includes('timing') && url.searchParams.get('symbol') === 'ETHUSDT' ? new Response('', {status:503}) : normal(url, at), [ethMarket, shibMarket])
 await h.runner.start(); assert.equal(h.calls.length, 5); assert.equal(h.state.rows[0].rules.phase, 'failed'); assert.equal(h.state.rows[1].rules.phase, 'ready')
})
test('429이면 나머지 경로를 요청하지 않고 Retry-After를 지킨다', async () => {
 const h = harness(() => new Response('', {status:429, headers:{'Retry-After':'300'}}), [ethMarket, shibMarket])
 await h.runner.start(); assert.equal(h.calls.length, 2); assert.match(h.state.error, /요청 제한/); assert.equal(h.completed, 0)
 assert.equal(refreshSummary(h.state).done, 0); h.advance(299_000); await h.runner.start(); assert.equal(h.calls.length, 2)
})
test('401·403·409·412는 전체 중단·개인 결과 제거·로그인 만료를 전달한다', async () => {
 for (const status of [401,403,409,412]) {
  const h = harness(() => new Response('', {status}), [ethMarket,shibMarket]); await h.runner.start()
  assert.equal(h.calls.length, 2); assert.equal(h.expired, 1); assert.deepEqual(h.state.rows, []); assert.equal(h.completed, 0)
 }
})
test('등록 삭제 404는 해당 종목의 다음 경로를 생략하고 다른 종목은 확인한다', async () => {
 const h = harness((url, at) => url.searchParams.get('symbol') === 'ETHUSDT' ? new Response('', {status:404}) : normal(url,at), [ethMarket,shibMarket])
 await h.runner.start(); assert.equal(h.calls.length, 4); assert.equal(h.state.rows[0].signal.phase, 'held'); assert.equal(h.state.rows[1].signal.phase, 'ready')
})
test('수집 플래그가 끝없이 유지돼도 2분 뒤 재확인 필요로 끝낸다', async () => {
 const h = harness((url, at) => url.pathname.includes('timing') ? Response.json(batchRules(ethMarket, at, 'LOADING', true)) : normal(url,at))
 await h.runner.start(); assert.equal(h.calls.filter(c => c.url.pathname.includes('timing')).length, 8)
 assert.equal(h.state.rows[0].rules.phase, 'waiting'); assert.equal(h.state.rows[0].signal.phase, 'ready'); assert.equal(h.state.running, false)
})
test('재시도 대기·원천 실패·비활성은 실제 수집 중이 아니면 대기 루프를 만들지 않는다', async () => {
 for (const [status, phase] of [['BUSY','waiting'],['STALE','waiting'],['SOURCE_UNAVAILABLE','failed'],['DISABLED','held'],['CAUTION','held']]) {
  const h = harness((url, at) => url.pathname.includes('timing') ? Response.json(batchRules(ethMarket,at,status,false)) : normal(url,at)); await h.runner.start()
  assert.equal(h.calls.length,3); assert.equal(h.state.rows[0].rules.phase,phase)
 }
})
test('응답 계정·종목 불일치와 오래된 응답은 정상으로 표시하지 않는다', async () => {
 for (const change of [f=>f.accountId=999, f=>f.symbol='SOLUSDT', f=>f.asOf='2020-01-01T00:00:00Z']) {
  const h = harness((url,at) => { if(!url.pathname.includes('timing')) return normal(url,at); const f=batchRules(ethMarket,at);change(f);return Response.json(f) }); await h.runner.start()
  assert.equal(h.state.rows[0].rules.phase,'failed')
 }
})
test('취소 후 늦은 응답이 도착해도 다음 종목 요청·완료 신호를 만들지 않는다', async () => {
 let resolve, requested
 const waiting=new Promise(r=>requested=r)
 const h=harness(()=>{requested();return new Promise(r=>resolve=r)},[ethMarket,shibMarket])
 const job=h.runner.start();await waiting;h.runner.cancel();resolve(Response.json(batchRules(ethMarket,'2026-09-23T00:00:00Z')));await job
 assert.equal(h.calls.length,2);assert.equal(h.completed,0);assert.equal(h.state.running,false);assert.equal(refreshSummary(h.state).done,0)
 assert.ok(h.state.rows.every(r=>r.rules.phase==='cancelled'&&r.signal.phase==='cancelled'))
})
test('계정 컴포넌트 폐기 후 늦은 응답은 화면을 갱신하지 않는다', async () => {
 let resolve, requested;const waiting=new Promise(r=>requested=r)
 const h=harness(()=>{requested();return new Promise(r=>resolve=r)})
 const job=h.runner.start();await waiting;h.runner.dispose();const count=h.updates.length;resolve(Response.json(batchRules()));await job
 assert.equal(h.updates.length,count);assert.equal(h.completed,0);await h.runner.start();assert.equal(h.calls.length,2)
})
test('빈 관심목록은 종목 분석을 호출하지 않는다', async () => {
 const h=harness(()=>{throw Error('must not call')},[]);await h.runner.start();assert.equal(h.calls.length,1);assert.equal(h.state.rows.length,0);assert.equal(h.state.error,'')
})
test('Signal 미래·누락·오래된 원천 수신 시각은 최신 자료 확인으로 승격하지 않는다',async()=>{
 for(const stamp of [null,'2027-01-01T00:00:00Z','2020-01-01T00:00:00Z']){
  const h=harness((url,at)=>{if(url.pathname.includes('timing'))return normal(url,at);const f=batchSignal(ethMarket,at);f.analysis.fetchedAt=stamp;return Response.json(f)})
  await h.runner.start();assert.equal(h.state.rows[0].signal.phase,'failed')
 }
})
test('한 종목의 실패와 보류가 겹쳐도 종목별 요약 수를 중복하지 않는다',async()=>{
 const h=harness((url,at)=>url.pathname.includes('timing')?new Response('',{status:503}):Response.json(batchSignal(ethMarket,at,'HELD')))
 await h.runner.start();assert.deepEqual(refreshSummary(h.state),{total:1,done:1,held:0,failed:1,waiting:0,cancelled:0})
 assert.equal(h.state.rows[0].signal.phase,'held')
})
test('요청 자체가 멈춰도 타임아웃으로 중단하고 다음 경로를 확인한다',async t=>{
 t.mock.timers.enable({apis:['setTimeout']})
 let requested;const waiting=new Promise(r=>requested=r)
 const h=harness((url,at,init)=>url.pathname.includes('timing')?new Promise((resolve,reject)=>{requested();init.signal.addEventListener('abort',()=>reject(new DOMException('timeout','AbortError')),{once:true})}):normal(url,at))
 const job=h.runner.start();await waiting;t.mock.timers.tick(15_001);await job
 assert.equal(h.state.rows[0].rules.phase,'failed');assert.equal(h.state.rows[0].signal.phase,'ready');assert.equal(h.calls.length,3)
})
test('세 규칙 응답 누락은 전체 확인으로 표시하지 않으며 BTC 강제 수집도 주장하지 않는다',()=>{
 const f=batchRules();delete f.rangePeriods;assert.equal(ruleRefreshResult(f).phase,'held')
 const btc=batchRules({provider:'BINANCE_SPOT',asset:'BTC',symbol:'BTCUSDT',quote:'USDT',name:'비트코인'});assert.match(ruleRefreshResult(btc).notes.join(' '),/강제하지 않아요/)
})
test('실제 공통 버튼 렌더링은 기본 접힘·자동 호출 없음·계정별 수명과 탭 밖 배치를 유지한다',async()=>{
 const server=await createServer({server:{middlewareMode:true,hmr:false,ws:false}})
 try { const {default:Component}=await server.ssrLoadModule('/src/components/WatchlistRefreshBar.vue')
  const html=await renderToString(createSSRApp(Component,{accountId:12}))
  assert.match(html,/관심종목 분석 일괄 갱신/);assert.match(html,/aria-busy="false"/);assert.doesNotMatch(html,/<details[^>]*\bopen\b/)
  assert.match(html,/최신 자료는 재사용/);assert.match(html,/장기 백테스트/)
 }finally{await server.close()}
 const app=await readFile(new URL('../src/App.vue',import.meta.url),'utf8')
 assert.match(app,/<\/nav>\s*<WatchlistRefreshBar v-if="user" :key="user.id"/)
 assert.doesNotMatch(app,/<(?:RuleWorkspace|SignalPanel)[^>]*:key="[^"]*watchlistRefreshRevision/)
})
