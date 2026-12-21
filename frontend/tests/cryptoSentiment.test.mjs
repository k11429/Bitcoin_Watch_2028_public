import test from 'node:test'
import assert from 'node:assert/strict'
import { parseSentiment, pointChange, sentimentClass, sentimentStatus, changeReason, sentimentBars, sentimentHelp } from '../src/cryptoSentiment.ts'
const at = '2026-09-21T00:00:00Z'
function fixture() { return { version:'crypto-sentiment-v1',asOf:at,status:'READY',provider:'ALTERNATIVE_ME',market:'BTC',includedInRegime:false,historicalReplayEligible:false,latest:{at,value:35,classification:'Fear'},receivedAt:at,lastAttemptAt:at,nextAttemptAt:null,error:null,availableDays:1,historyFrom:at,changes:[1,7,30].map(days=>({days,status:'MISSING_BASELINE',baselineAt:null,baselineValue:null,points:null})),average7d:null,average30d:null,history:[{at,value:35,classification:'Fear'}] } }
test('provider classification, score units and zero are not returns or probabilities',()=>{
  assert.equal(sentimentClass('Fear'),'공포'); assert.equal(sentimentClass('Neutral'),'중립')
  assert.equal(pointChange(0),'0점');assert.equal(pointChange(5),'+5점');assert.equal(pointChange(-5),'-5점');assert.equal(pointChange(null),'—')
  assert.match(changeReason({status:'READY',points:5}),/탐욕/);assert.match(changeReason({status:'READY',points:-5}),/공포/)
})
test('accepts independent report and rejects changed version, provider, scoring or corrupt values',()=>{
  assert.equal(parseSentiment(fixture()).latest.value,35)
  for(const patch of [{version:'wrong'},{provider:'CMC'},{includedInRegime:true},{historicalReplayEligible:true},{history:[{at,value:NaN,classification:'Fear'}]},{latest:{at,value:101,classification:'Fear'}},{asOf:'invalid'},{average7d:Infinity}]) assert.throws(()=>parseSentiment({...fixture(),...patch}))
})
test('missing baseline and failed source do not become zero or ready',()=>{
  assert.equal(parseSentiment(fixture()).changes[0].points,null)
  assert.match(changeReason(fixture().changes[1]),/7日|7일/)
  assert.match(sentimentStatus('STALE'),/보류/)
  const r=fixture();r.changes[0].points=0;assert.throws(()=>parseSentiment(r))
})
test('comparison must be numeric difference of displayed source values',()=>{
  const r=fixture();r.changes[0]={days:1,status:'READY',baselineAt:'2026-09-20T00:00:00Z',baselineValue:20,points:15}
  assert.equal(parseSentiment(r).changes[0].points,15);r.changes[0].points=75;assert.throws(()=>parseSentiment(r))
})
test('30 calendar slots preserve missing days and zero is a real point',()=>{
  const r=fixture();r.history=[{at,value:0,classification:'Extreme Fear'}];r.latest=r.history[0]
  const bars=sentimentBars(r);assert.equal(bars.length,30);assert.equal(bars[28].point,null);assert.equal(bars[29].point.value,0)
})
test('rejects duplicate or future chart dates',()=>{
  const r=fixture();r.history.push(r.history[0]);assert.throws(()=>parseSentiment(r))
  const future=fixture();future.history[0].at='2026-09-22T00:00:00Z';assert.throws(()=>parseSentiment(future))
})
test('help explains provider, daily comparisons, paused surveys and no score integration',()=>{
  const text=sentimentHelp.map(s=>s.body).join('\n')
  for(const pattern of [/비트코인/,/중단 상태/,/UTC/,/Regime·Signal·근거 확보율/,/확률이 아니/,/공포=매수/]) assert.match(text,pattern)
})
test('wrong baseline date and stale averages are rejected',()=>{
  const r=fixture();r.changes[0]={days:1,status:'READY',baselineAt:'2026-09-19T00:00:00Z',baselineValue:20,points:15};assert.throws(()=>parseSentiment(r))
  const stale=fixture();stale.status='STALE';stale.average7d=30;assert.throws(()=>parseSentiment(stale))
})
test('real Vue panel renders attribution, dialog, readable help and lifecycle isolation',async()=>{
  const {createServer}=await import('vite'),{createSSRApp}=await import('vue'),{renderToString}=await import('vue/server-renderer')
  const {readFile}=await import('node:fs/promises')
  const server=await createServer({server:{middlewareMode:true,hmr:false,ws:false}})
  try {
    const {default:component}=await server.ssrLoadModule('/src/components/CryptoSentimentPanel.vue')
    const context={};const html=await renderToString(createSSRApp(component),context)
    assert.match(html,/가상자산 공포·탐욕/);assert.match(html,/Alternative.me/);assert.match(html,/점수 미반영/)
    const modal=context.teleports?.body ?? '';assert.match(modal,/<dialog/);assert.match(modal,/지표의 의미·산출 방식과 한계/);assert.match(modal,/최초 공개 시각/)
    const source=await readFile(new URL('../src/components/CryptoSentimentPanel.vue',import.meta.url),'utf8')
    assert.match(source,/detail.value = data.value/);assert.match(source,/abort\?\.abort\(\)/);assert.match(source,/@cancel.prevent="close"/)
    assert.doesNotMatch(source,/@click="backdrop"|v-html/)
  } finally {await server.close()}
})
