import test from 'node:test'
import assert from 'node:assert/strict'
import {validDiagnostics,holdingTime,decisionTitle} from '../src/backtestDiagnostics.ts'
import {createServer} from 'vite'
import {createSSRApp} from 'vue'
import {renderToString} from 'vue/server-renderer'

const start='2026-01-02T00:00:00Z',exit='2026-01-03T00:00:00Z',end='2026-01-04T00:00:00Z'
const decision=(at)=>({rule:'timing',state:'BUY_REVIEW',candleThrough:at,trendScore:null,entryScore:75,exitScore:10,
 reasons:[{label:'회복 확인',entryPoints:25,exitPoints:0,detail:'당시 마감에서 확인한 근거'}],metrics:[{label:'현재 RSI',value:48,unit:'POINT'}],blockers:[]})
function fixture(){
 const report={evaluationFrom:start,evaluationThrough:end,request:{provider:'UPBIT',feePercent:0,slippagePercent:0}}
 const strategy={id:'timing',title:'새 시점 규칙',returnPercent:10,completedTrades:1,openPosition:false,
  trades:[{signalAt:start,entryAt:start,exitSignalAt:exit,exitAt:exit,entryPrice:100,exitPrice:110,netReturnPercent:10,exitReason:'REDUCE_REVIEW',closed:true,
   analysis:{valuedAt:exit,holdingSeconds:86400,rawEntryPrice:100,rawEndPrice:110,grossReturnPercent:10,slippageImpactPp:0,feeImpactPp:0,costImpactPp:0,startingEquity:1,endingEquity:1.1,contributionPp:10,entry:decision(start),exit:{...decision(exit),state:'REDUCE_REVIEW'}}}],
  analysis:{version:'btc-backtest-diagnostics-v1',grossReturnPercent:10,slippageImpactPp:0,feeImpactPp:0,costImpactPp:0,cashIntervals:[{from:exit,through:end,fromPrice:110,throughPrice:99,priceChangePercent:-10,ending:'EVALUATION_END'}]}}
 report.strategies=[strategy]
 return {report,strategy}
}
test('diagnostics reconcile trade amounts, cost bridge and cash intervals',()=>{
 const {report,strategy}=fixture();assert.equal(validDiagnostics(strategy,report),true)
 assert.equal(holdingTime(129600),'1.5일');assert.equal(holdingTime(14400),'4시간')
 assert.match(decisionTitle(strategy.trades[0].analysis.exit,true),/위험 축소/)
})
test('rejects shifted evidence, wrong PnL, cost mismatch and invented waiting periods',()=>{
 for(const change of [
  s=>s.analysis.grossReturnPercent=12,s=>s.trades[0].analysis.contributionPp=9,
  s=>s.trades[0].analysis.entry.candleThrough=end,s=>s.trades[0].analysis.rawEndPrice=111,
  s=>s.trades[0].analysis.holdingSeconds=3600,s=>s.trades[0].analysis.feeImpactPp=-1,
  s=>s.trades[0].analysis.entry.metrics[0].value=Infinity,s=>s.trades[0].analysis.exit.rule='trend',
  s=>s.analysis.cashIntervals[0].from=start,s=>s.analysis.cashIntervals[0].priceChangePercent=10,
  s=>s.analysis.cashIntervals=[],s=>s.analysis.version='future-version',
 ]){const {report,strategy}=fixture();change(strategy);assert.equal(validDiagnostics(strategy,report),false)}
})
test('legacy absence is unavailable and never fabricated as zero costs',()=>{
 const {report,strategy}=fixture();delete strategy.analysis;delete strategy.trades[0].analysis
 assert.equal(validDiagnostics(strategy,report),true)
 strategy.analysis={version:'btc-backtest-diagnostics-v1'};assert.equal(validDiagnostics(strategy,report),false)
})
test('open valuation has no exit decision and includes the full holding interval',()=>{
 const {report,strategy}=fixture();const t=strategy.trades[0]
 Object.assign(strategy,{completedTrades:0,openPosition:true})
 Object.assign(t,{closed:false,exitAt:null,exitSignalAt:null,exitPrice:null,exitReason:'OPEN'})
 Object.assign(t.analysis,{valuedAt:end,holdingSeconds:172800,exit:null})
 strategy.analysis.cashIntervals=[]
 assert.equal(validDiagnostics(strategy,report),true)
 assert.match(decisionTitle(null,true),/청산 없이/)
 t.analysis.exit=decision(end);assert.equal(validDiagnostics(strategy,report),false)
})
test('trade disclosures render evidence, costs, evaluation distinctions and legacy guidance',async()=>{
 const server=await createServer({configFile:false,plugins:[(await import('@vitejs/plugin-vue')).default()],server:{middlewareMode:true,hmr:false},appType:'custom',logLevel:'error'})
 try{
  const {default:Panel}=await server.ssrLoadModule('/src/components/BacktestDiagnostics.vue')
  const {report,strategy}=fixture()
  const html=await renderToString(createSSRApp(Panel,{report}))
  for(const phrase of ['수익과 손실이 발생한 이유','비용 전','전체 수익 기여','왜 진입했나요?','당시 지표값과 계산 근거','현금으로 기다리는 동안','대기 중 가격 하락','복리'])assert.ok(html.includes(phrase),phrase)
  assert.match(html,/매매 시점 규칙/);assert.doesNotMatch(html,/새 시점 규칙/)
  assert.equal(strategy.title,'새 시점 규칙')
  assert.doesNotMatch(html,/<details[^>]*\sopen(?:\s|[=>])/)
  assert.match(html,/aria-pressed="true"/)
  delete strategy.analysis;delete strategy.trades[0].analysis
  const legacy=await renderToString(createSSRApp(Panel,{report}))
  assert.ok(legacy.includes('백테스트를 다시 실행하면'))
 }finally{await server.close()}
})
