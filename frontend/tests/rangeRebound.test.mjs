import test from 'node:test'
import assert from 'node:assert/strict'
import {createServer} from 'vite'
import {createSSRApp} from 'vue'
import {renderToString} from 'vue/server-renderer'
import {readFile} from 'node:fs/promises'
import {rangeFixture,rangeBacktestFixture} from './fixtures/range-rebound.mjs'
import {parseTimingFeed} from '../src/timing.ts'
import {compareRules} from '../src/ruleComparison.ts'
import {rangeNumber} from '../src/rangeRebound.ts'
import {parseBacktestJob,backtestStrategyTitle,backtestStrategyColor} from '../src/backtest.ts'

test('세 기간의 독립 반등 계약을 계정·종목과 연결하고 이전 두 규칙 응답도 보존한다',()=>{
 const f=rangeFixture(),before=structuredClone(f)
 assert.equal(parseTimingFeed(f,f.provider,f.symbol,12).rangePeriods.length,3)
 assert.deepEqual(f,before)
 assert.throws(()=>parseTimingFeed(f,f.provider,f.symbol,13))
 assert.throws(()=>parseTimingFeed(f,f.provider,'SOLUSDT',12))
 delete f.rangePeriods
 const parsed=parseTimingFeed(f,f.provider,f.symbol,12),view=compareRules(parsed,'1d',Date.parse(f.asOf))
 assert.equal(view.rangePending,true);assert.equal(view.trendUsable,true);assert.equal(view.timingUsable,true)
})
test('반등의 미래 마감·중복 기간·조건 누락·비유한 값·매수 조건 위조를 거절한다',()=>{
 for(const change of [
  f=>f.rangePeriods[0].candleThrough='2027-01-01T00:00:00Z',f=>f.rangePeriods[0].asOf='2027-01-01T00:00:00Z',
  f=>f.rangePeriods[1].timeframe='4h',f=>f.rangePeriods[0].metrics.atr=0,f=>f.rangePeriods[0].metrics.price=NaN,
  f=>f.rangePeriods[0].checks[0].passed=false,f=>f.rangePeriods[0].checks[1].id='range-slope',
  f=>f.rangePeriods[0].metrics.roomRiskRatio=.9,f=>f.rangePeriods[0].metrics.invalidation=98,
  f=>f.rangePeriods[0].blockers=['실패'],f=>f.rangePeriods[0].checks[0].passed='true',
  f=>f.rangePeriods[0].state='WAIT',f=>f.rangePeriods[0].state='NOT_APPLICABLE',
  f=>f.source.status='LOADING',f=>f.rangePeriods=null,
 ]){const f=rangeFixture();change(f);assert.throws(()=>parseTimingFeed(f,f.provider,f.symbol,12))}
})
test('MA200와 상위 자료가 보류여도 반등은 독립 사용하고 새 점수를 생성하지 않는다',()=>{
 const f=rangeFixture()
 for(const p of f.periods)Object.assign(p,{quality:'HELD',state:'HELD',score:null,entryScore:null,exitScore:null,rawEntryScore:null,metrics:null,parts:[],blockers:['201봉 부족']})
 for(const p of f.trendState.timeframes)Object.assign(p,{score:null,status:'INSUFFICIENT_DATA',state:'UNKNOWN',contributions:[]})
 Object.assign(f.trendState,{score:null,quality:'INSUFFICIENT_DATA',state:'UNKNOWN'})
 f.source.candleCounts={'4h':62,'1d':62,'1w':62}
 const parsed=parseTimingFeed(f,f.provider,f.symbol,12),v=compareRules(parsed,'1d',Date.parse(f.asOf))
 assert.equal(v.rangeUsable,true);assert.equal(v.rangeState,'BUY_REVIEW');assert.equal(v.trendUsable,false);assert.equal(v.timingUsable,false)
 assert.equal(v.range.score,undefined);assert.equal(v.allSameClose,false)
})
test('HELD는 근거 없는 0 대신 보류이며 오래된 응답과 다음 마감 이후 자료를 숨긴다',()=>{
 const f=rangeFixture(),now=Date.parse(f.asOf),p=f.rangePeriods[1]
 assert.equal(compareRules(f,'1d',now).allSameClose,true)
 for(const n of [now+90001,now-5001]){const view=compareRules(f,'1d',n);assert.equal(view.rangeUsable,false);assert.equal(view.rangeState,'HELD')}
 Object.assign(p,{quality:'HELD',state:'HELD',metrics:null,checks:[],blockers:['연속 마감봉 61개 · 62개 필요']})
 assert.equal(parseTimingFeed(f,f.provider,f.symbol,12).rangePeriods[1].metrics,null)
 assert.deepEqual(compareRules(f,'1d',now).rangeHeldReasons,p.blockers)
 assert.deepEqual(compareRules(f,'1d',now+90001).rangeHeldReasons,[])
 p.blockers=[];assert.throws(()=>parseTimingFeed(f,f.provider,f.symbol,12))
 const moved=rangeFixture();moved.asOf='2026-09-18T08:04:00Z';moved.rangePeriods[0].asOf=moved.asOf
 assert.equal(compareRules(moved,'4h',Date.parse(moved.asOf)).rangeUsable,false)
})
test('작은 알트 가격을 화면에서 0으로 반올림하지 않는다',()=>{
 assert.equal(rangeNumber(.00000001),'0.00000001');assert.equal(rangeNumber(undefined),'—')
})
test('v1 세 방식과 v2 네 방식을 구분하고 저장 제목과 수치를 변경하지 않는다',()=>{
 const job=rangeBacktestFixture(),before=structuredClone(job)
 assert.equal(parseBacktestJob(job,job.request,12).result.strategies.length,4)
 assert.equal(backtestStrategyTitle(job.result.strategies[3]),'횡보장 반등 규칙');assert.deepEqual(job,before)
 assert.equal(new Set(job.result.strategies.map(s=>backtestStrategyColor(s.id))).size,4)
 const old=structuredClone(job);old.result.version='btc-backtest-v1';delete old.result.rangeVersion;old.result.strategies.pop();old.result.regimeAnalysis.strategies.pop()
 assert.equal(parseBacktestJob(old,old.request,12).result.strategies.length,3)
 for(const change of [j=>delete j.result.rangeVersion,j=>j.result.strategies.pop(),j=>j.result.strategies[3].id='timing',j=>j.result.rangeVersion='unproven-v2']){const j=structuredClone(job);change(j);assert.throws(()=>parseBacktestJob(j,j.request,12))}
})
test('반등 거래의 고정 목표·무효화선·봉 수와 점수 없는 진단을 검증한다',()=>{
 const job=rangeBacktestFixture(),range=job.result.strategies.find(s=>s.id==='range')
 assert.equal(parseBacktestJob(job,job.request,12).result.strategies[3].trades[0].analysis.range.holdingBars,1)
 for(const mutate of [
  s=>s.trades[0].analysis.entry.entryScore=70,s=>s.trades[0].analysis.range=null,
  s=>s.trades[0].analysis.range.stop=106,s=>s.trades[0].analysis.range.holdingBars=-1,
  s=>s.trades[0].analysis.range.maxHoldingBars=12,s=>s.trades[0].analysis.exit.state='RANGE_STOP',
  s=>s.trades[0].exitReason='PROFIT_REVIEW',s=>s.trades[0].analysis.entry.rule='timing',
 ]){const bad=structuredClone(job);mutate(bad.result.strategies[3]);assert.throws(()=>parseBacktestJob(bad,bad.request,12))}
 assert.equal(range.trades[0].analysis.entry.metrics.at(-1).unit,'COUNT')
})
test('독립 탭·세 비교·구형 서버 안내와 문단 도움말을 실제 Vue로 렌더링한다',async()=>{
 const server=await createServer({configFile:false,plugins:[(await import('@vitejs/plugin-vue')).default()],server:{middlewareMode:true,hmr:false},appType:'custom',logLevel:'error'})
 try{
  const {default:Panel}=await server.ssrLoadModule('/src/components/InvestmentRuleComparison.vue'),f=rangeFixture(),now=Date.parse(f.asOf)
  const range=await renderToString(createSSRApp(Panel,{feed:f,now,mode:'range'}))
  for(const text of ['id="range-rule-title"','박스·반등 조건과 실패 근거','무효화 참고선','0.04 ≤ 0.10','최소 연속 마감봉은 62개','help-hint-small','role="tooltip"','하단 이탈 후 회복','횡보장 반등 규칙 질문'])assert.ok(range.includes(text),text)
  assert.doesNotMatch(range,/id="legacy-rule-title"|id="timing-rule-title"|\/ 100/)
  const comparison=await renderToString(createSSRApp(Panel,{feed:f,now,mode:'comparison'}))
  for(const id of ['legacy','timing','range'])assert.ok(comparison.includes(`id="${id}-rule-title"`))
  assert.match(comparison,/세 규칙 같은 마감 기준/);assert.match(comparison,/다수결/)
  delete f.rangePeriods
  const legacy=await renderToString(createSSRApp(Panel,{feed:f,now,mode:'comparison'}))
  assert.match(legacy,/새 규칙 서버 적용 대기/);assert.match(legacy,/전체 추세 점수/);assert.match(legacy,/시점 확인 대기/)
  const expired=await renderToString(createSSRApp(Panel,{feed:rangeFixture(),now:now+90001,mode:'range'}))
  assert.doesNotMatch(expired,/0.04 ≤ 0.10/)
  const {default:Diagnostics}=await server.ssrLoadModule('/src/components/BacktestDiagnostics.vue'),report=rangeBacktestFixture().result
  const detail=await renderToString(createSSRApp(Diagnostics,{report:{...report,strategies:[report.strategies[3]]}}))
  for(const text of ['고정한 중심선','무효화선','보유 1봉','RANGE_TARGET','고정 중심선 이상 마감'])assert.ok(detail.includes(text),text)
  assert.doesNotMatch(detail,/진입 70점|기여.*점/)
  const {default:Regimes}=await server.ssrLoadModule('/src/components/BacktestRegimes.vue')
  const regimes=await renderToString(createSSRApp(Regimes,{report}))
  assert.match(regimes,/4가지 방식/);assert.match(regimes,/횡보장 반등 규칙/)
  const {default:Help}=await server.ssrLoadModule('/src/components/BacktestMethodHelp.vue')
  assert.match(await renderToString(createSSRApp(Help,{rangeAvailable:false})),/세 방식은 어떻게 다른가요/)
 }finally{await server.close()}
 const app=await readFile(new URL('../src/App.vue',import.meta.url),'utf8')
 assert.match(app,/@click="workspaceTab = 'range-rule'"/);assert.match(app,/세 규칙 비교/)
})
