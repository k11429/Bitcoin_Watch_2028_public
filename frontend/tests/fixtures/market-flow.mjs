// Synthetic incomplete P0-A sample; never an operational market observation.
export function flowFixture(){
  const at='2026-09-23T00:02:00Z'
  return {current:{version:'market-flow-p0a-v1',asOf:at,market:'BTC',state:'INSUFFICIENT_DATA',priceStructure:'UNKNOWN',flowDriver:'UNKNOWN',supplyPressure:'UNKNOWN',quality:'INSUFFICIENT',usableEvidence:0,totalEvidence:13,candleThrough:null,
    evidence:['PRICE_4h','PRICE_1d','BINANCE_FUTURES_OI','BINANCE_FUTURES_SETTLED','BINANCE_FUTURES_QUOTE','BYBIT_OI','BYBIT_SETTLED','BYBIT_QUOTE','ETF_5D','SPOT_CVD','FUTURES_CVD','LIQUIDATIONS','WHALE'].map(id=>({id,label:id,status:'MISSING',usable:false,value:null,unit:'',changePercent:null,windowStart:null,windowEnd:null,availableAt:null,source:'',basis:'UNKNOWN',detail:'자료 미확보'})),
    candidates:['SPOT_SUPPORTED_RALLY','POST_BREAKOUT_CONSOLIDATION','HEALTHY_PULLBACK_CANDIDATE','LEVERAGE_BUILDUP_RISK','SHORT_COVERING_CANDIDATE','LEVERAGE_FLUSH','DISTRIBUTION_RISK'].map(code=>({code,label:code,status:'UNKNOWN',conditions:[{label:'추가 관측',status:'UNKNOWN',detail:'미연결'}],counterEvidence:'동일 창의 반증 확인 필요'})),
    etf:{calendarVersion:'nyse-published-2026-2028-v1',coverageId:'FARSIDE_US_SPOT_BTC_DAILY_TOTAL_V1',expectedThrough:'2026-09-22',status:'PENDING',windows:[1,3,5,20].map(tradingDays=>({tradingDays,status:'PENDING',from:'2026-09-22',through:'2026-09-22',netUsd:null,entryIds:[],missingDates:['2026-09-22']})),entries:[]},
    limitations:['기존 점수 미반영'],includedInScores:false,historicalReplayEligible:false},history:[],collectorStatus:'WAITING',lastRecordedAt:null}
}
