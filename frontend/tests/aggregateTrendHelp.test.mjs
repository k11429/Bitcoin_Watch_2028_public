import test from 'node:test'
import assert from 'node:assert/strict'
import {readFile} from 'node:fs/promises'
import {createServer} from 'vite'
import {createSSRApp} from 'vue'
import {renderToString} from 'vue/server-renderer'
import {trendScore,trendScoreHelp,trendStateLabel} from '../src/trend.ts'
import {dataQualityLabel} from '../src/dataQuality.ts'

// Exercise the actual App template without mounting its login/session or polling code.
const source=await readFile(new URL('../src/App.vue',import.meta.url),'utf8')
const markup=source.match(/<b data-testid="aggregate-trend-score">[\s\S]*?<\/b>/)?.[0]
assert.ok(markup)
const sample=()=>({score:51,state:'SIDEWAYS',quality:'READY',asOf:'2026-09-14T00:00:00Z',timeframes:[
 {timeframe:'4h',score:60,weight:25},{timeframe:'1d',score:50,weight:45},{timeframe:'1w',score:45,weight:30},
]})
test('main aggregate score popup uses current response and preserves missing/stale distinctions',async t=>{
 const server=await createServer({configFile:false,plugins:[(await import('@vitejs/plugin-vue')).default()],server:{middlewareMode:true,hmr:false},appType:'custom',logLevel:'error'})
 try{
  const {default:HelpHint}=await server.ssrLoadModule('/src/components/HelpHint.vue')
  const render=(trendState,analysisState='ready')=>renderToString(createSSRApp({components:{HelpHint},setup:()=>({trendState,analysisState,trendScore,trendScoreHelp,trendStateLabel,dataQualityLabel,formatDateTime:v=>v??'미확인'}),template:markup}))
  await t.test('weights, formula, explanation label and actual 51 result',async()=>{
   const html=await render(sample())
   for(const text of ['종합 방향 점수 · 설명','role="tooltip"','반올림(4시간 점수 × 25% + 일간 점수 × 45% + 주간 점수 × 30%)','4시간 60 / 100 × 25%','일간 50 / 100 × 45%','주간 45 / 100 × 30%','→ 종합 51 / 100 · 중립·조건 혼재','2026-09-14T00:00:00Z','차트에서 선택한 시간봉과는 별도로','상승 확률 51%나 매수 신호가 아니','Funding·OI·VIX·MVRV','남은 주기의 비중을 늘려 계산하지'])assert.ok(html.includes(text),text)
  })
  await t.test('does not hard-code the example as the actual score',async()=>{
   const current=sample();current.score=56;current.timeframes[0].score=20;current.timeframes[1].score=61;current.timeframes[2].score=77
   const html=await render(current)
   for(const text of ['4시간 20 / 100 × 25%','일간 61 / 100 × 45%','주간 77 / 100 × 30%','→ 종합 56 / 100'])assert.ok(html.includes(text))
   assert.ok(!html.includes('→ 종합 51 / 100'))
  })
  await t.test('zero stays zero and missing required periods stay held',async()=>{
   const current=sample();current.score=null;current.state='INSUFFICIENT_DATA';current.quality='INSUFFICIENT_DATA';current.timeframes[0].score=0;current.timeframes[2].score=null
   const html=await render(current)
   assert.ok(html.includes('4시간 0 / 100 × 25%'));assert.ok(html.includes('주간 판단 보류 × 30%'));assert.ok(html.includes('→ 종합 판단 보류'))
   assert.ok(!html.includes('주간 0 / 100'))
  })
  await t.test('missing complete response does not invent components',async()=>{
   const html=await render(undefined)
   assert.ok(html.includes('주기별 자료를 기다리고 있어요.'));assert.ok(html.includes('→ 종합 판단 보류'))
  })
  await t.test('loading and failed refresh label the last response honestly',async()=>{
   assert.ok((await render(sample(),'error')).includes('갱신 실패 · 마지막 수신 자료'))
   assert.ok((await render(sample(),'loading')).includes('갱신 중 · 마지막 수신 자료'))
   const partial=sample();partial.quality='PARTIAL';assert.ok((await render(partial)).includes(dataQualityLabel('PARTIAL')))
  })
 }finally{await server.close()}
})
