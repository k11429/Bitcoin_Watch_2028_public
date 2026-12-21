import type { BacktestReport, BacktestStrategy } from './backtest'

export interface DecisionEvidence {
 rule:string;state:string;candleThrough:string;trendScore:number|null;entryScore:number|null;exitScore:number|null
 reasons:{label:string;entryPoints:number|null;exitPoints:number|null;detail:string}[]
 metrics:{label:string;value:number;unit:string}[];blockers:string[]
}
export interface TradeAnalysis {
 valuedAt:string;holdingSeconds:number;rawEntryPrice:number;rawEndPrice:number;grossReturnPercent:number
 slippageImpactPp:number;feeImpactPp:number;costImpactPp:number;startingEquity:number;endingEquity:number;contributionPp:number
 entry:DecisionEvidence;exit:DecisionEvidence|null
 range?:{ruleVersion:string;target:number;stop:number;holdingBars:number;maxHoldingBars:number}|null
}
export interface CashInterval {from:string;through:string;fromPrice:number;throughPrice:number;priceChangePercent:number;ending:string}
export interface StrategyAnalysis {version:string;grossReturnPercent:number;slippageImpactPp:number;feeImpactPp:number;costImpactPp:number;cashIntervals:CashInterval[]}

const finite=(v:unknown):v is number=>typeof v==='number'&&Number.isFinite(v)
const close=(a:number,b:number)=>finite(a)&&finite(b)&&Math.abs(a-b)<=1e-7*Math.max(1,Math.abs(a),Math.abs(b))
const date=(v:unknown):v is string=>typeof v==='string'&&Number.isFinite(Date.parse(v))
const score=(v:unknown)=>v===null||finite(v)&&Number.isInteger(v)&&v>=0&&v<=100
function costs(a:StrategyAnalysis|TradeAnalysis,net:number){
 return [a.grossReturnPercent,a.slippageImpactPp,a.feeImpactPp,a.costImpactPp].every(finite)
  &&a.grossReturnPercent>=-100&&a.slippageImpactPp>=-1e-7&&a.feeImpactPp>=-1e-7&&a.costImpactPp>=-1e-7
  &&close(a.costImpactPp,a.slippageImpactPp+a.feeImpactPp)&&close(a.grossReturnPercent-a.costImpactPp,net)
}
function evidence(e:DecisionEvidence,rule:string,at:string){
 return !!e&&e.rule===rule&&typeof e.state==='string'&&e.candleThrough===at&&[e.trendScore,e.entryScore,e.exitScore].every(score)
  &&(rule!=='range'||[e.trendScore,e.entryScore,e.exitScore].every(v=>v===null))
  &&Array.isArray(e.reasons)&&e.reasons.every(p=>p&&typeof p.label==='string'&&typeof p.detail==='string'
   &&[p.entryPoints,p.exitPoints].every(v=>v===null||finite(v)&&Number.isInteger(v)))
  &&Array.isArray(e.metrics)&&e.metrics.every(m=>m&&typeof m.label==='string'&&finite(m.value)&&['PRICE','POINT','MULTIPLE','COUNT'].includes(m.unit))
  &&Array.isArray(e.blockers)&&e.blockers.every(v=>typeof v==='string')
}

