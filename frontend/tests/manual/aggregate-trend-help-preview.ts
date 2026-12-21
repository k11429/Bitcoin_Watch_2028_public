import {createApp,ref,compile} from 'vue/dist/vue.esm-bundler.js'
import '@fontsource-variable/noto-sans-kr'
import '../../src/style.css'
import HelpHint from '../../src/components/HelpHint.vue'
import {trendScore,trendScoreHelp,trendStateLabel} from '../../src/trend'
import {dataQualityLabel} from '../../src/dataQuality'
import source from '../../src/App.vue?raw'

// Only the score template is rendered. No App setup, login, real data or AI requests.
const markup=source.match(/<b data-testid="aggregate-trend-score">[\s\S]*?<\/b>/)?.[0]
if(!markup)throw new Error('Missing production score template')
createApp({components:{HelpHint},setup(){
 const trendState=ref({score:51 as number|null,state:'SIDEWAYS',quality:'READY',asOf:'2026-09-14T00:00:00Z',timeframes:[
  {timeframe:'4h',score:60 as number|null,weight:25},{timeframe:'1d',score:50 as number|null,weight:45},{timeframe:'1w',score:45 as number|null,weight:30},
 ]})
 const analysisState=ref('ready')
 return {trendState,analysisState,trendScore,trendScoreHelp,trendStateLabel,dataQualityLabel,
  formatDateTime:(v?:string)=>v?new Intl.DateTimeFormat('ko-KR',{timeZone:'Asia/Seoul',year:'numeric',month:'2-digit',day:'2-digit',hour:'2-digit',minute:'2-digit',hourCycle:'h23'}).format(new Date(v))+' KST':'미확인',
  missing:()=>{trendState.value.score=null;trendState.value.state='INSUFFICIENT_DATA';trendState.value.quality='INSUFFICIENT_DATA';trendState.value.timeframes[2]!.score=null},
 }
},render:compile(`<main style="padding:20px;max-width:700px"><h1 style="font-size:22px">종합 방향 점수 설명 검수</h1><p>가상 점수 · 실제 분석/로그인/AI 요청 없음</p><button @click="missing">주간 자료 부족 재현</button><button @click="analysisState='error'">갱신 실패 재현</button><section class="panel" style="padding:16px;margin-top:24px"><article class="regime-summary"><span>BTC 추세 상태 · 마감 캔들 기준</span><strong>{{trendStateLabel(trendState.state)}}</strong>${markup}</article></section></main>`)}).mount('#app')
