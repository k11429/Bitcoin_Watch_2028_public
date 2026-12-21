import test from 'node:test'
import assert from 'node:assert/strict'
import {parseFlowReport,parseEtfEntries,flowLabel,flowNumber,flowTime,evidenceHelp} from '../src/marketFlow.ts'
import {flowFixture} from './fixtures/market-flow.mjs'

test('v2 accepts explained conditions but never an unsupported confirmed regime',()=>{const r=flowFixture();r.current.version='market-flow-v2.0';r.current.candidates[0].status='MET';r.current.candidates[0].conditions.forEach(c=>c.status='MET');r.current.state=r.current.candidates[0].code;assert.equal(parseFlowReport(r).current.state,r.current.state);r.current.candidates[0].conditions[0].status='UNKNOWN';assert.throws(()=>parseFlowReport(r))})
test('v2 preserves multiple matched candidates as ambiguous instead of dropping one',()=>{const r=flowFixture();r.current.version='market-flow-v2.0';for(const c of r.current.candidates.slice(0,2)){c.status='MET';c.conditions.forEach(x=>x.status='MET')}r.current.state='AMBIGUOUS';assert.equal(parseFlowReport(r).current.state,'AMBIGUOUS');r.current.state=r.current.candidates[0].code;assert.throws(()=>parseFlowReport(r))})
test('v2 explains collection gaps and maturity distinctly',()=>{assert.equal(flowLabel('COLLECTING'),'비교 구간 수집 중');assert.equal(flowLabel('GAP'),'수집 공백 · 판단 제외');assert.equal(flowLabel('NO_TRADES'),'정상 연결 · 체결 없음');assert.equal(flowLabel('NOT_MATURED'),'관측 기간 경과 대기')})
test('v2 stream and alert metadata are validated',()=>{const r=flowFixture();r.streams=[];assert.throws(()=>parseFlowReport(r));delete r.streams;r.alerts=[{id:'not-an-id'}];assert.throws(()=>parseFlowReport(r))})
test('incomplete stage remains unknown without neutral or probability substitution',()=>{const r=parseFlowReport(flowFixture());assert.equal(r.current.state,'INSUFFICIENT_DATA');assert.equal(flowLabel(r.current.supplyPressure),'판단 보류');assert.equal(flowNumber(null),'—');assert.equal(flowNumber(0,'USD'),'0.00 USD')})
test('percent display does not multiply already-normalized funding again',()=>assert.equal(flowNumber(.01,'%'),'0.01 %'))
test('rejects wrong version, market, score integration and unjustified confirmed regime',()=>{for(const edit of [{version:'x'},{market:'ETH'},{includedInScores:true},{historicalReplayEligible:true},{state:'SPOT_SUPPORTED_RALLY'},{supplyPressure:'LOW'}]){const r=flowFixture();Object.assign(r.current,edit);assert.throws(()=>parseFlowReport(r))}})
test('coverage must count actual unique usable evidence',()=>{const r=flowFixture();r.current.usableEvidence=9;assert.throws(()=>parseFlowReport(r));const d=flowFixture();d.current.evidence[1]=d.current.evidence[0];assert.throws(()=>parseFlowReport(d))})
test('future receipt cannot pass ready evidence',()=>{const r=flowFixture();Object.assign(r.current.evidence[0],{usable:true,status:'READY',value:80000,windowEnd:'2026-09-23T00:00:00Z',availableAt:'2026-09-23T01:00:00Z'});r.current.usableEvidence=1;assert.throws(()=>parseFlowReport(r))})
test('ETF pending total must be null, not zero',()=>{const r=flowFixture();r.current.etf.windows[0].netUsd=0;assert.throws(()=>parseFlowReport(r))})
test('ETF reported zero has a true meaning, with full provenance',()=>{const e={id:'00000000-0000-4000-8000-000000000001',tradeDate:'2026-09-22',revision:1,status:'REPORTED',netUsd:0,completeCoverage:true,publishedAt:'2026-09-22T21:00:00Z',availableAt:'2026-09-23T00:00:00Z',sourceUrl:'https://farside.co.uk/btc/',coverageId:'FARSIDE_US_SPOT_BTC_DAILY_TOTAL_V1',note:'checked',payloadHash:'a'.repeat(64)};assert.equal(parseEtfEntries([e])[0].netUsd,0);for(const edit of [{status:'PENDING'},{completeCoverage:false},{publishedAt:null},{sourceUrl:'javascript:alert(1)'},{publishedAt:'2026-09-24T00:00:00Z'}])assert.throws(()=>parseEtfEntries([{...e,...edit}]))})
test('format includes year date time and KST and help explains unusable raw value',()=>{assert.match(flowTime('2026-09-22T15:02:00Z'),/2026/);assert.match(flowTime('2026-09-22T15:02:00Z'),/KST/);assert.match(evidenceHelp(flowFixture().current.evidence[0]).map(x=>x.body).join('\n'),/판단에서 제외/)})
test('real Vue SSR renders four axes, conditions, admin form and history dialog',async()=>{
 const {createServer}=await import('vite'),{createSSRApp}=await import('vue'),{renderToString}=await import('vue/server-renderer');const server=await createServer({server:{middlewareMode:true,hmr:false,ws:false}})
 try{const {default:panel}=await server.ssrLoadModule('/src/components/MarketFlowPanel.vue');const ctx={};const html=await renderToString(createSSRApp(panel,{isAdmin:true,initialReport:flowFixture()}),ctx)
 for(const word of ['시장 국면·수급 추적','현물·파생 동력','공급 압력','자료 상태','국면별 조건·반증','시간별 평가 이력','관리자','US$m','KST'])assert.ok(html.includes(word),word)
 assert.match(ctx.teleports?.body??'',/당시 수급 평가와 근거/)
 const viewer=await renderToString(createSSRApp(panel,{isAdmin:false,initialReport:flowFixture()}));assert.ok(!viewer.includes('ETF 자료 확인 입력 · 관리자'))
 }finally{await server.close()}
})
