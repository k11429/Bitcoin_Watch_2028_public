import type { TrendEvidence, TrendResult } from './trend'
export function parseInvestmentTrend(v: unknown, provider: string, symbol=provider==='UPBIT'?'KRW-BTC':'BTCUSDT'): TrendResult {
  const x=v as { provider?:string; symbol?:string; trendState?:TrendResult }
  const t=x?.trendState
  if(!['UPBIT','BINANCE_SPOT'].includes(provider) || x?.provider!==provider || x?.symbol!==symbol || !t
    || t.ruleVersion!=='trend-v2.1' || t.candlePolicy!=='CLOSED_ONLY' || !Number.isFinite(Date.parse(t.asOf))
    || !Array.isArray(t.timeframes) || t.timeframes.length!==3
    || !['4h','1d','1w'].every(tf=>t.timeframes.filter(h=>h.timeframe===tf).length===1)
    || !t.timeframes.every(h=>h.score===null || Number.isFinite(h.score)&&h.score>=0&&h.score<=100)
    || !t.timeframes.every(h=>['READY','PARTIAL','INSUFFICIENT_DATA','STALE','GAPPED'].includes(h.status)
      && Array.isArray(h.warnings) && h.warnings.every(w=>typeof w==='string')
      && Array.isArray(h.contributions) && h.contributions.every(p=>typeof p.id==='string'&&typeof p.explanation==='string'
        && (p.points===null || Number.isFinite(p.points)) && Number.isFinite(p.maximumPoints)&&p.maximumPoints>0))) throw new Error('기간별 분석의 시장·자료 형식을 확인하지 못했어요.')
  return t
}
export function technicalReady(h: TrendEvidence | undefined, at: string, now: number) {
  const period=h?.timeframe==='4h'?14400000:h?.timeframe==='1d'?86400000:604800000
  return !!h && ['READY','PARTIAL'].includes(h.status) && h.score!==null && h.asOf!==null
    && Date.parse(h.asOf)<=Date.parse(at) && now-Date.parse(h.asOf)<=period+1800000
    && now-Date.parse(at)<=90000 && Date.parse(at)<=now+5000
}
export function componentGauge(h: TrendEvidence | undefined, ids: string[]) {
  if(!h || !['READY','PARTIAL'].includes(h.status)) return null
  const parts=ids.map(id=>h.contributions.find(p=>p.id===id))
  if(parts.some(p=>!p || p.points===null || Math.abs(p.points)>p.maximumPoints)) return null
  const maximum=parts.reduce((s,p)=>s+p!.maximumPoints,0)
  return Math.round(50+parts.reduce((s,p)=>s+p!.points!,0)/maximum*50)
}
export function gaugeLabel(score: number | null) {
  return score===null?'판단 보류':score>=80?'상승 조건 우세 · 높음':score>=60?'상승 조건 우세':score>=40?'중립 · 조건 혼재':score>=20?'하락 조건 우세':'하락 조건 우세 · 높음'
}
export const averageIds=['price-ma200','price-ma120','ma120-ma200','ma20-ma60','ma120-slope']
