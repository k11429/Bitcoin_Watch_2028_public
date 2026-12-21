import test from 'node:test'
import assert from 'node:assert/strict'
import {compareRules,legacySignal} from '../src/ruleComparison.ts'
import {createServer} from 'vite'
import {createSSRApp} from 'vue'
import {renderToString} from 'vue/server-renderer'
import {readFile} from 'node:fs/promises'

const at='2026-09-12T04:10:00Z',now=Date.parse(at)
function fixture(){
 const closes={'4h':'2026-09-12T04:00:00Z','1d':'2026-09-12T00:00:00Z','1w':'2026-09-07T00:00:00Z'}
 const periods=['4h','1d','1w'].map(timeframe=>({timeframe,asOf:at,candleThrough:closes[timeframe],quality:'READY',state:'WAIT',score:70,entryScore:49,exitScore:10,rawEntryScore:60,parts:[],blockers:['회복 마감 확인 대기'],notes:[],inputHash:'a'.repeat(64),ruleVersion:'btc-timing-v1',context:{timeframe:timeframe==='4h'?'1d':'1w',status:'READY',score:50,candleThrough:closes[timeframe==='4h'?'1d':'1w']}}))
 return {asOf:at,ruleVersion:'btc-timing-v1',provider:'UPBIT',symbol:'KRW-BTC',periods,trendState:{asOf:at,score:91,timeframes:periods.map(p=>({timeframe:p.timeframe,asOf:p.candleThrough,status:'READY',score:48,warnings:[],contributions:[{id:'price-ma200',points:9,maximumPoints:9,explanation:'검수용 이동평균'}]}))}}
}
test('legacy trade conditions preserve cash and holding state at the 40/60 boundaries',()=>{
 for(const [score,kind] of [[0,'sell'],[39,'sell'],[40,'keep'],[59,'keep'],[60,'buy'],[100,'buy'],[null,'held'],[-1,'held'],[101,'held'],[NaN,'held']])assert.equal(legacySignal(score).kind,kind)
 assert.match(legacySignal(48).detail,/보유.*현금/)
})
test('comparison uses the selected full trend score and timing state, never a score winner',()=>{
 const f=fixture(),view=compareRules(f,'1d',now)
 assert.equal(view.trendScore,48);assert.equal(view.legacy.kind,'keep');assert.equal(view.timing.score,70);assert.equal(view.state,'WAIT');assert.equal(view.sameClose,true)
 assert.match(view.note,/시점을 기다려/)
 f.trendState.timeframes[1].score=65
 assert.doesNotMatch(compareRules(f,'1d',now).note,/충돌|우월|승리/)
 f.periods[1].state='PROFIT_REVIEW';assert.match(compareRules(f,'1d',now).note,/실제 이익 중인/)
})
test('failed, expired and unequal closes never produce a same-close comparison',()=>{
 const f=fixture()
 for(const view of [compareRules(null,'1d',now),compareRules(f,'1d',now,true),compareRules(f,'1d',now+90001),compareRules(f,'1d',now-5001)]){
  assert.equal(view.sameClose,false);assert.equal(view.trendScore,null);assert.equal(view.state,'HELD')
 }
 f.trendState.timeframes[1].asOf='2026-09-11T23:00:00Z'
 const v=compareRules(f,'1d',now);assert.equal(v.trendUsable,true);assert.equal(v.timingUsable,true);assert.equal(v.sameClose,false);assert.match(v.note,/기준 마감이 달라/)
})
test('fresh held reasons survive while stale reasons and stale context are withheld',()=>{
 const f=fixture();Object.assign(f.periods[1],{quality:'HELD',state:'HELD',score:null,entryScore:null,exitScore:null,rawEntryScore:null,blockers:['201개 봉이 필요해요.']})
 assert.deepEqual(compareRules(f,'1d',now).heldReasons,['201개 봉이 필요해요.'])
 assert.deepEqual(compareRules(f,'1d',now+90001).heldReasons,[])
 assert.deepEqual(compareRules(f,'1d',now,true).heldReasons,[])
 const risk=fixture();risk.periods[1].state='REDUCE_REVIEW';risk.periods[1].context.candleThrough='2026-08-31T00:00:00Z'
 const view=compareRules(risk,'1d',now);assert.equal(view.contextUsable,false);assert.equal(view.state,'REDUCE_REVIEW');assert.equal(view.timingUsable,true)
 risk.trendState.timeframes[1].status='PARTIAL';assert.equal(compareRules(risk,'1d',now).trendUsable,true)
})
test('both cards render full trend, timing blockers, distinct scales and held explanations',async()=>{
 const server=await createServer({server:{middlewareMode:true,hmr:false},appType:'custom',logLevel:'error'})
 try{
  const {default:Comparison}=await server.ssrLoadModule('/src/components/InvestmentRuleComparison.vue')
  const f=fixture(),html=await renderToString(createSSRApp(Comparison,{feed:f,now}))
  for(const word of ['전체 추세 점수','보유·현금 상태 유지','시점 확인 대기','회복 마감 확인 대기','시점 균형','승률이나 상승 확률이 아니에요','단순 보유','같은 마감 기준'])assert.ok(html.includes(word),word)
  assert.match(html,/전체 추세 점수 48 \/ 100/);assert.doesNotMatch(html,/전체 추세 점수 91/)
  f.periods[1].quality='HELD';f.periods[1].state='HELD';f.periods[1].blockers=['변동폭 부족 검수']
  const held=await renderToString(createSSRApp(Comparison,{feed:f,now}));assert.match(held,/변동폭 부족 검수/)
  const expired=await renderToString(createSSRApp(Comparison,{feed:f,now:now+90001}));assert.doesNotMatch(expired,/변동폭 부족 검수/);assert.match(expired,/추세 자료 확인 중/)
 }finally{await server.close()}
})

