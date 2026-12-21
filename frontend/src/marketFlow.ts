export interface FlowEvidence { id:string;label:string;status:string;usable:boolean;value:number|null;unit:string;changePercent:number|null;windowStart:string|null;windowEnd:string|null;availableAt:string|null;source:string;basis:string;detail:string }
export interface EtfEntry { id:string;tradeDate:string;revision:number;status:string;netUsd:number|null;completeCoverage:boolean;publishedAt:string|null;availableAt:string;sourceUrl:string;coverageId:string;note:string;payloadHash:string }
export interface EtfWindow { tradingDays:number;status:string;from:string|null;through:string|null;netUsd:number|null;entryIds:string[];missingDates:string[] }
export interface FlowAssessment { version:string;asOf:string;market:string;state:string;priceStructure:string;flowDriver:string;supplyPressure:string;quality:string;usableEvidence:number;totalEvidence:number;candleThrough:string|null;evidence:FlowEvidence[];candidates:{code:string;label:string;status:string;conditions:{label:string;status:string;detail:string}[];counterEvidence:string}[];etf:{calendarVersion:string;coverageId:string;expectedThrough:string|null;status:string;windows:EtfWindow[];entries:EtfEntry[]};limitations:string[];includedInScores:false;historicalReplayEligible:false }
export interface FlowHistory { id:string;assessedAt:string;phase:string;candleThrough:string|null;state:string;priceStructure:string;ruleVersion:string;inputHash:string }
export interface FlowReport { current:FlowAssessment;history:FlowHistory[];collectorStatus:string;lastRecordedAt:string|null;streams?:{stream:string;state:string;connectedAt:string|null;lastMessageAt:string|null;duplicates:number;invalidMessages:number;source:string}[];alerts?:{id:string;assessmentId:string;code:string;severity:string;createdAt:string;message:string}[] }
const object=(v:unknown):v is Record<string,unknown>=>!!v&&typeof v==='object'&&!Array.isArray(v)
const time=(v:unknown)=>typeof v==='string'&&Number.isFinite(Date.parse(v))
const optionalTime=(v:unknown)=>v===null||time(v)
const finite=(v:unknown)=>typeof v==='number'&&Number.isFinite(v)
const number=(v:unknown)=>v===null||finite(v)
const strings=(v:unknown)=>Array.isArray(v)&&v.every(x=>typeof x==='string')
const date=(v:unknown)=>typeof v==='string'&&/^\d{4}-\d{2}-\d{2}$/.test(v)&&new Date(v).toISOString().slice(0,10)===v
const hash=(v:unknown)=>typeof v==='string'&&/^[a-f0-9]{64}$/.test(v)
const id=(v:unknown)=>typeof v==='string'&&/^[a-f0-9-]{36}$/.test(v)
function fail():never { throw new Error('시장 수급 응답 형식을 확인하지 못했어요. 서버 적용 상태를 확인해 주세요.') }
export function parseEtfEntries(v:unknown):EtfEntry[] {
  if(!Array.isArray(v)||!v.every(e=>object(e)&&id(e.id)&&date(e.tradeDate)&&Number.isInteger(e.revision)&&Number(e.revision)>0
    &&['PENDING','PARTIAL','REPORTED','REVISED','NON_TRADING_DAY'].includes(String(e.status))&&number(e.netUsd)&&typeof e.completeCoverage==='boolean'
    &&optionalTime(e.publishedAt)&&time(e.availableAt)&&e.sourceUrl==='https://farside.co.uk/btc/'&&e.coverageId==='FARSIDE_US_SPOT_BTC_DAILY_TOTAL_V1'
    &&typeof e.note==='string'&&hash(e.payloadHash)
    &&(!['PENDING','NON_TRADING_DAY'].includes(String(e.status))||(e.netUsd===null&&!e.completeCoverage))
    &&(!['REPORTED','REVISED'].includes(String(e.status))||(finite(e.netUsd)&&e.completeCoverage&&time(e.publishedAt)))
    &&(e.publishedAt===null||Date.parse(String(e.publishedAt))<=Date.parse(String(e.availableAt)))))fail()
  return v as EtfEntry[]
}
export function parseFlowAssessment(v:unknown):FlowAssessment {
  if(!object(v)||!['market-flow-p0a-v1','market-flow-v2.0'].includes(String(v.version))||v.market!=='BTC'
    ||!['INSUFFICIENT_DATA','AMBIGUOUS','SPOT_SUPPORTED_RALLY','POST_BREAKOUT_CONSOLIDATION','HEALTHY_PULLBACK_CANDIDATE','LEVERAGE_BUILDUP_RISK','SHORT_COVERING_CANDIDATE','LEVERAGE_FLUSH','DISTRIBUTION_RISK'].includes(String(v.state))
    ||!['UNKNOWN','MIXED','SPOT_SUPPORTED','LEVERAGE_EXPANSION','SHORT_COVERING'].includes(String(v.flowDriver))||!['UNKNOWN','LOW','INCREASING','DISTRIBUTION_RISK'].includes(String(v.supplyPressure))
    ||!['UP','DOWN','SIDEWAYS','MIXED','UNKNOWN'].includes(String(v.priceStructure))||!['LIMITED','INSUFFICIENT','SUFFICIENT'].includes(String(v.quality))
    ||!time(v.asOf)||!optionalTime(v.candleThrough)||v.includedInScores!==false||v.historicalReplayEligible!==false||!strings(v.limitations)
    ||!Number.isInteger(v.usableEvidence)||!Number.isInteger(v.totalEvidence)||!Array.isArray(v.evidence)||v.evidence.length<13||v.evidence.length>100)fail()
  if(v.version==='market-flow-p0a-v1'&&(v.state!=='INSUFFICIENT_DATA'||v.flowDriver!=='UNKNOWN'||v.supplyPressure!=='UNKNOWN'||v.evidence.length!==13))fail()
  if(!v.evidence.every(e=>object(e)&&typeof e.id==='string'&&typeof e.label==='string'&&typeof e.status==='string'&&typeof e.usable==='boolean'
    &&number(e.value)&&number(e.changePercent)&&typeof e.unit==='string'&&optionalTime(e.windowStart)&&optionalTime(e.windowEnd)&&optionalTime(e.availableAt)
    &&typeof e.source==='string'&&typeof e.basis==='string'&&typeof e.detail==='string'
    &&(!e.usable||(e.status==='READY'&&finite(e.value)&&time(e.windowEnd)&&time(e.availableAt)
      &&Date.parse(String(e.windowEnd))<=Date.parse(String(v.asOf))&&Date.parse(String(e.availableAt))<=Date.parse(String(v.asOf))))))fail()
  if(new Set(v.evidence.map(e=>e.id)).size!==v.evidence.length||v.totalEvidence!==v.evidence.length||v.usableEvidence!==v.evidence.filter(e=>e.usable).length)fail()
  if(!Array.isArray(v.candidates)||v.candidates.length!==7||!v.candidates.every(c=>object(c)&&typeof c.code==='string'&&typeof c.label==='string'
    &&(v.version==='market-flow-p0a-v1'?c.status==='UNKNOWN':['UNKNOWN','MET','NOT_MET'].includes(String(c.status)))&&typeof c.counterEvidence==='string'&&Array.isArray(c.conditions)&&c.conditions.length>0
    &&c.conditions.every(x=>object(x)&&typeof x.label==='string'&&typeof x.detail==='string'&&['UNKNOWN','MET','NOT_MET'].includes(String(x.status)))))fail()
  if(v.version==='market-flow-v2.0'){
    const met=v.candidates.filter(c=>c.status==='MET')
    if(v.candidates.some(c=>c.status==='MET'&&c.conditions.some((x:{status:string})=>x.status!=='MET')))fail()
    if(met.length>1?v.state!=='AMBIGUOUS':met.length===1?v.state!==met[0].code:!['INSUFFICIENT_DATA','AMBIGUOUS'].includes(String(v.state)))fail()
  }
  const e=v.etf
  if(!object(e)||e.calendarVersion!=='nyse-published-2026-2028-v1'||e.coverageId!=='FARSIDE_US_SPOT_BTC_DAILY_TOTAL_V1'
    ||(e.expectedThrough!==null&&!date(e.expectedThrough))||typeof e.status!=='string'||!Array.isArray(e.windows)||e.windows.length!==4)fail()
  if(!e.windows.every((w,i)=>object(w)&&w.tradingDays===[1,3,5,20][i]&&['READY','PENDING','CALENDAR_UNSUPPORTED'].includes(String(w.status))
    &&(w.from===null||date(w.from))&&(w.through===null||date(w.through))&&number(w.netUsd)&&strings(w.entryIds)&&strings(w.missingDates)
    &&(w.status==='READY'?(finite(w.netUsd)&&w.missingDates.length===0&&w.entryIds.length===w.tradingDays):w.netUsd===null)))fail()
  parseEtfEntries(e.entries)
  return v as unknown as FlowAssessment
}
export function parseFlowReport(v:unknown):FlowReport {
  if(!object(v)||!Array.isArray(v.history)||v.history.length>48||typeof v.collectorStatus!=='string'||!optionalTime(v.lastRecordedAt))fail()
  parseFlowAssessment(v.current)
  if(!v.history.every(h=>object(h)&&id(h.id)&&time(h.assessedAt)&&optionalTime(h.candleThrough)&&['HOURLY_PREVIEW','CLOSED_4H'].includes(String(h.phase))
    &&['market-flow-p0a-v1','market-flow-v2.0'].includes(String(h.ruleVersion))&&typeof h.state==='string'&&typeof h.priceStructure==='string'&&hash(h.inputHash)))fail()
  if(v.streams!==undefined&&(!Array.isArray(v.streams)||v.streams.length!==5||!v.streams.every(s=>object(s)&&typeof s.stream==='string'&&typeof s.state==='string'&&optionalTime(s.connectedAt)&&optionalTime(s.lastMessageAt)&&finite(s.duplicates)&&finite(s.invalidMessages)&&typeof s.source==='string')))fail()
  if(v.alerts!==undefined&&(!Array.isArray(v.alerts)||v.alerts.length>100||!v.alerts.every(a=>object(a)&&id(a.id)&&id(a.assessmentId)&&typeof a.code==='string'&&['INFO','WARNING','URGENT','DATA'].includes(String(a.severity))&&time(a.createdAt)&&typeof a.message==='string')))fail()
  return v as unknown as FlowReport
}
export const flowNumber=(v:number|null|undefined,unit='')=>v==null||!Number.isFinite(v)?'—':new Intl.NumberFormat('ko-KR',{minimumFractionDigits:2,maximumFractionDigits:unit==='%'?4:2}).format(v)+(unit?' '+unit:'')
export const flowTime=(v:string|null|undefined)=>!v||!Number.isFinite(Date.parse(v))?'미확인':new Intl.DateTimeFormat('ko-KR',{timeZone:'Asia/Seoul',year:'numeric',month:'2-digit',day:'2-digit',hour:'2-digit',minute:'2-digit',hour12:false}).format(new Date(v))+' KST'
export const flowLabel=(s:string)=>s==='LOW'?'관측 범위 내 낮음':s==='SUFFICIENT'?'표시 근거 확보됨':({UP:'상승 조건 우세',DOWN:'하락 조건 우세',SIDEWAYS:'횡보·방향 혼재',MIXED:'여러 조건 동반·상충',UNKNOWN:'판단 보류',INSUFFICIENT_DATA:'국면 판단 보류',LIMITED:'일부 자료 확인',INSUFFICIENT:'자료 부족',READY:'확인됨',HELD:'검증·신선도 확인 필요',MISSING:'관측 대기',NOT_INTEGRATED:'아직 미연결',PENDING:'집계 대기',PARTIAL:'부분 집계',REPORTED:'보고 완료',REVISED:'수정 보고',NON_TRADING_DAY:'휴장일',CALENDAR_UNSUPPORTED:'달력 범위 밖',MET:'조건 확인',NOT_MET:'조건 미충족',HOURLY_PREVIEW:'시간별 예비 기록',CLOSED_4H:'4시간 마감 평가',DISABLED:'기록 비활성화',WAITING:'첫 기록 대기',STORAGE_OR_INPUT_ERROR:'평가 기록 오류',AMBIGUOUS:'조건 혼재·뚜렷한 국면 없음',SPOT_SUPPORTED_RALLY:'현물 동반 상승',POST_BREAKOUT_CONSOLIDATION:'돌파 후 가격 소화',HEALTHY_PULLBACK_CANDIDATE:'건강한 조정 후보',LEVERAGE_BUILDUP_RISK:'레버리지 확대 위험',SHORT_COVERING_CANDIDATE:'숏커버링 후보',LEVERAGE_FLUSH:'레버리지 청산',DISTRIBUTION_RISK:'분배 위험',SPOT_SUPPORTED:'현물 수요 동반',LEVERAGE_EXPANSION:'레버리지 확대',SHORT_COVERING:'숏커버링 동반',INCREASING:'공급 압력 증가',COLLECTING:'비교 구간 수집 중',COLLECTING_90D:'90일 분포 수집 중',GAP:'수집 공백 · 판단 제외',NO_TRADES:'정상 연결 · 체결 없음',CONNECTED:'실시간 수집 중',CONNECTING:'연결 중',SUBSCRIBING:'구독 확인 중',RECONNECTING:'재연결 중',STALE:'수신 지연',CONNECTION_GAP:'연결 공백 · 재시도',INVALID_PAYLOAD:'원천 형식 확인 중',STORAGE_ERROR:'저장 오류',STOPPED:'수집 중단',NOT_MATURED:'관측 기간 경과 대기'} as Record<string,string>)[s]??s
export function evidenceHelp(e:FlowEvidence){return [{title:'의미와 계산',body:e.detail},{title:'관측 구간',body:`${flowTime(e.windowStart)} → ${flowTime(e.windowEnd)}\n시스템 수신·이용 가능: ${flowTime(e.availableAt)}`},{title:'출처·집계 기준',body:`${e.source||'미연결'}\n${e.basis}\n${e.usable?'현재 관측에 사용':'판단에서 제외 · 값이 있더라도 정상 근거가 아니에요.'}`} ]}
