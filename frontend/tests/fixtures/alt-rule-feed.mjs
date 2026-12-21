export const ethMarket={provider:'BINANCE_SPOT',symbol:'ETHUSDT',asset:'ETH',quote:'USDT',name:'이더리움'}
export const shibMarket={provider:'BINANCE_SPOT',symbol:'SHIBUSDT',asset:'SHIB',quote:'USDT',name:'시바이누'}
export function ruleFixture(market=ethMarket,at='2026-09-14T04:10:00Z',accountId=12){
 const epoch=Date.parse(at),close=tf=>{const period=tf==='4h'?14400000:tf==='1d'?86400000:604800000,offset=tf==='1w'?345600000:0;return new Date(Math.floor((epoch-offset)/period)*period+offset).toISOString()}
 const ids=['location','confirmation','momentum','volume','room','breakdown','exhaustion']
 const periods=['4h','1d','1w'].map(timeframe=>({ruleVersion:'btc-timing-v1',timeframe,asOf:at,candleThrough:close(timeframe),inputHash:'a'.repeat(64),quality:'READY',state:'WAIT',title:'시점 확인 대기',score:63,entryScore:25,exitScore:0,rawEntryScore:25,context:{timeframe:timeframe==='4h'?'1d':'1w',status:'READY',score:75,candleThrough:close(timeframe==='4h'?'1d':'1w')},metrics:{price:100,ema20:100,rsi:55,previousRsi:50,macdHistogram:1,previousMacdHistogram:0,atr:10,volumeRatio:1,extensionAtr:0,priorLow:90,priorHigh:110,entryInvalidation:85},parts:ids.map((id,i)=>({id,label:id,entry:i===0?25:0,exit:0,detail:'가상 자료'})),blockers:['회복 마감 확인 대기'],notes:['종목별 수익성은 검증하지 않았어요.']}))
 return {ruleVersion:'btc-timing-v1',validationStatus:'RESEARCH_NOT_PROVEN',asOf:at,provider:market.provider,symbol:market.symbol,periods,trendState:{asOf:at,ruleVersion:'trend-v2.1',candlePolicy:'CLOSED_ONLY',score:65,state:'UPTREND',quality:'READY',coveragePercent:100,summary:'가상 검수',timeframes:periods.map((p,i)=>({timeframe:p.timeframe,weight:[25,45,30][i],asOf:p.candleThrough,receivedAt:at,status:'READY',state:'UPTREND',score:[60,65,70][i],coveragePercent:100,candleCount:250,excludedOpenCandles:0,warnings:[],contributions:[]}))},...(market.asset==='BTC'?{}:{accountId,application:{scope:'WATCHLIST_ALT',policyVersion:'alt-price-rules-v1',notes:['가상 자료 · 수익성 검증 아님']},source:{status:'READY',refreshing:false,fetchedAt:at,retryAt:at,candleCounts:{'4h':250,'1d':250,'1w':250}}})}
}
export function holdRuleFixture(feed,status='LOADING'){
 feed.source.status=status;feed.source.refreshing=status==='LOADING'
 for(const p of feed.periods)Object.assign(p,{quality:'HELD',state:'HELD',title:'시점 판단 보류',score:null,entryScore:null,exitScore:null,rawEntryScore:null,context:null,metrics:null,parts:[],blockers:['자료 수집·검증 대기']})
 for(const h of feed.trendState.timeframes)Object.assign(h,{score:null,status:'INSUFFICIENT_DATA',state:'UNKNOWN',warnings:['자료 수집·검증 대기'],contributions:[]})
 Object.assign(feed.trendState,{score:null,quality:'INSUFFICIENT_DATA',state:'UNKNOWN'})
 return feed
}