export function validDiagnostics(s:BacktestStrategy,r:BacktestReport):boolean {
 const a=s.analysis
 // Results kept by the older server do not contain diagnostic evidence.
 if(a===undefined||a===null)return s.trades.every(t=>t.analysis==null)
 if(a.version!=='btc-backtest-diagnostics-v1'||!costs(a,s.returnPercent)||!Array.isArray(a.cashIntervals))return false
 let priorEquity=1,gross=1,contribution=0
 const fee=r.request.feePercent/100,slip=r.request.slippagePercent/100
 for(const [i,t] of s.trades.entries()) {
  const d=t.analysis
  if(!d||!date(d.valuedAt)||d.valuedAt!==(t.closed?t.exitAt:r.evaluationThrough)
   ||!finite(d.holdingSeconds)||d.holdingSeconds<0||d.holdingSeconds!==(Date.parse(d.valuedAt)-Date.parse(t.entryAt))/1000
   ||![d.rawEntryPrice,d.rawEndPrice,d.startingEquity,d.endingEquity].every(v=>finite(v)&&v>0)
   ||!costs(d,t.netReturnPercent)||!finite(d.contributionPp)
   ||!close(d.startingEquity,priorEquity)||!close(d.contributionPp,(d.endingEquity-d.startingEquity)*100)
   ||!close(d.endingEquity/d.startingEquity,1+t.netReturnPercent/100)
   ||!close(d.grossReturnPercent,(d.rawEndPrice/d.rawEntryPrice-1)*100)
   ||!close(t.entryPrice,d.rawEntryPrice*(1+slip))
   ||(t.closed&&!close(t.exitPrice!,d.rawEndPrice*(1-slip)))
   ||!close(t.netReturnPercent,(d.rawEndPrice*(1-slip)*(1-fee)/(d.rawEntryPrice*(1+slip)*(1+fee))-1)*100)
   ||!evidence(d.entry,s.id,t.signalAt)||(t.closed?!d.exit||!evidence(d.exit,s.id,t.exitSignalAt!):d.exit!==null)
   ||Date.parse(t.entryAt)<Date.parse(r.evaluationFrom!)||Date.parse(d.valuedAt)>Date.parse(r.evaluationThrough!)
   ||(i>0&&Date.parse(t.entryAt)<Date.parse(s.trades[i-1]!.analysis!.valuedAt)))return false
  if(s.id==='range'){
   const fixed=d.range
   if(!fixed||fixed.ruleVersion!=='range-rebound-v1'||!finite(fixed.target)||!finite(fixed.stop)||fixed.stop<=0||fixed.target<=fixed.stop
    ||!Number.isInteger(fixed.holdingBars)||fixed.holdingBars<0||fixed.maxHoldingBars!==10||d.entry.state!=='BUY_REVIEW'
    ||t.closed&&d.exit?.state!==t.exitReason)return false
  }else if(d.range!=null)return false
  priorEquity=d.endingEquity;gross*=d.rawEndPrice/d.rawEntryPrice;contribution+=d.contributionPp
 }
 if(!close(contribution,s.returnPercent)||!close((gross-1)*100,a.grossReturnPercent))return false
 const expected:{from:string;through:string;ending:string;fromPrice?:number;throughPrice?:number}[]=[]
 let cashFrom=r.evaluationFrom!,cashPrice:number|undefined
 for(const t of s.trades){
  if(Date.parse(t.entryAt)>Date.parse(cashFrom))expected.push({from:cashFrom,through:t.entryAt,ending:'ENTRY',fromPrice:cashPrice,throughPrice:t.analysis!.rawEntryPrice})
  cashFrom=t.analysis!.valuedAt;cashPrice=t.analysis!.rawEndPrice
 }
 if(!s.openPosition&&Date.parse(cashFrom)<Date.parse(r.evaluationThrough!))expected.push({from:cashFrom,through:r.evaluationThrough!,ending:'EVALUATION_END',fromPrice:cashPrice})
 if(expected.length!==a.cashIntervals.length)return false
 return a.cashIntervals.every((c,i)=>{
  const e=expected[i]!
  return c&&date(c.from)&&date(c.through)&&c.from===e.from&&c.through===e.through&&c.ending===e.ending
   &&finite(c.fromPrice)&&c.fromPrice>0&&finite(c.throughPrice)&&c.throughPrice>0&&finite(c.priceChangePercent)
   &&close(c.priceChangePercent,(c.throughPrice/c.fromPrice-1)*100)
   &&(e.fromPrice===undefined||close(c.fromPrice,e.fromPrice))&&(e.throughPrice===undefined||close(c.throughPrice,e.throughPrice))
 })
}

export const number=(n:number)=>n.toLocaleString('ko-KR',{maximumFractionDigits:2})
export const pp=(n:number)=>(n>0?'+':'')+number(n)+'%p'
export function holdingTime(seconds:number){
 const hours=seconds/3600
 return hours>=24?number(hours/24)+'일':number(hours)+'시간'
}
export function decisionTitle(e:DecisionEvidence|null,exit=false){
 if(!e)return '청산 없이 평가 종료까지 보유'
 if(e.rule==='hold')return '비교 기간 시작에 매수 후 유지'
 if(e.rule==='trend')return `추세 ${e.trendScore??'—'}점 · ${exit?'40점 미만 청산 조건':'60점 이상 진입 조건'}`
 if(e.rule==='range')return ({BUY_REVIEW:'박스 하단 회복·중심선 여유 조건 충족',RANGE_STOP:'고정 무효화선 이하 마감',RANGE_TARGET:'고정 중심선 이상 마감',RANGE_INVALIDATED:'박스 조건 소멸·범위 이탈',RANGE_TIMEOUT:'보유 10봉 경과'} as Record<string,string>)[e.state]??'당시 횡보장 반등 조건'
 return ({BUY_REVIEW:'위치·회복 조건과 진입 점수 충족',REDUCE_REVIEW:'가격 이탈과 위험 축소 조건 충족',PROFIT_REVIEW:'약화·저항 반응과 신호 시점 비용 차감 이익 확인'} as Record<string,string>)[e.state]??'당시 시점 조건'
}
