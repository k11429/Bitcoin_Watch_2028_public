import {createApp,h} from 'vue'
import '@fontsource-variable/noto-sans-kr'
import '../../src/style.css'
import '../../src/investment.css'
import BacktestDiagnostics from '../../src/components/BacktestDiagnostics.vue'
import {parseBacktestJob} from '../../src/backtest'
import report from '../../../data/backtests/diagnostics-20260912/UPBIT-4h-report.json'

// Local, frozen public-price report. Never reads a session, calls an API, or writes user data.
const checked=parseBacktestJob({id:'00000000-0000-4000-8000-000000000001',status:'COMPLETED',requestedAt:report.asOf,
 request:report.request,result:report,error:null},report.request).result!
createApp({render:()=>h('main',{class:'investment-page',style:'padding:18px;max-width:1250px;margin:auto;min-width:0'},[
 h('h1',{style:'font-size:20px'},'백테스트 손익 상세 · 보관 자료 검수'),
 h('p','2026-09-12 보관 UPBIT 4시간 결과 · 실제 계정과 연결되지 않은 검수 화면'),
 h(BacktestDiagnostics,{report:checked}),
])}).mount('#app')
