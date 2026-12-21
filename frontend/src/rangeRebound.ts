export const rangeVersion='range-rebound-v1'
export const rangeTitles={HELD:'횡보장 판단 보류',NOT_APPLICABLE:'박스 조건 아님',WAIT:'하단 회복 확인 대기',BUY_REVIEW:'횡보장 반등 매수 검토',RANGE_BREAK:'박스 범위·변동폭 이탈'}
export type RangeState=keyof typeof rangeTitles
export interface RangePeriod {
 ruleVersion:string;timeframe:string;asOf:string;candleThrough:string|null;inputHash:string
 quality:'READY'|'HELD';state:RangeState;title:string
 metrics:Record<string,number>|null
 checks:{id:string;label:string;passed:boolean;detail:string}[];blockers:string[];notes:string[]
}
const checkIds=['range-slope','range-efficiency','range-crossings','range-width','range-intact','reentry','room-risk']
const metricKeys=['price','previousClose','center','lower','upper','atr','normalizedSlope','efficiencyRatio','boxLow','boxHigh','boxWidthAtr','invalidation','roomRiskRatio','rangeCrossings']
const date=(v:unknown):v is string=>typeof v==='string'&&Number.isFinite(Date.parse(v))
const strings=(v:unknown):v is string[]=>Array.isArray(v)&&v.every(s=>typeof s==='string')
export function validRangePeriods(value:unknown,asOf:string):value is RangePeriod[]{
 if(!Array.isArray(value)||value.length!==3||!['4h','1d','1w'].every(tf=>value.filter(p=>p?.timeframe===tf).length===1))return false
 return value.every((p:RangePeriod)=>{
  if(!p||p.ruleVersion!==rangeVersion||p.asOf!==asOf||!Object.hasOwn(rangeTitles,p.state)||typeof p.title!=='string'
   ||typeof p.inputHash!=='string'||!/^[a-f0-9]{64}$/.test(p.inputHash)||!strings(p.blockers)||!strings(p.notes)||!Array.isArray(p.checks)
   ||!(p.candleThrough===null||date(p.candleThrough)&&Date.parse(p.candleThrough)<=Date.parse(asOf)))return false
  if(p.quality==='HELD')return p.state==='HELD'&&p.metrics===null&&p.checks.length===0&&p.blockers.length>0
  if(p.quality!=='READY'||p.state==='HELD'||p.candleThrough===null||!p.metrics||!metricKeys.every(k=>typeof p.metrics?.[k]==='number'&&Number.isFinite(p.metrics[k]))
   ||p.checks.length!==checkIds.length||!checkIds.every(id=>p.checks.filter(c=>c?.id===id).length===1)
   ||!p.checks.every(c=>typeof c.label==='string'&&typeof c.detail==='string'&&typeof c.passed==='boolean'))return false
  const m=p.metrics
  if(m.price!<=0||m.previousClose!<=0||m.center!<=0||m.atr!<=0||m.upper!<=m.lower!||m.boxLow!<=0||m.boxHigh!<m.boxLow!
   ||m.normalizedSlope!<0||m.efficiencyRatio!<0||m.efficiencyRatio!>1||m.boxWidthAtr!<=0||!Number.isInteger(m.rangeCrossings)||m.rangeCrossings!<0)return false
  const passed=(id:string)=>p.checks.find(c=>c.id===id)!.passed
  const candidate=checkIds.slice(0,4).every(passed)
  const expected=!candidate?'NOT_APPLICABLE':!passed('range-intact')?'RANGE_BREAK':passed('reentry')&&passed('room-risk')?'BUY_REVIEW':'WAIT'
  if(p.state!==expected||p.state!=='BUY_REVIEW'&&p.blockers.length===0)return false
  if(p.state==='BUY_REVIEW'&&(!p.checks.every(c=>c.passed)||p.blockers.length||m.invalidation!<=0||m.invalidation!>=m.price!||m.roomRiskRatio!<1))return false
  return true
 })
}
export function rangeReady(p:RangePeriod|undefined,asOf:string|undefined,now:number){
 if(!p||p.quality!=='READY'||!p.metrics||!p.candleThrough||!asOf||p.asOf!==asOf||!date(asOf)||!Number.isFinite(now)||now-Date.parse(asOf)>90000||Date.parse(asOf)>now+5000)return false
 const period=p.timeframe==='4h'?14400000:p.timeframe==='1d'?86400000:604800000,grace=p.timeframe==='4h'?180000:1800000,offset=p.timeframe==='1w'?345600000:0
 return Date.parse(p.candleThrough)<=Date.parse(asOf)&&Date.parse(p.candleThrough)>=Math.floor((now-grace-offset)/period)*period+offset
}
export const rangeShort=(state:RangeState)=>({HELD:'자료 확인',NOT_APPLICABLE:'박스 아님',WAIT:'회복 대기',BUY_REVIEW:'반등 검토',RANGE_BREAK:'범위 이탈'})[state]
export const rangeNumber=(value:number|undefined)=>value===undefined?'—':value.toLocaleString('ko-KR',{maximumSignificantDigits:8})
export const rangeHelp:Record<string,string>={
 'range-slope':'기준 60봉의 MA20과 10봉 전 MA20 차이를 10 × ATR14로 나눠요. 절댓값이 0.10 이하여야 평균선의 방향 변화가 작다고 보는 첫 연구 기준이에요.',
 'range-efficiency':'마지막 20개 종가 변화의 순이동 거리를 각 변화의 절댓값 합으로 나눠요. 0.35 이하여야 한 방향으로 진행한 정도가 작다고 봐요. 수익 확률은 아니에요.',
 'range-crossings':'기준 60개 종가가 그 60개 평균의 위와 아래를 건넌 횟수예요. 4회 이상을 요구하며, 평균과 같은 종가는 직전 방향을 유지해요.',
 'range-width':'기준 60봉 최고 고가와 최저 저가의 차이를 ATR14로 나눠요. 3 이상 12 이하일 때만 후보예요. 위 네 조건을 모두 충족해도 검증된 박스권을 보장하지 않아요.',
 'range-intact':'현재 종가가 기준 박스 하단 − 0.5 ATR부터 상단 + 0.5 ATR 사이이고 현재 True Range가 2.5 ATR 이하여야 해요. 벗어나면 범위 이탈로 신규 진입을 막아요.',
 reentry:'직전 종가가 고정 밴드 하단보다 낮은 뒤, 현재 종가가 하단 이상이며 직전 종가보다 높아야 해요. 현재 종가는 중심선보다 낮아야 하며, 밴드에 닿았다는 이유만으로 진입하지 않아요.',
 'room-risk':'무효화 참고선은 직전·현재 저가 중 낮은 값 − 0.5 ATR예요. (중심선 − 현재 종가) ÷ (현재 종가 − 무효화선)이 1 이상이어야 해요.\n\n신호 마감의 거리 비교예요. 수익률·승률이나 다음 시가 체결 후 손익비를 보장하지 않아요.',
}
