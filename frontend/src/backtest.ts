import {validDiagnostics} from './backtestDiagnostics.ts'
import {validRegimes} from './backtestRegimes.ts'
import type {RegimeAnalysis} from './backtestRegimes'
import type {StrategyAnalysis,TradeAnalysis} from './backtestDiagnostics'
export interface BacktestRequest {provider:string;symbol:string;timeframe:string;from:string;through:string;feePercent:number;slippagePercent:number}
export interface BacktestTrade {signalAt:string;entryAt:string;exitSignalAt:string|null;exitAt:string|null;entryPrice:number;exitPrice:number|null;netReturnPercent:number;exitReason:string;closed:boolean;analysis?:TradeAnalysis|null}
export interface BacktestStrategy {id:string;title:string;returnPercent:number;maxDrawdownPercent:number;entries:number;completedTrades:number;wins:number;losses:number;breakevens:number;winRate:number|null;exposurePercent:number;openPosition:boolean;openReturnPercent:number;trades:BacktestTrade[];equity:{at:string;value:number}[];analysis?:StrategyAnalysis|null}
export interface BacktestReport {version:string;timingVersion:string;trendVersion:string;rangeVersion?:string|null;inputHash:string;asOf:string;request:BacktestRequest;status:string;evaluationFrom:string|null;evaluationThrough:string|null;evaluatedBars:number;heldSignals:number;coverage:{timeframe:string;candles:number;from:string|null;through:string|null}[];strategies:BacktestStrategy[];outcomes:{days:number;eligibleSignals:number;completed:number;profitable:number;skippedOverlap:number;unfinished:number;observedRate:number|null;assessment:string}[];notes:string[];regimeAnalysis?:RegimeAnalysis|null}
export interface BacktestHistoryRange {timeframe:string;from:string;through:string;cursorBefore:string;status:string;candles:number;expectedIntervals:number}
export interface BacktestHistory {status:string;completedRanges:number;totalRanges:number;fetchedPages:number;storedCandles:number;ranges:BacktestHistoryRange[];notes:string[]}
export interface BacktestJob {id:string;status:'COLLECTING'|'RUNNING'|'COMPLETED'|'FAILED';requestedAt:string;request:BacktestRequest;result:BacktestReport|null;error:string|null;accountId?:number|null;history?:BacktestHistory|null}
export const isAltBacktest=(request:Pick<BacktestRequest,'provider'|'symbol'>)=>request.symbol!==(request.provider==='UPBIT'?'KRW-BTC':'BTCUSDT')
export const historyStatusLabel=(status:string)=>({PENDING:'수집 대기',COLLECTING:'장기 이력 수집 중',READY:'장기 이력 조회 완료',PAUSED:'수집 일시 중단 · 다시 실행해 이어받기',SOURCE_UNAVAILABLE:'원천 조회 실패 · 보관 자료 유지',NOT_LISTED:'현재 거래 지원 미확인',CAUTION:'거래 유의 종목 · 실행 보류',DISABLED:'수집 비활성',SOURCE_EXHAUSTED:'제공되는 과거 이력 끝'} as Record<string,string>)[status]??'자료 상태 확인'
/** Display names do not rewrite historical reports or the rule identifiers used by the API. */
export function backtestStrategyTitle(strategy:Pick<BacktestStrategy,'id'|'title'>|undefined){
 if(!strategy)return ''
 return ({timing:'매매 시점 규칙',trend:'추세 방향 규칙',hold:'단순 보유',range:'횡보장 반등 규칙'} as Record<string,string>)[strategy.id]??strategy.title
}
export const backtestStrategyColor=(id:string)=>({timing:'#83f7bc',trend:'#e7bb7d',hold:'#94acdb',range:'#c5a0f3'} as Record<string,string>)[id]??'#cbd6d0'
const date=(x:unknown):x is string=>typeof x==='string'&&Number.isFinite(Date.parse(x))
const count=(x:unknown):x is number=>typeof x==='number'&&Number.isInteger(x)&&x>=0
const finite=(x:unknown):x is number=>typeof x==='number'&&Number.isFinite(x)
const nullableDate=(x:unknown)=>x===null||date(x)
const same=(a:BacktestRequest,b:BacktestRequest)=>a&&b&&['provider','symbol','timeframe','from','through','feePercent','slippagePercent'].every(key=>a[key as keyof BacktestRequest]===b[key as keyof BacktestRequest])
function fail():never {throw new Error('과거 비교의 조건·표본·결과 형식을 확인하지 못했어요.')}
export function parseBacktestJob(value:unknown,request:BacktestRequest,accountId?:number):BacktestJob {
 const j=value as BacktestJob
 if(!j||typeof j.id!=='string'||!/^[a-f0-9-]{36}$/.test(j.id)||!date(j.requestedAt)||!same(j.request,request)||!['COLLECTING','RUNNING','COMPLETED','FAILED'].includes(j.status))return fail()
 if(isAltBacktest(request)&&(!Number.isSafeInteger(accountId)||!accountId||j.accountId!==accountId))return fail()
 if(j.accountId!=null&&(!Number.isSafeInteger(j.accountId)||j.accountId<=0||accountId!=null&&j.accountId!==accountId))return fail()
 if(j.history!=null){
  const p=j.history,frames=[...new Set([request.timeframe,request.timeframe==='4h'?'1d':'1w'])]
  if(!['COLLECTING','READY','PAUSED','SOURCE_UNAVAILABLE','NOT_LISTED','CAUTION','DISABLED'].includes(p.status)
    ||!count(p.completedRanges)||p.totalRanges!==frames.length||p.completedRanges>p.totalRanges||!count(p.fetchedPages)||p.fetchedPages>80
    ||!count(p.storedCandles)||p.storedCandles>24000||!Array.isArray(p.notes)||!p.notes.every(n=>typeof n==='string')
    ||!Array.isArray(p.ranges)||p.ranges.length>frames.length||new Set(p.ranges.map(r=>r.timeframe)).size!==p.ranges.length
    ||!p.ranges.every(r=>frames.includes(r.timeframe)&&date(r.from)&&date(r.through)&&Date.parse(r.from)<Date.parse(r.through)
      &&date(r.cursorBefore)&&Date.parse(r.cursorBefore)>=Date.parse(r.from)&&Date.parse(r.cursorBefore)<=Date.parse(r.through)
      &&['PENDING','COLLECTING','READY','SOURCE_EXHAUSTED','PAUSED','SOURCE_UNAVAILABLE'].includes(r.status)&&count(r.candles)&&r.candles<=12000&&count(r.expectedIntervals)&&r.expectedIntervals>0&&r.expectedIntervals<=12000
      &&r.candles<=r.expectedIntervals))return fail()
 }
 if(j.status==='COLLECTING'&&!isAltBacktest(request))return fail()
 if(j.status!=='COMPLETED'){if(j.result!==null||!(j.error===null||typeof j.error==='string'))return fail();return j}
 const r=j.result
 if(!r||!['btc-backtest-v1','btc-backtest-v2'].includes(r.version)||(r.version==='btc-backtest-v2'?r.rangeVersion!=='range-rebound-v1':r.rangeVersion!=null)||r.timingVersion!=='btc-timing-v1'||r.trendVersion!=='trend-v2.1'||!date(r.asOf)||!same(r.request,request)
 ||typeof r.inputHash!=='string'||!/^[a-f0-9]{64}$/.test(r.inputHash)||!['RESEARCH_ONLY','INSUFFICIENT_DATA','INVALID_DATA'].includes(r.status)
 ||!Array.isArray(r.strategies)||!Array.isArray(r.outcomes)||!Array.isArray(r.coverage)||!Array.isArray(r.notes)||!r.notes.every(n=>typeof n==='string')
 ||!count(r.evaluatedBars)||!count(r.heldSignals)||!r.coverage.every(c=>['4h','1d','1w'].includes(c.timeframe)&&count(c.candles)&&nullableDate(c.from)&&nullableDate(c.through)))return fail()
 if(r.status!=='RESEARCH_ONLY'){if(r.evaluatedBars!==0||r.strategies.length||r.outcomes.length||r.evaluationFrom!==null||r.evaluationThrough!==null||r.regimeAnalysis!=null)return fail();return j}
 const strategyIds=r.version==='btc-backtest-v2'?['timing','trend','hold','range']:['timing','trend','hold']
 if(!date(r.evaluationFrom)||!date(r.evaluationThrough)||Date.parse(r.evaluationFrom)>=Date.parse(r.evaluationThrough)||Date.parse(r.evaluationThrough)>Date.parse(r.asOf)
 ||r.strategies.length!==strategyIds.length||!strategyIds.every(id=>r.strategies.filter(s=>s.id===id).length===1))return fail()
 for(const s of r.strategies){
  if(typeof s.title!=='string'||!finite(s.returnPercent)||s.returnPercent < -100||!finite(s.maxDrawdownPercent)||s.maxDrawdownPercent<0||s.maxDrawdownPercent>100
    ||!count(s.entries)||!count(s.completedTrades)||!count(s.wins)||!count(s.losses)||!count(s.breakevens)||s.wins+s.losses+s.breakevens!==s.completedTrades
    ||typeof s.openPosition!=='boolean'||s.entries!==s.completedTrades+(s.openPosition?1:0)||!finite(s.openReturnPercent)
    ||!finite(s.exposurePercent)||s.exposurePercent<0||s.exposurePercent>100||!Array.isArray(s.trades)||s.trades.length!==s.entries
    ||!Array.isArray(s.equity)||s.equity.length!==r.evaluatedBars+1)return fail()
  if(s.completedTrades===0?s.winRate!==null:!finite(s.winRate)||Math.abs(s.winRate-100*s.wins/s.completedTrades)>1e-6)return fail()
  if(!s.trades.every(t=>date(t.signalAt)&&date(t.entryAt)&&Date.parse(t.entryAt)>=Date.parse(t.signalAt)&&finite(t.entryPrice)&&t.entryPrice>0&&finite(t.netReturnPercent)
    &&typeof t.closed==='boolean'&&typeof t.exitReason==='string'&&(t.closed?date(t.exitAt)&&date(t.exitSignalAt)&&Date.parse(t.exitAt)>=Date.parse(t.exitSignalAt)&&Date.parse(t.exitSignalAt)>=Date.parse(t.entryAt)&&finite(t.exitPrice)&&t.exitPrice>0:t.exitAt===null&&t.exitSignalAt===null&&t.exitPrice===null)))return fail()
  if(s.trades.filter(t=>t.closed).length!==s.completedTrades||s.trades.filter(t=>t.closed&&t.netReturnPercent>0).length!==s.wins)return fail()
  if(s.id==='range'&&s.trades.some(t=>t.closed&&!['RANGE_STOP','RANGE_TARGET','RANGE_INVALIDATED','RANGE_TIMEOUT'].includes(t.exitReason)))return fail()
  if(!s.equity.every((p,i)=>date(p.at)&&finite(p.value)&&p.value>=0&&(i===0||Date.parse(p.at)>Date.parse(s.equity[i-1]!.at))))return fail()
  if(!validDiagnostics(s,r))return fail()
 }
 if(r.outcomes.length!==2||![7,30].every(days=>r.outcomes.filter(o=>o.days===days).length===1))return fail()
 for(const o of r.outcomes){
  if(![o.eligibleSignals,o.completed,o.profitable,o.skippedOverlap,o.unfinished].every(count)||o.profitable>o.completed||o.eligibleSignals!==o.completed+o.skippedOverlap+o.unfinished
    ||o.assessment!==(o.completed<30?'SMALL_SAMPLE':'HISTORICAL_ONLY')
    ||(o.completed===0?o.observedRate!==null:!finite(o.observedRate)||Math.abs(o.observedRate-100*o.profitable/o.completed)>1e-6))return fail()
 }
 if(!validRegimes(r))return fail()
 return j
}
export function percent(value:number|null){return value===null?'산출 불가':value.toLocaleString('ko-KR',{maximumFractionDigits:2})+'%'}
export function backtestTime(value:string|null|undefined){
 return !value||!date(value)?'—':new Intl.DateTimeFormat('ko-KR',{timeZone:'Asia/Seoul',year:'numeric',month:'2-digit',day:'2-digit',hour:'2-digit',minute:'2-digit',hourCycle:'h23'}).format(new Date(value))+' KST'
}
export function curvePoints(strategy:BacktestStrategy,minimum:number,maximum:number){
 const step=Math.max(1,Math.ceil(strategy.equity.length/500)),range=Math.max(.01,maximum-minimum)
 return strategy.equity.filter((_,i)=>i%step===0||i===strategy.equity.length-1).map(p=>{
  const start=Date.parse(strategy.equity[0]!.at),end=Date.parse(strategy.equity.at(-1)!.at)
  return (20+960*(Date.parse(p.at)-start)/Math.max(1,end-start)).toFixed(1)+','+(170-145*(p.value-minimum)/range).toFixed(1)
 }).join(' ')
}
