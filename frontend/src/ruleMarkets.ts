import type {WatchMarket} from './researchWorkspace'
export const defaultRuleMarkets:WatchMarket[]=[
  {provider:'BINANCE_SPOT',symbol:'BTCUSDT',asset:'BTC',quote:'USDT',name:'비트코인'},
  {provider:'UPBIT',symbol:'KRW-BTC',asset:'BTC',quote:'KRW',name:'비트코인'},
]
export const ruleMarketKey=(m:WatchMarket)=>`${m.provider}:${m.symbol}`
export const isAltRuleMarket=(provider:string,symbol:string)=>symbol!==(provider==='UPBIT'?'KRW-BTC':'BTCUSDT')
export function ruleMarketChoices(items:WatchMarket[]){
  const choices=new Map(defaultRuleMarkets.map(m=>[ruleMarketKey(m),m]))
  for(const market of items)choices.set(ruleMarketKey(market),market)
  return [...choices.values()]
}
export function ruleSourceLabel(status:string|undefined){
  return ({READY:'원천 자료 확인',LOADING:'첫 분석 자료 수집 중',DISABLED:'수집 비활성',SOURCE_UNAVAILABLE:'원천 조회 실패',STALE:'분석 자료 지연',NOT_LISTED:'거래 지원 미확인',CAUTION:'거래 유의 · 판단 보류',BUSY:'수집 대기 중'} as Record<string,string>)[status??'']??'서버 응답 대기'
}
