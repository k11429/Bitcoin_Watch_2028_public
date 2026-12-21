import test from 'node:test'
import assert from 'node:assert/strict'
import {readFile} from 'node:fs/promises'
import {createServer} from 'vite'
import vue from '@vitejs/plugin-vue'
import {createSSRApp} from 'vue'
import {renderToString} from 'vue/server-renderer'
import {parseTimingFeed} from '../src/timing.ts'
import {defaultRuleMarkets,ruleMarketChoices,ruleMarketKey,ruleSourceLabel} from '../src/ruleMarkets.ts'
import {ethMarket,shibMarket,ruleFixture,holdRuleFixture} from './fixtures/alt-rule-feed.mjs'
const parse=f=>parseTimingFeed(f,ethMarket.provider,ethMarket.symbol,12)
test('alt feed requires exact requested market, current account and explicit research scope',()=>{
 const f=ruleFixture();assert.equal(parse(f).symbol,'ETHUSDT')
 assert.throws(()=>parseTimingFeed(f,'BINANCE_SPOT'))
 assert.throws(()=>parseTimingFeed(f,'BINANCE_SPOT','ETHUSDT'))
 assert.throws(()=>parseTimingFeed(f,'BINANCE_SPOT','SHIBUSDT',12))
 assert.throws(()=>parseTimingFeed(f,'UPBIT','KRW-ETH',12))
 for(const change of [v=>v.accountId=13,v=>v.application=null,v=>v.source=null,v=>v.application.scope='BTC',v=>v.application.policyVersion='proven',v=>v.application.notes=null]){const v=ruleFixture();change(v);assert.throws(()=>parse(v))}
})
test('BTC response and existing rule versions remain backward compatible',()=>{
 for(const m of defaultRuleMarkets){const f=ruleFixture(m);assert.equal(parseTimingFeed(f,m.provider).symbol,m.symbol)}
 const low=ruleFixture(shibMarket);low.periods[0].metrics.price=.00000123
 assert.equal(parseTimingFeed(low,shibMarket.provider,shibMarket.symbol,12).periods[0].metrics.price,.00000123)
})
test('source failures cannot carry current scores and unknown collection fields are rejected',()=>{
 for(const status of ['LOADING','DISABLED','SOURCE_UNAVAILABLE','STALE','NOT_LISTED','CAUTION','BUSY']){
  const f=ruleFixture();f.source.status=status;assert.throws(()=>parse(f))
  assert.equal(parse(holdRuleFixture(f,status)).periods[0].score,null)
  assert.ok(ruleSourceLabel(status))
 }
 for(const change of [f=>f.source.candleCounts['4h']=251,f=>f.source.candleCounts['1w']=-1,f=>f.source.candleCounts['1d']=1.5,f=>delete f.source.candleCounts['1w'],f=>f.source.fetchedAt=null,f=>f.source.fetchedAt='2099-01-01T00:00:00Z',f=>f.source.status='OK']){const f=ruleFixture();change(f);assert.throws(()=>parse(f))}
})
test('short listing history can hold weekly analysis without inventing missing scores',()=>{
 const f=ruleFixture(),h=holdRuleFixture(ruleFixture())
 f.periods[2]=h.periods[2];f.trendState.timeframes[2]=h.trendState.timeframes[2];f.source.candleCounts['1w']=100
 assert.equal(parse(f).periods[0].score,63);assert.equal(parse(f).periods[2].score,null)
})
test('choices are venue-specific, include BTC defaults and deduplicate watchlist BTC',()=>{
 const upbit={...ethMarket,provider:'UPBIT',symbol:'KRW-ETH',quote:'KRW'}
 const choices=ruleMarketChoices([ethMarket,upbit,...defaultRuleMarkets])
 assert.equal(choices.length,4);assert.equal(new Set(choices.map(ruleMarketKey)).size,4)
})
test('alt UI binds long-history backtests to the selected asset and preserves BTC execution',async()=>{
 const server=await createServer({configFile:false,plugins:[vue()],server:{middlewareMode:true,hmr:false},appType:'custom',logLevel:'error'})
 try{
  const {default:Overview}=await server.ssrLoadModule('/src/components/InvestmentMarketOverview.vue')
  const html=await renderToString(createSSRApp(Overview,{provider:ethMarket.provider,market:ethMarket,accountId:12,mode:'comparison'}))
  for(const word of ['ETHUSDT','ETH 가격 규칙','종목별 성과 검증 전','같은 종목의 상위 기간','200개 주봉','201개','ETH 장기 이력으로 비교해요','장기 이력 수집·백테스트 실행','요청 시작 · UTC'])assert.ok(html.includes(word),word)
  assert.doesNotMatch(html,/ETH 과거 성과 비교는 아직 준비 중|BTC · BTCUSDT|BTC · BINANCE/)
  const btc=await renderToString(createSSRApp(Overview,{provider:'BINANCE_SPOT',market:defaultRuleMarkets[0],accountId:12,mode:'comparison'}))
  assert.match(btc,/백테스트 실행/);assert.doesNotMatch(btc,/알트 규칙 적용 범위/)
  const {default:Comparison}=await server.ssrLoadModule('/src/components/InvestmentRuleComparison.vue')
  const held=holdRuleFixture(ruleFixture());held.trendState.timeframes[1].warnings=['가격 계산 정밀도 검증 실패 · 수집 자료 분석 제외']
  const reason=await renderToString(createSSRApp(Comparison,{feed:held,now:Date.parse(held.asOf),mode:'legacy',backtestAvailable:false}))
  assert.match(reason,/가격 계산 정밀도 검증 실패/)
  const stale=await renderToString(createSSRApp(Comparison,{feed:held,now:Date.parse(held.asOf)+90001,mode:'legacy',backtestAvailable:false}))
  assert.doesNotMatch(stale,/가격 계산 정밀도 검증 실패/)
 }finally{await server.close()}
})
test('market and account boundaries dispose requests and keep AI scopes stable before a response',async()=>{
 const source=await readFile(new URL('../src/components/InvestmentMarketOverview.vue',import.meta.url),'utf8')
 const workspace=await readFile(new URL('../src/components/RuleWorkspace.vue',import.meta.url),'utf8')
 const comparison=await readFile(new URL('../src/components/InvestmentRuleComparison.vue',import.meta.url),'utf8')
 const app=await readFile(new URL('../src/App.vue',import.meta.url),'utf8')
 assert.match(source,/'X-Watchlist-Account'/);assert.match(source,/if\(disposed\)return/)
 assert.match(source,/onBeforeUnmount.*disposed=true;request\?\.abort/)
 assert.match(workspace,/:key="`\$\{accountId\}:\$\{ruleMarketKey\(target\)\}`"/)
 assert.match(workspace,/const allowed=computed\(\(\)=>target.value&&\(isDefault.value\|\|!!data.value\)\)/)
 assert.match(comparison,/marketKey\?\?/)
 assert.match(app,/@rules="openWatchlistRules"/);assert.match(app,/selectedRuleMarket.value = null/)
})
