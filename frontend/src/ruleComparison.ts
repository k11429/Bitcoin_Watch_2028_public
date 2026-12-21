import {technicalReady} from './investmentOverview.ts'
import {timingReady, timingTitles} from './timing.ts'
import type {TimingFeed, TimingState} from './timing'
import {rangeReady,rangeTitles,type RangeState} from './rangeRebound.ts'

export type RuleView='legacy'|'timing'|'range'|'comparison'
export const ruleViewTitles:Record<RuleView,string>={legacy:'추세 방향 규칙',timing:'매매 시점 규칙',range:'횡보장 반등 규칙',comparison:'세 규칙 비교'}
export const ruleViewDescriptions:Record<RuleView,string>={
 legacy:'가격의 상승·하락 흐름을 읽어요. 선택한 기간의 추세 점수와 그 점수를 만든 근거를 확인해요.',
 timing:'진입·위험 축소·익절을 검토할 조건인지 읽어요. 현재 위치와 회복 확인, 대기 사유를 살펴요.',
 range:'박스권 후보에서 하단 이탈 후 회복했는지 읽어요. 조건의 충족 여부와 중심선까지의 여유를 확인해요.',
 comparison:'추세 방향·매매 시점·횡보장 반등은 서로 다른 질문에 답해요. 같은 기간의 세 판단을 나란히 비교해요.',
}

export const rulePeriods=[
 {key:'4h',label:'4시간',context:'일간'},
 {key:'1d',label:'일간',context:'주간'},
 {key:'1w',label:'주간',context:'주간 자체'},
] as const

export function legacySignal(score:number|null){
 if(score===null||!Number.isFinite(score)||score<0||score>100)return {kind:'held',label:'추세 판단 보류',short:'자료 확인',detail:'유효한 마감 자료가 확보되면 매매 조건을 확인해요.'} as const
 if(score>=60)return {kind:'buy',label:'매수 조건',short:'매수 조건',detail:'현금 상태라면 매수하는 조건이에요. 이미 보유 중이면 추가로 매수하지 않아요.'} as const
 if(score<40)return {kind:'sell',label:'매도 조건',short:'매도 조건',detail:'보유 중이면 매도하는 조건이에요. 이미 현금 상태라면 그대로 기다려요.'} as const
 return {kind:'keep',label:'보유·현금 상태 유지',short:'상태 유지',detail:'보유 중이었다면 보유하고, 현금이었다면 현금으로 기다려요. 새 매매 신호는 없어요.'} as const
}

export function compareRules(feed:TimingFeed|null,timeframe:string,now:number,failed=false){
 const trend=feed?.trendState.timeframes.find(p=>p.timeframe===timeframe)
 const timing=feed?.periods.find(p=>p.timeframe===timeframe)
 const range=feed?.rangePeriods?.find(p=>p.timeframe===timeframe)
 const rangeUsable=!failed&&rangeReady(range,feed?.asOf,now)
 const rangeState:RangeState=rangeUsable?range!.state:'HELD'
 const trendUsable=!failed&&!!feed&&technicalReady(trend,feed.trendState.asOf,now)
 const timingUsable=!failed&&timingReady(timing,feed?.asOf,now)
 const responseFresh=!failed&&!!feed&&Number.isFinite(now)&&Number.isFinite(Date.parse(feed.asOf))&&now-Date.parse(feed.asOf)<=90000&&Date.parse(feed.asOf)<=now+5000
 const heldReasons=responseFresh&&timing?.quality==='HELD'?timing.blockers:[]
 const rangeHeldReasons=responseFresh&&range?.quality==='HELD'?range.blockers:[]
 const rangePending=responseFresh&&feed?.rangePeriods===undefined
 const context=timing?.context
 const contextFrame=timeframe==='4h'?'1d':'1w'
 const contextPeriod=contextFrame==='1d'?86400000:604800000
 const contextOffset=contextFrame==='1w'?345600000:0
 const expectedContext=Math.floor((now-1800000-contextOffset)/contextPeriod)*contextPeriod+contextOffset
 const contextUsable=timingUsable&&!!context&&context.timeframe===contextFrame&&['READY','PARTIAL'].includes(context.status)
  &&context.score!==null&&Number.isFinite(context.score)&&context.score>=0&&context.score<=100&&!!context.candleThrough
  &&Date.parse(context.candleThrough)>=expectedContext&&Date.parse(context.candleThrough)<=Date.parse(feed!.asOf)
 const trendScore=trendUsable?trend!.score:null
 const state:TimingState=timingUsable?timing!.state:'HELD'
 const legacy=legacySignal(trendScore)
 const sameClose=trendUsable&&timingUsable&&trend!.asOf===timing!.candleThrough
 let note='추세 방향·매매 시점의 유효한 마감 자료가 함께 확보되면 같은 시점에서 비교해요. 확인 가능한 개별 결과는 각 카드에 표시해요.'
 if(trendUsable&&timingUsable&&!sameClose)note='추세 방향·매매 시점의 기준 마감이 달라 직접 비교를 보류해요. 각 카드의 마감 시각을 확인해 주세요.'
 if(sameClose){
  if(legacy.kind==='buy'&&['WAIT','CHASE_WAIT'].includes(state))note='추세 방향 규칙은 상승 흐름에서 매수하는 조건이고, 매매 시점 규칙은 진입 확인을 더 기다려요. 상승 방향과 매수 시점이 항상 같지는 않아요.'
  else if(legacy.kind==='buy'&&state==='PROFIT_REVIEW')note='추세 방향 규칙은 상승 방향을 유지하지만, 매매 시점 규칙은 상승 중 나타난 약화에 반응해요. 실제 이익 중인 매매 물량의 익절 조건을 확인해요.'
  else if(legacy.kind==='keep'&&['WAIT','CHASE_WAIT'].includes(state))note='추세 방향 규칙은 이전 보유·현금 상태를 유지하고, 매매 시점 규칙도 새 진입 시점을 기다려요. 두 규칙 모두 이번 마감에서 새 매수를 확정하지 않았어요.'
  else note=`추세 방향 규칙의 조건은 ‘${legacy.label}’, 매매 시점 규칙의 판단은 ‘${timingTitles[state]}’예요. 각 판단의 근거와 대기 조건을 함께 확인해요.`
 }
 const allSameClose=sameClose&&rangeUsable&&range!.candleThrough===timing!.candleThrough
 if(rangeUsable)note+=` 횡보장 반등 규칙은 ‘${rangeTitles[rangeState]}’예요. 박스 조건과 하단 회복을 독립 확인하며 세 규칙을 다수결로 결합하지 않아요.`
 if(rangeUsable&&!allSameClose)note+=' 세 규칙 전체의 같은 마감 비교는 자료 확인 후 가능해요.'
 return {trend,timing,trendUsable,timingUsable,trendScore,state,legacy,sameClose,allSameClose,note,heldReasons,contextUsable,range,rangeUsable,rangeState,rangeHeldReasons,rangePending}
}
