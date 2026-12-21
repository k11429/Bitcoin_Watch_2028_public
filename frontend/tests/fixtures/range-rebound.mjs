import {ruleFixture,ethMarket} from './alt-rule-feed.mjs'
import {jobFixture,fixtureRequest} from './alt-backtest.mjs'
export function rangeFixture(market=ethMarket,at='2026-09-18T04:10:00Z'){
 const feed=ruleFixture(market,at)
 const labels=['평균 기울기','방향 효율','양방향 왕복','박스 폭','범위·변동폭 유지','하단 이탈 후 회복','중심선 여유 / 무효화 거리']
 const details=['0.04 ≤ 0.10','0.12 ≤ 0.35','6회 ≥ 4회','6 ATR · 3 이상 12 이하','현재 True Range 1.2 ATR ≤ 2.5 ATR','직전 95 < 하단 96 · 현재 97 ≥ 96, 중심 100 미만','(100 − 97) / (97 − 94.5) = 1.2 ≥ 1']
 feed.rangePeriods=feed.periods.map(p=>({ruleVersion:'range-rebound-v1',timeframe:p.timeframe,asOf:at,candleThrough:p.candleThrough,inputHash:'b'.repeat(64),quality:'READY',state:'BUY_REVIEW',title:'횡보장 반등 매수 검토',metrics:{price:97,previousClose:95,center:100,lower:96,upper:104,atr:2,normalizedSlope:.04,efficiencyRatio:.12,boxLow:94,boxHigh:106,boxWidthAtr:6,invalidation:94.5,roomRiskRatio:1.2,rangeCrossings:6},checks:['range-slope','range-efficiency','range-crossings','range-width','range-intact','reentry','room-risk'].map((id,i)=>({id,label:labels[i],passed:true,detail:details[i]})),blockers:[],notes:['화면 검수용 가상 자료 · 실제 매수 추천이나 성과가 아니에요.']}))
 return feed
}
export function rangeBacktestFixture(request=fixtureRequest()){
 const job=jobFixture(request,'COMPLETED'),r=job.result
 r.version='btc-backtest-v2';r.rangeVersion='range-rebound-v1'
 r.strategies.push({...structuredClone(r.strategies[0]),id:'range',title:'저장된 횡보장 반등 규칙 제목'})
 const s=r.strategies[3],start=r.evaluationFrom,end=r.evaluationThrough,fee=request.feePercent/100,slip=request.slippagePercent/100
 const net=(110*(1-slip)*(1-fee)/(100*(1+slip)*(1+fee))-1)*100,slipOnly=(110*(1-slip)/(100*(1+slip))-1)*100
 const evidence=(at,state)=>({rule:'range',state,candleThrough:at,trendScore:null,entryScore:null,exitScore:null,reasons:[{label:'고정한 박스 기준',entryPoints:null,exitPoints:null,detail:'검수용 가상 반등 근거 · 실제 거래나 성과가 아니에요.'}],metrics:[{label:'고정 중심선',value:105,unit:'PRICE'},{label:'고정 무효화선',value:90,unit:'PRICE'},{label:'보유 봉 수',value:1,unit:'COUNT'}],blockers:[]})
 Object.assign(s,{returnPercent:net,entries:1,completedTrades:1,wins:1,winRate:100,exposurePercent:100,equity:[{at:start,value:1},{at:end,value:1+net/100}],trades:[{signalAt:start,entryAt:start,exitSignalAt:end,exitAt:end,entryPrice:100*(1+slip),exitPrice:110*(1-slip),netReturnPercent:net,exitReason:'RANGE_TARGET',closed:true,analysis:{valuedAt:end,holdingSeconds:(Date.parse(end)-Date.parse(start))/1000,rawEntryPrice:100,rawEndPrice:110,grossReturnPercent:10,slippageImpactPp:10-slipOnly,feeImpactPp:slipOnly-net,costImpactPp:10-net,startingEquity:1,endingEquity:1+net/100,contributionPp:net,entry:evidence(start,'BUY_REVIEW'),exit:evidence(end,'RANGE_TARGET'),range:{ruleVersion:'range-rebound-v1',target:105,stop:90,holdingBars:1,maxHoldingBars:10}}}],analysis:{version:'btc-backtest-diagnostics-v1',grossReturnPercent:10,slippageImpactPp:10-slipOnly,feeImpactPp:slipOnly-net,costImpactPp:10-net,cashIntervals:[]}})
 r.regimeAnalysis={version:'btc-backtest-regimes-v1',classifier:'btc-price-regime-ma60-slope5-v1',timeframe:request.timeframe,averageBars:60,slopeBars:5,segments:[{state:'MIXED',startIndex:0,endIndex:1,from:start,through:end,evidence:{asOf:start,price:100,ma60:100,previousMa60:100}}],strategies:r.strategies.map(strategy=>({id:strategy.id,groups:['UP','DOWN','MIXED','UNKNOWN'].map(state=>{const period=state==='MIXED',range=strategy.id==='range'&&period;return {state,bars:period?1:0,episodes:period?1:0,heldBars:range?1:0,contributionPp:range?net:0,entries:range?1:0,completedTrades:range?1:0,wins:range?1:0,losses:0,breakevens:0,openTrades:0,winRate:range?100:null,assessment:!period?'NO_PERIOD':range?'SMALL_SAMPLE':'NO_ENTRY'}})}))}
 return job
}
