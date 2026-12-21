import type {BacktestReport} from './backtest'

export const regimeStates=['UP','DOWN','MIXED','UNKNOWN'] as const
export type RegimeState=typeof regimeStates[number]
export interface RegimeEvidence {asOf:string;price:number|null;ma60:number|null;previousMa60:number|null}
export interface RegimeSegment {state:RegimeState;startIndex:number;endIndex:number;from:string;through:string;evidence:RegimeEvidence}
export interface RegimeGroup {state:RegimeState;bars:number;episodes:number;heldBars:number;contributionPp:number;entries:number;completedTrades:number;wins:number;losses:number;breakevens:number;openTrades:number;winRate:number|null;assessment:string}
export interface RegimeAnalysis {version:string;classifier:string;timeframe:string;averageBars:number;slopeBars:number;segments:RegimeSegment[];strategies:{id:string;groups:RegimeGroup[]}[]}
export const regimeLabel=(state:RegimeState)=>({UP:'상승형',DOWN:'하락형',MIXED:'횡보·혼재',UNKNOWN:'분류 보류'})[state]
export const sampleLabel=(assessment:string)=>({NO_PERIOD:'해당 장세 없음',NO_ENTRY:'진입 없음',SMALL_SAMPLE:'표본 부족 · 종료 30건 미만',HISTORICAL_ONLY:'과거 관측 · 검증 완료 아님'}[assessment]??'자료 확인 필요')
const finite=(v:unknown):v is number=>typeof v==='number'&&Number.isFinite(v)
const count=(v:unknown):v is number=>finite(v)&&Number.isInteger(v)&&v>=0
const close=(a:number,b:number)=>finite(a)&&finite(b)&&Math.abs(a-b)<1e-7*Math.max(1,Math.abs(a),Math.abs(b))
const time=(v:unknown)=>typeof v==='string'?Date.parse(v):NaN
function evidenceMatches(s:RegimeSegment){
 const e=s.evidence
 if(!e||!Number.isFinite(time(e.asOf))||time(e.asOf)!==time(s.from))return false
 if(s.state==='UNKNOWN')return e.price===null&&e.ma60===null&&e.previousMa60===null
 if(![e.price,e.ma60,e.previousMa60].every(v=>finite(v)&&v>0))return false
 const classified=e.price!>e.ma60!&&e.ma60!>e.previousMa60!?'UP':e.price!<e.ma60!&&e.ma60!<e.previousMa60!?'DOWN':'MIXED'
 return s.state===classified
}

export function validRegimes(r:BacktestReport):boolean {
 const a=r.regimeAnalysis
 if(a==null)return true
 if(r.status!=='RESEARCH_ONLY'||a.version!=='btc-backtest-regimes-v1'||a.classifier!=='btc-price-regime-ma60-slope5-v1'
  ||a.timeframe!==r.request.timeframe||a.averageBars!==60||a.slopeBars!==5||!Array.isArray(a.segments)
  ||!a.segments.length||a.segments.length>r.evaluatedBars||!Array.isArray(a.strategies)||a.strategies.length!==r.strategies.length)return false
 const base=r.strategies[0]?.equity
 if(!base||base.length!==r.evaluatedBars+1||base[0]!.at!==r.evaluationFrom||base.at(-1)!.at!==r.evaluationThrough)return false
 const states:RegimeState[]=[],episodes=new Map(regimeStates.map(k=>[k,0]))
 let end=0,previous:RegimeState|undefined
 for(const s of a.segments){
  if(!s||!regimeStates.includes(s.state)||!count(s.startIndex)||!count(s.endIndex)||s.startIndex!==end||s.endIndex<=end
   ||s.endIndex>r.evaluatedBars||s.state===previous||s.from!==base[s.startIndex]!.at||s.through!==base[s.endIndex]!.at||!evidenceMatches(s))return false
  for(let i=s.startIndex;i<s.endIndex;i++)states.push(s.state)
  episodes.set(s.state,episodes.get(s.state)!+1);end=s.endIndex;previous=s.state
 }
 if(end!==r.evaluatedBars)return false
 for(const s of r.strategies){
  const matches=a.strategies.filter(v=>v&&v.id===s.id)
  if(matches.length!==1||!Array.isArray(matches[0]!.groups)||matches[0]!.groups.length!==4)return false
  if(s.equity.length!==base.length||s.equity.some((p,i)=>p.at!==base[i]!.at)||!close(s.equity[0]!.value,1)
   ||!close((s.equity.at(-1)!.value-1)*100,s.returnPercent))return false
  const expected=new Map(regimeStates.map(state=>[state,{bars:0,heldBars:0,contributionPp:0,entries:0,completedTrades:0,wins:0,losses:0,breakevens:0,openTrades:0}]))
  let tradeIndex=0
  for(let i=0;i<states.length;i++){
   const g=expected.get(states[i]!)!;g.bars++;g.contributionPp+=(s.equity[i+1]!.value-s.equity[i]!.value)*100
   const at=time(base[i]!.at)
   while(tradeIndex<s.trades.length&&s.trades[tradeIndex]!.closed&&time(s.trades[tradeIndex]!.exitAt)<=at)tradeIndex++
   if(tradeIndex<s.trades.length){
    const t=s.trades[tradeIndex]!
    if(time(t.entryAt)<=at)g.heldBars++
    if(time(t.entryAt)!==at)continue
    g.entries++
    if(!t.closed){g.openTrades++;continue}
    g.completedTrades++;if(t.netReturnPercent>0)g.wins++;else if(t.netReturnPercent<0)g.losses++;else g.breakevens++
   }
  }
  let contribution=0,entries=0,completed=0,held=0,open=0
  for(const state of regimeStates){
   const rows=matches[0]!.groups.filter(g=>g&&g.state===state),e=expected.get(state)!
   if(rows.length!==1)return false
   const g=rows[0]!
   if(!['bars','heldBars','entries','completedTrades','wins','losses','breakevens','openTrades'].every(k=>count(g[k as keyof RegimeGroup])&&g[k as keyof RegimeGroup]===e[k as keyof typeof e])
    ||g.episodes!==episodes.get(state)||g.heldBars>g.bars||!close(g.contributionPp,e.contributionPp)
    ||(g.completedTrades===0?g.winRate!==null:!close(g.winRate!,100*g.wins/g.completedTrades))
    ||g.assessment!==(g.bars===0?'NO_PERIOD':g.entries===0?'NO_ENTRY':g.completedTrades<30?'SMALL_SAMPLE':'HISTORICAL_ONLY'))return false
   contribution+=g.contributionPp;entries+=g.entries;completed+=g.completedTrades;held+=g.heldBars;open+=g.openTrades
  }
  if(!close(contribution,s.returnPercent)||entries!==s.entries||completed!==s.completedTrades||open!==(s.openPosition?1:0)||!close(100*held/r.evaluatedBars,s.exposurePercent))return false
 }
 return true
}