test('individual rule tabs render only the chosen rule while comparison retains both',async()=>{
 const server=await createServer({configFile:false,plugins:[(await import('@vitejs/plugin-vue')).default()],server:{middlewareMode:true,hmr:false},appType:'custom',logLevel:'error'})
 try{
  const {default:Comparison}=await server.ssrLoadModule('/src/components/InvestmentRuleComparison.vue')
  for(const mode of ['legacy','timing','comparison']){
   const html=await renderToString(createSSRApp(Comparison,{feed:fixture(),now,mode}))
   assert.equal(html.includes('id="legacy-rule-title"'),mode!=='timing')
   assert.equal(html.includes('id="timing-rule-title"'),mode!=='legacy')
   assert.equal(html.includes('class="rule-differences"'),mode==='comparison')
   assert.doesNotMatch(html,/기존 규칙|신규 규칙|기존 추세·신규 시점/)
   if(mode==='legacy'){assert.match(html,/추세 방향 규칙 질문/);assert.doesNotMatch(html,/class="timing-main-state"/)}
   if(mode==='timing'){assert.match(html,/매매 시점 규칙 질문/);assert.doesNotMatch(html,/class="legacy-score-row"/)}
  }
 }finally{await server.close()}
})

test('rule pages are independent of personal holdings and main shortcut targets comparison',async()=>{
 const app=await readFile(new URL('../src/App.vue',import.meta.url),'utf8')
 const personal=await readFile(new URL('../src/components/InvestmentWorkspace.vue',import.meta.url),'utf8')
 const overview=await readFile(new URL('../src/components/InvestmentMarketOverview.vue',import.meta.url),'utf8')
 const css=await readFile(new URL('../src/style.css',import.meta.url),'utf8')
 const comparison=await readFile(new URL('../src/components/InvestmentRuleComparison.vue',import.meta.url),'utf8')
 const launcher=await readFile(new URL('../src/components/AssistantLauncher.vue',import.meta.url),'utf8')
 for(const tab of ['trend-rule','timing-rule','rule-comparison'])assert.ok(app.includes(`@click="workspaceTab = '${tab}'"`))
 assert.match(app,/class="trend-rule-chat-link" @click="openBtcRules"/)
 assert.match(app,/function openBtcRules\(\) \{ selectedRuleMarket.value = null; workspaceTab.value = 'rule-comparison'/)
 assert.doesNotMatch(personal,/import InvestmentMarketOverview|<InvestmentMarketOverview|<InvestmentBacktest/)
 assert.match(overview,/v-show="mode==='comparison'"/)
 assert.match(overview,/:mode="mode"/)
 assert.match(css,/\.regime-summary>\.trend-rule-chat-link[^}]+background:#132e22/)
 assert.equal((comparison.match(/:disabled="!assistant\?\.canOpen"/g)??[]).length,2)
 assert.match(launcher,/defineExpose\(\{ open, canOpen \}\)/)
})
