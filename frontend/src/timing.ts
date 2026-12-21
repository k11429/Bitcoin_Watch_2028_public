import type { TrendResult } from './trend'
import { parseInvestmentTrend } from './investmentOverview.ts'
import {validRangePeriods,type RangePeriod} from './rangeRebound.ts'
export const timingVersion='btc-timing-v1'
export const timingTitles={
  HELD:'시점 판단 보류', WAIT:'시점 확인 대기', CHASE_WAIT:'추격 매수 대기',
  BUY_REVIEW:'매수 시점 검토', REDUCE_REVIEW:'보유 물량 위험 축소 검토',
  PROFIT_REVIEW:'이익 중인 매매 물량 익절 검토', CONFLICT:'진입·축소 근거 충돌',
}
export type TimingState=keyof typeof timingTitles
export interface TimingPeriod {
  ruleVersion:string; timeframe:string; asOf:string; candleThrough:string|null; inputHash:string
  quality:'READY'|'HELD'; state:TimingState; title:string
  score:number|null; entryScore:number|null; exitScore:number|null; rawEntryScore:number|null
  context:{timeframe:string;status:string;score:number|null;candleThrough:string|null}|null
  metrics:Record<string,number>|null
  parts:{id:string;label:string;entry:number;exit:number;detail:string}[]
  blockers:string[]; notes:string[]
}
export interface TimingFeed {
  ruleVersion:string; validationStatus:string; asOf:string; provider:string; symbol:string
  trendState:TrendResult; periods:TimingPeriod[]
  rangePeriods?:RangePeriod[]
  accountId?:number|null
  application?:{scope:'WATCHLIST_ALT';policyVersion:'alt-price-rules-v1';notes:string[]}|null
  source?:{status:string;refreshing:boolean;fetchedAt:string|null;retryAt:string|null;candleCounts:Record<string,number>}|null
}
const ids=['location','confirmation','momentum','volume','room','breakdown','exhaustion']
const metrics=['price','ema20','rsi','previousRsi','macdHistogram','previousMacdHistogram','atr','volumeRatio','extensionAtr','priorLow','priorHigh','entryInvalidation']
const timestamp=(v:unknown):v is string=>typeof v==='string'&&Number.isFinite(Date.parse(v))
const points=(v:unknown):v is number=>typeof v==='number'&&Number.isInteger(v)&&v>=0&&v<=100
const strings=(v:unknown):v is string[]=>Array.isArray(v)&&v.every(x=>typeof x==='string')
const fail=()=>{throw new Error('매매 시점의 시장·계산 근거를 확인하지 못했어요.')}
export function parseTimingFeed(value:unknown,provider:string,symbol=provider==='UPBIT'?'KRW-BTC':'BTCUSDT',accountId?:number):TimingFeed {
  const f=value as TimingFeed
  if(!f||f.ruleVersion!==timingVersion||f.validationStatus!=='RESEARCH_NOT_PROVEN'||!timestamp(f.asOf)
    ||!Array.isArray(f.periods)||f.periods.length!==3) return fail()
  const trend=parseInvestmentTrend(value,provider,symbol)
  if(f.rangePeriods!==undefined&&!validRangePeriods(f.rangePeriods,f.asOf))return fail()
  if(!(provider==='UPBIT'?/^KRW-[A-Z0-9]{1,20}$/:/^[A-Z0-9]{1,20}USDT$/).test(symbol))return fail()
  const isAlt=symbol!==(provider==='UPBIT'?'KRW-BTC':'BTCUSDT')
  if(isAlt){
    const s=f.source,a=f.application
    if(!Number.isSafeInteger(accountId)||!accountId||f.accountId!==accountId
      ||!a||a.scope!=='WATCHLIST_ALT'||a.policyVersion!=='alt-price-rules-v1'||!strings(a.notes)
      ||!s||!['READY','LOADING','DISABLED','SOURCE_UNAVAILABLE','STALE','NOT_LISTED','CAUTION','BUSY'].includes(s.status)
      ||typeof s.refreshing!=='boolean'||s.status==='READY'&&s.fetchedAt===null||!(s.fetchedAt===null||timestamp(s.fetchedAt)&&Date.parse(s.fetchedAt)<=Date.parse(f.asOf))
      ||!(s.retryAt===null||timestamp(s.retryAt))||!s.candleCounts
      ||!['4h','1d','1w'].every(tf=>Number.isInteger(s.candleCounts[tf])&&s.candleCounts[tf]!>=0&&s.candleCounts[tf]!<=250)
      ||s.status!=='READY'&&(f.periods.some(p=>p?.quality!=='HELD')||trend.timeframes.some(t=>t.score!==null)||f.rangePeriods?.some(p=>p.quality!=='HELD')))return fail()
  }
  if(trend.asOf!==f.asOf||!['4h','1d','1w'].every(tf=>f.periods.filter(p=>p?.timeframe===tf).length===1))return fail()
  for(const p of f.periods){
    if(p.ruleVersion!==timingVersion||p.asOf!==f.asOf||!Object.hasOwn(timingTitles,p.state)
      ||typeof p.inputHash!=='string'||!/^[a-f0-9]{64}$/.test(p.inputHash)
      ||!strings(p.blockers)||!strings(p.notes)||!Array.isArray(p.parts)
      ||!(p.candleThrough===null||timestamp(p.candleThrough)&&Date.parse(p.candleThrough)<=Date.parse(f.asOf)))return fail()
    if(p.context!==null&&(!p.context||p.context.timeframe!==(p.timeframe==='4h'?'1d':'1w')
      ||typeof p.context.status!=='string'||!(p.context.score===null||points(p.context.score))
      ||!(p.context.candleThrough===null||timestamp(p.context.candleThrough)&&Date.parse(p.context.candleThrough)<=Date.parse(f.asOf))))return fail()
    if(p.quality==='HELD'){
      if(p.state!=='HELD'||p.score!==null||p.entryScore!==null||p.exitScore!==null||p.rawEntryScore!==null
        ||p.metrics!==null||p.parts.length!==0||p.blockers.length===0)return fail()
      continue
    }
    if(p.quality!=='READY'||p.state==='HELD'||p.candleThrough===null
      ||!points(p.score)||!points(p.entryScore)||!points(p.exitScore)||!points(p.rawEntryScore)
      ||p.entryScore>p.rawEntryScore||p.score!==Math.round(50+(p.entryScore-p.exitScore)/2)
      ||p.parts.length!==ids.length||!ids.every(id=>p.parts.filter(part=>part?.id===id).length===1)
      ||!p.parts.every(part=>typeof part.label==='string'&&typeof part.detail==='string'&&points(part.entry)&&points(part.exit))
      ||p.rawEntryScore!==p.parts.reduce((n,part)=>n+part.entry,0)
      ||p.exitScore!==Math.min(100,p.parts.reduce((n,part)=>n+part.exit,0))
      ||!p.metrics||!metrics.every(key=>typeof p.metrics?.[key]==='number'&&Number.isFinite(p.metrics[key])))return fail()
    if(p.metrics.price!<=0||p.metrics.atr!<=0||p.metrics.ema20!<=0
      ||p.metrics.rsi!<0||p.metrics.rsi!>100||p.metrics.previousRsi!<0||p.metrics.previousRsi!>100
      ||p.metrics.volumeRatio!<0||p.metrics.priorLow!<=0||p.metrics.priorHigh!<p.metrics.priorLow!)return fail()
    if(p.state==='BUY_REVIEW'&&(p.entryScore<70||p.blockers.length>0))return fail()
  }
  return f
}
export function timingReady(p:TimingPeriod|undefined,at:string|undefined,now:number):boolean {
  if(!p||!at||p.quality!=='READY'||p.score===null||!p.candleThrough||p.asOf!==at
    ||!timestamp(at)||!Number.isFinite(now)||now-Date.parse(at)>90000||Date.parse(at)>now+5000)return false
  const grace=p.timeframe==='4h'?180000:1800000
  const period=p.timeframe==='4h'?14400000:p.timeframe==='1d'?86400000:604800000
  const offset=p.timeframe==='1w'?345600000:0 // Monday UTC, relative to Thursday epoch.
  const expected=Math.floor((now-grace-offset)/period)*period+offset
  return Date.parse(p.candleThrough)<=Date.parse(at)&&Date.parse(p.candleThrough)>=expected
}
export function timingTone(state:TimingState):'held'|'neutral'|'up'|'down' {
  return state==='HELD'?'held':state==='BUY_REVIEW'?'up':['REDUCE_REVIEW','PROFIT_REVIEW'].includes(state)?'down':'neutral'
}
