<script setup lang="ts">
import { computed, onUnmounted, reactive, ref, watch } from 'vue'
import HelpHint from './HelpHint.vue'
import AssistantLauncher from './AssistantLauncher.vue'
import FlowExternalPanel from './FlowExternalPanel.vue'
import { useWorkspaceFeed } from '../researchWorkspace'
import { parseFlowReport, parseFlowAssessment, parseEtfEntries, flowLabel, flowNumber, flowTime, evidenceHelp, type FlowAssessment, type FlowReport, type FlowHistory, type EtfEntry } from '../marketFlow'
const props=defineProps<{ isAdmin:boolean; initialReport?:FlowReport }>()
const emit=defineEmits<{expired:[]}>()
const { data,loading,error,load,explanationContextId }=useWorkspaceFeed('/api/v1/market/btc/assessment',parseFlowReport,()=>emit('expired'))
const report=computed(()=>data.value??props.initialReport??null)
const current=computed(()=>report.value?.current)
const windowHours=ref(4)
const tapeEvidence=computed(()=>current.value?.evidence.filter(e=>/^(BINANCE_SPOT|BINANCE_FUTURES|BYBIT_SPOT|BYBIT_FUTURES|BYBIT_LIQUIDATION)_\d+H$/.test(e.id)&&e.id.endsWith(`_${windowHours.value}H`))??[])
const coreEvidence=computed(()=>current.value?.evidence.filter(e=>/^PRICE_|_OI$|_SETTLED$|_QUOTE$|^ETF_/.test(e.id))??[])
const featureEvidence=computed(()=>current.value?.evidence.filter(e=>!/^PRICE_|_OI$|_SETTLED$|_QUOTE$|^ETF_/.test(e.id)&&!/^(BINANCE_SPOT|BINANCE_FUTURES|BYBIT_SPOT|BYBIT_FUTURES|BYBIT_LIQUIDATION)_\d+H$/.test(e.id))??[])
const outcomeText=ref('')
const outcomeHistory=ref<FlowHistory[]>([]),outcomePage=ref(0),outcomeNext=ref(false),outcomeLoading=ref(false)
async function loadOutcomeHistory(page=0){
  if(outcomeLoading.value)return;const seq=++detailRequest;detailAbort?.abort();const controller=new AbortController();detailAbort=controller;outcomeLoading.value=true;outcomeText.value='';const timer=setTimeout(()=>controller.abort(),15000)
  try{const response=await checked(await fetch(`/api/v1/market/btc/assessment-history?page=${page}`,{cache:'no-store',signal:controller.signal}));const body=await response.json()
    if(body.page!==page||typeof body.hasNext!=='boolean'||!Array.isArray(body.rows)||body.rows.length>24||!body.rows.every((h:FlowHistory)=>h&&typeof h.id==='string'&&/^[a-f0-9-]{36}$/.test(h.id)&&h.phase==='CLOSED_4H'&&Number.isFinite(Date.parse(h.assessedAt))&&typeof h.state==='string'))throw new Error('마감 평가 목록을 확인하지 못했어요.')
    if(!disposed&&seq===detailRequest){outcomeHistory.value=body.rows;outcomePage.value=page;outcomeNext.value=body.hasNext}
  }catch(e){if(!disposed&&seq===detailRequest)outcomeText.value=e instanceof Error?e.message:'기록 조회 실패'}finally{clearTimeout(timer);if(!disposed)outcomeLoading.value=false}
}
async function outcomes(id:string){
  const seq=++detailRequest;detailAbort?.abort();const controller=new AbortController();detailAbort=controller;outcomeText.value='관측 결과 확인 중…';const timeout=setTimeout(()=>controller.abort(),15000)
  try{const response=await checked(await fetch(`/api/v1/market/btc/assessment-history/${encodeURIComponent(id)}/outcomes`,{cache:'no-store',signal:controller.signal}));const body=await response.json();if(!Array.isArray(body.outcomes)||typeof body.interpretation!=='string')throw new Error('성과 관측 응답을 확인하지 못했어요.')
    if(!disposed&&seq===detailRequest)outcomeText.value=body.outcomes.map((o:{days:number;status:string;returnPercent:number|null;maePercent:number|null;mfePercent:number|null;dailyDcaPercent:number|null})=>`${o.days}일 · ${flowLabel(o.status)} · 종가 ${flowNumber(o.returnPercent,'%')} / 최대 하락 ${flowNumber(o.maePercent,'%')} / 최대 상승 ${flowNumber(o.mfePercent,'%')} / 일별 분할매수 ${flowNumber(o.dailyDcaPercent,'%')}`).join('\n')+'\n\n'+body.interpretation
  }catch(e){if(!disposed&&seq===detailRequest)outcomeText.value=e instanceof Error?e.message:'관측 조회 실패'}finally{clearTimeout(timeout)}
}
const dialog=ref<HTMLDialogElement|null>(null), saved=ref<FlowAssessment|null>(null), detailLoading=ref(false), detailError=ref('')
const revisions=ref<EtfEntry[]>([]), revisionDate=ref(''), notice=ref(''), saving=ref(false)
const form=reactive({tradeDate:'',status:'PENDING',netUsd:'',completeCoverage:false,publishedAt:'',note:''})
let disposed=false, detailRequest=0, detailAbort:AbortController|undefined, writeAbort:AbortController|undefined
const expectedRevision=computed(()=>Math.max(current.value?.etf.entries.find(e=>e.tradeDate===form.tradeDate)?.revision??0,
  revisionDate.value===form.tradeDate?revisions.value[0]?.revision??0:0))
watch(()=>form.status,status=>{if(!['REPORTED','REVISED'].includes(status))form.completeCoverage=false})
function openDialog(){if(dialog.value&&!dialog.value.open)dialog.value.showModal()}
async function checked(response:Response){
  if(response.status===401){emit('expired');throw new Error('로그인이 만료됐어요.')}
  if(response.status===409)throw new Error('ETF 자료가 다른 요청에서 변경됐어요. 목록을 다시 확인한 뒤 저장해 주세요.')
  if(response.status===403)throw new Error('관리자 권한 또는 보안 토큰을 확인해 주세요.')
  if(!response.ok){let text='요청을 완료하지 못했어요.';try{const body=await response.json();if(typeof body.message==='string')text=body.message.slice(0,250)}catch{}throw new Error(text)}
  return response
}
async function history(id:string){
  const seq=++detailRequest;detailAbort?.abort();detailAbort=new AbortController();saved.value=null;detailError.value='';detailLoading.value=true;openDialog()
  const controller=detailAbort;const timeout=setTimeout(()=>controller.abort(),15000)
  try{const response=await checked(await fetch(`/api/v1/market/btc/assessment-history/${encodeURIComponent(id)}`,{signal:detailAbort.signal,cache:'no-store'}))
    const body=await response.json();if(!disposed&&seq===detailRequest)saved.value=parseFlowAssessment(body.assessment)
  }catch(e){if(!disposed&&seq===detailRequest)detailError.value=e instanceof Error?e.message:'기록 조회 실패'}
  finally{clearTimeout(timeout);if(!disposed&&seq===detailRequest)detailLoading.value=false}
}
function closeDialog(){++detailRequest;detailAbort?.abort();dialog.value?.close();saved.value=null;detailLoading.value=false}
async function showRevisions(date:string){
  const seq=++detailRequest;detailAbort?.abort();detailAbort=new AbortController();revisionDate.value=date;revisions.value=[];notice.value='';
  const controller=detailAbort;const timeout=setTimeout(()=>controller.abort(),15000)
  try{const response=await checked(await fetch(`/api/v1/market/btc/etf-revisions/${date}`,{signal:detailAbort.signal,cache:'no-store'}));const list=parseEtfEntries(await response.json());if(!disposed&&seq===detailRequest)revisions.value=list}
  catch(e){if(!disposed&&seq===detailRequest)notice.value=e instanceof Error?e.message:'수정 이력 조회 실패'}finally{clearTimeout(timeout)}
}
async function submitEtf(){
  if(saving.value||!props.isAdmin)return
  saving.value=true;notice.value='';writeAbort=new AbortController();const timeout=setTimeout(()=>writeAbort?.abort(),15000)
  try{
    const pending=['PENDING','NON_TRADING_DAY'].includes(form.status)
    if(!pending&&(form.netUsd.trim()===''||!Number.isFinite(Number(form.netUsd))))throw new Error('USD 금액을 확인해 주세요. 미집계는 상태를 집계 대기로 선택해 주세요.')
    const token=await (await checked(await fetch('/api/v1/auth/csrf',{cache:'no-store',signal:writeAbort.signal}))).json()
    if(disposed)return
    if(typeof token.headerName!=='string'||typeof token.token!=='string')throw new Error('보안 토큰을 확인하지 못했어요.')
    await checked(await fetch('/api/v1/admin/market/btc/etf',{method:'POST',signal:writeAbort.signal,headers:{'Content-Type':'application/json',[token.headerName]:token.token},
      body:JSON.stringify({tradeDate:form.tradeDate,status:form.status,netUsd:pending?null:Number(form.netUsd),completeCoverage:pending?false:form.completeCoverage,
        publishedAt:form.publishedAt?new Date(form.publishedAt+':00+09:00').toISOString():null,sourceUrl:'https://farside.co.uk/btc/',note:form.note,expectedRevision:expectedRevision.value})}))
    if(!disposed){notice.value='새 자료 버전을 저장했어요. 과거 평가 기록은 변경하지 않았어요.';await load();await showRevisions(form.tradeDate);notice.value='새 자료 버전을 저장했어요. 과거 평가 기록은 변경하지 않았어요.'}
  }catch(e){if(!disposed){notice.value=e instanceof Error&&e.name!=='AbortError'?e.message:'저장 결과를 확인하지 못했어요. 재입력 전에 수정 이력을 확인해 주세요.';await load()}}
  finally{clearTimeout(timeout);if(!disposed)saving.value=false}
}
onUnmounted(()=>{disposed=true;++detailRequest;detailAbort?.abort();writeAbort?.abort()})
</script>

<template>
  <section class="flow-panel" aria-label="시장 국면·수급 추적">
    <header><div><p class="eyebrow">BTC · 수급 조건 연구 v2 · 기존 점수와 독립</p><h2>시장 국면·수급 추적</h2><p>가격의 방향과 움직임의 배경을 구분해서 봐요. 현재 확인한 사실과 미확인 조건을 함께 남깁니다.</p></div><button type="button" :disabled="loading" @click="load">{{loading?'확인 중…':'최신 자료 확인'}}</button></header>
    <AssistantLauncher :context-id="explanationContextId" scope-key="market-flow:BTC" initial-question="현재 국면의 근거와 반증, 아직 부족한 자료는 무엇이야?"/>
    <p v-if="error" class="warning" role="alert">{{error}}</p><p v-if="!current&&!error" role="status">관측 자료를 확인하고 있어요…</p>
    <template v-if="current">
      <div class="flow-summary">
        <article><HelpHint label="현재 국면" text="7개 국면의 조건표를 각각 계산해요. 조건 확인은 승률이 아니며 여러 조건이 함께 확인되면 혼재로 표시해요. 필수 자료 부재를 중립이나 안전으로 바꾸지 않아요." :small-text="true"/><strong>{{flowLabel(current.state)}}</strong><small>가격 구조: {{flowLabel(current.priceStructure)}}</small></article>
        <article><HelpHint label="현물·파생 동력" text="OI는 열린 계약 수량이고 CVD는 공격적인 매수·매도 체결 흐름이에요. OI 감소만으로 숏커버링을 확정하지 않으며 실제 숏 청산과 같은 거래소의 OI를 대조해요." :small-text="true"/><strong>{{flowLabel(current.flowDriver)}}</strong><small>거래소별 수급·청산 조건 확인</small></article>
        <article><HelpHint label="공급 압력" text="현물 매도 지속·ETF 흐름·검증된 온체인 공급 자료로 확인할 축이에요. 거래소 입금은 매도 완료가 아니고 대형 체결은 고래의 신원이 아니에요. 자료가 없으면 낮음으로 표시하지 않아요." :small-text="true"/><strong>{{flowLabel(current.supplyPressure)}}</strong><small>고래 축적·분배를 단정하지 않음</small></article>
        <article><HelpHint label="자료 상태" :text="`총 ${current.totalEvidence}개 표시 근거 중 품질 검사를 통과한 관측 ${current.usableEvidence}개예요. 기간별 수급과 특징은 서로 연관돼 있으므로 독립 표본 수·정확도·확률이 아니에요. 모든 국면 조건이 충족됐다는 뜻도 아니에요.`" :small-text="true"/><strong>{{current.usableEvidence}} / {{current.totalEvidence}}개 확인</strong><small>{{flowLabel(current.quality)}} · 정확도 아님</small></article>
      </div>
      <p class="stamp">평가 {{flowTime(current.asOf)}} · 4시간 마감 기준 {{flowTime(current.candleThrough)}}</p>
      <p class="warning">검증 전 연구용이에요. 수집 시작 후 1h·4h·24h·72h 구간이 차례로 채워지며, 연결 공백은 0으로 바꾸지 않아요. 90일 분포·ETF·외부 자료가 부족한 조건은 계속 보류됩니다.</p>
      <details open><summary>현물·선물 체결과 청산 <span>기간별 완전한 1분 집계만 계산</span></summary><nav class="window-tabs" aria-label="수급 비교 구간"><button v-for="h in [1,4,24,72]" :key="h" type="button" :aria-pressed="windowHours===h" @click="windowHours=h">{{h===72?'3일':h+'시간'}}</button></nav><div class="evidence-grid"><article v-for="e in tapeEvidence" :key="e.id"><HelpHint :label="e.label" text="" :sections="evidenceHelp(e)" :small-text="true"/><strong>{{flowNumber(e.value,e.unit)}}</strong><small>{{flowLabel(e.status)}}</small><small>{{e.detail.split('. ')[0]}}</small></article></div><ul><li v-for="s in report?.streams??[]" :key="s.stream">{{s.stream}} · {{flowLabel(s.state)}} <small>최근 수신 {{flowTime(s.lastMessageAt)}} · 중복 제외 {{s.duplicates}}건 · 형식 오류 {{s.invalidMessages}}건</small></li></ul></details>
      <details><summary>현재 관측과 근거 <span>{{current.evidence.filter(e=>e.usable).length}}개 확인</span></summary>
        <div class="evidence-grid"><article v-for="e in coreEvidence" :key="e.id" :class="{muted:!e.usable}"><div class="evidence-heading"><HelpHint :label="e.label" text="" :sections="evidenceHelp(e)" :small-text="true"/><small :class="e.usable?'ready':'pending'">{{flowLabel(e.status)}}</small></div><strong>{{flowNumber(e.value,e.unit)}}</strong><small v-if="e.changePercent!==null">1시간 수량 변화 {{flowNumber(e.changePercent,'%')}}</small><small v-if="!e.usable&&e.value!==null" class="pending">참고 원값 · 판단 제외</small><small>{{e.windowEnd?flowTime(e.windowEnd):'관측 시각 미확보'}}</small></article></div>
      </details>
      <details><summary>동일 구간 특징·90일 분포·외부 참고</summary><div class="evidence-grid"><article v-for="e in featureEvidence" :key="e.id"><HelpHint :label="e.label" text="" :sections="evidenceHelp(e)" :small-text="true"/><strong>{{e.unit==='boolean'?(e.value===null?'—':e.value===1?'조건 확인':'조건 미충족'):flowNumber(e.value,e.unit)}}</strong><small>{{flowLabel(e.status)}}</small></article></div></details>
      <details><summary>4시간 확인 알림 <span>{{report?.alerts?.length??0}}건 · 앱 내 기록</span></summary><p>두 회 연속 마감 확인·6시간 중복 억제. 자료 회복은 위험 해소가 아니에요. 외부 휴대폰 푸시는 아직 연결하지 않았어요.</p><p v-if="!report?.alerts?.length">아직 발행된 알림이 없어요.</p><article v-for="a in report?.alerts??[]" :key="a.id"><button type="button" @click="history(a.assessmentId)">{{flowTime(a.createdAt)}} · {{a.severity}} · 당시 근거</button><p>{{a.message}}</p></article></details>
      <FlowExternalPanel :is-admin="isAdmin" @expired="emit('expired')" @saved="load"/>
      <details><summary>국면별 조건·반증 <span>왜 판단을 보류하나요?</span></summary><div class="candidate-grid"><article v-for="c in current.candidates" :key="c.code"><h3>{{c.label}} <small>{{flowLabel(c.status)}}</small></h3><ul><li v-for="(condition,i) in c.conditions" :key="i"><HelpHint :label="condition.label" :text="condition.detail" :small-text="true"/> <span :class="condition.status==='MET'?'ready':'pending'">{{flowLabel(condition.status)}}</span></li></ul><p>{{c.counterEvidence}}</p></article></div></details>
      <details><summary>미국 현물 BTC ETF 흐름 <span>관리자 확인 자료 · USD</span></summary>
        <p>최근 마감 미국 거래일: {{current.etf.expectedThrough??'달력 범위 확인 필요'}}. 미집계·부분 집계는 0이 아니에요. 아래 합계는 같은 출처·전체 상품 집계가 연속해서 확인될 때만 보여요.</p>
        <div class="etf-windows"><article v-for="w in current.etf.windows" :key="w.tradingDays"><h3>{{w.tradingDays}}거래일</h3><strong>{{flowNumber(w.netUsd,'USD')}}</strong><small>{{flowLabel(w.status)}}</small><small>{{w.from}} ~ {{w.through}}</small><small v-if="w.missingDates.length">미확인 {{w.missingDates.length}}거래일</small></article></div>
        <p v-if="!current.etf.entries.length">등록된 ETF 자료가 없어요. 과제 문서의 예시 숫자를 운영 자료로 넣지 않았어요.</p>
        <ul class="etf-list"><li v-for="e in current.etf.entries" :key="e.id"><button type="button" @click="showRevisions(e.tradeDate)">{{e.tradeDate}} · {{flowLabel(e.status)}} · {{flowNumber(e.netUsd,'USD')}} · 버전 {{e.revision}} ⓘ</button></li></ul>
        <div v-if="revisionDate" class="revisions"><h3>{{revisionDate}} 수정 이력</h3><p v-if="!revisions.length">표시할 수정 이력이 없거나 조회 중이에요.</p><article v-for="e in revisions" :key="e.id"><strong>버전 {{e.revision}} · {{flowLabel(e.status)}} · {{flowNumber(e.netUsd,'USD')}}</strong><p>공개 {{flowTime(e.publishedAt)}}<br>시스템 이용 가능 {{flowTime(e.availableAt)}}</p><p>{{e.note||'최초 등록'}}</p><a :href="e.sourceUrl" target="_blank" rel="noopener noreferrer">출처 확인</a></article></div>
        <form v-if="isAdmin" class="etf-form" @submit.prevent="submitEtf"><h3>ETF 자료 확인 입력 · 관리자</h3><p><a href="https://farside.co.uk/btc/" target="_blank" rel="noopener noreferrer">Farside 원문</a>의 전체 상품 집계를 확인하고 입력해 주세요. 자동 수집이나 독립 검증 결과가 아니에요. US$m 표의 1은 1,000,000 USD입니다.</p>
          <label>미국 거래일<input v-model="form.tradeDate" type="date" min="2026-01-01" max="2028-12-31" required :disabled="saving"></label>
          <label>집계 상태<select v-model="form.status" :disabled="saving"><option value="PENDING">집계 대기 · 금액 없음</option><option value="PARTIAL">부분 집계 · 판단 제외</option><option value="REPORTED">보고 완료</option><option value="REVISED">수정 보고</option><option value="NON_TRADING_DAY">휴장일</option></select></label>
          <label>순유입 USD · 유출은 음수<input v-model="form.netUsd" type="number" step="0.01" placeholder="예: 1000000" :disabled="saving||['PENDING','NON_TRADING_DAY'].includes(form.status)"></label>
          <label>원문 공개 시각 · KST<input v-model="form.publishedAt" type="datetime-local" :required="['REPORTED','REVISED'].includes(form.status)" :disabled="saving"></label>
          <label class="wide check"><input v-model="form.completeCoverage" type="checkbox" :disabled="saving||!['REPORTED','REVISED'].includes(form.status)">모든 상품의 당일 집계가 보고됐고 이 값이 USD 순유입 합계임을 확인했어요.</label>
          <label class="wide">출처 확인 메모·변경 사유<textarea v-model="form.note" maxlength="500" :required="expectedRevision>0" :disabled="saving" rows="2"/></label>
          <p class="wide">현재 확인한 버전 {{expectedRevision}} · 새 버전으로 저장하며 이전 기록은 유지해요.</p><button type="submit" :disabled="saving||loading">{{saving?'저장 확인 중…':'확인한 자료 저장'}}</button>
        </form>
        <p v-if="notice" role="status" class="warning">{{notice}}</p>
      </details>
      <details><summary>시간별 평가 이력 <span>{{report?.history.length??0}}개 · {{flowLabel(report?.collectorStatus??'WAITING')}}</span></summary><p>매시간 예비 기록과 4시간 마감 평가를 별도로 남겨요. ‘마감 평가’는 관측 시점을 뜻하며 국면 확정이나 매매 권고가 아니에요. 중단된 시간은 소급 생성하지 않아요.</p><p v-if="!report?.history.length">첫 자동 기록을 기다리고 있어요. 서버 시작 후 약 40초부터 기록을 시도해요.</p><ol class="history"><li v-for="h in report?.history" :key="h.id"><button type="button" @click="history(h.id)"><span>{{flowTime(h.assessedAt)}} · {{flowLabel(h.phase)}}</span><strong>{{flowLabel(h.priceStructure)}} · {{flowLabel(h.state)}}</strong><small>당시 근거 보기 →</small></button></li></ol></details>
      <details @toggle="(event)=>{if((event.target as HTMLDetailsElement).open)void loadOutcomeHistory(0)}"><summary>발행 이후 7·14·30일 관측 <span>미래 기간이 지난 기록만 계산</span></summary><p>당시 평가 이후 첫 정시부터 현물 가격·최대 상승/하락·일별 분할매수를 관측해요. 거래비용 없는 단순 관측이며 검증된 전략 성과가 아니에요.</p><nav class="window-tabs" aria-label="마감 평가 과거 페이지"><button type="button" :disabled="outcomeLoading||outcomePage===0" @click="loadOutcomeHistory(outcomePage-1)">더 최근 기록</button><span>{{outcomePage+1}}페이지</span><button type="button" :disabled="outcomeLoading||!outcomeNext" @click="loadOutcomeHistory(outcomePage+1)">더 과거 기록</button></nav><p v-if="!outcomeHistory.length">{{outcomeLoading?'마감 기록 조회 중…':'아직 보존된 4시간 마감 평가가 없어요.'}}</p><ol class="history"><li v-for="h in outcomeHistory" :key="h.id"><button type="button" @click="outcomes(h.id)">{{flowTime(h.assessedAt)}} · {{flowLabel(h.state)}} · 관측 결과</button></li></ol><p class="outcomes" role="status">{{outcomeText}}</p></details>
      <details><summary>해석 한계·다음 수집 단계</summary><ul><li v-for="line in current.limitations" :key="line">{{line}}</li></ul></details>
    </template>
    <Teleport to="body"><dialog ref="dialog" class="flow-dialog" @cancel.prevent="closeDialog"><header><h2>당시 수급 평가와 근거</h2><button type="button" aria-label="수급 평가 닫기" @click="closeDialog">닫기 ×</button></header><p v-if="detailLoading">보존된 기록 조회 중…</p><p v-if="detailError" role="alert">{{detailError}}</p><template v-if="saved"><p>{{flowTime(saved.asOf)}} · {{flowLabel(saved.state)}} · {{flowLabel(saved.priceStructure)}}</p><p>이후 정정값으로 다시 계산한 결과가 아니라 당시 보존한 평가입니다.</p><article v-for="e in saved.evidence" :key="e.id"><h3>{{e.label}} · {{flowLabel(e.status)}}</h3><strong>{{flowNumber(e.value,e.unit)}}</strong><p>{{e.detail}}</p><small>관측 {{flowTime(e.windowEnd)}} · 수신 {{flowTime(e.availableAt)}}</small></article></template></dialog></Teleport>
  </section>
</template>

<style scoped>
.window-tabs{display:flex;flex-wrap:wrap;gap:8px;margin-top:15px}.window-tabs button[aria-pressed=true]{background:#326047;color:#fff}.outcomes{white-space:pre-line;font-size:13px}
.flow-panel{color:#dae9e1;line-height:1.6;font-size:15px}.flow-panel header,.flow-dialog header{display:flex;justify-content:space-between;align-items:center;gap:16px}.flow-panel h2,.flow-dialog h2{margin:0;font-size:26px}.flow-panel p{margin:8px 0 16px;color:#b6cdbf}.eyebrow{font-size:13px;color:#8ae4b7!important;margin:0!important}.flow-panel button,.flow-dialog button{background:#12271d;color:#a0f6c7;border:1px solid #456353;border-radius:8px;padding:9px 13px;font:inherit;cursor:pointer}.flow-panel button:disabled{opacity:.55;cursor:wait}.flow-panel button:focus-visible,.flow-panel summary:focus-visible{outline:2px solid #a0f6c7;outline-offset:3px}.flow-summary,.etf-windows{display:grid;grid-template-columns:repeat(4,minmax(0,1fr));gap:12px;margin-top:18px}.flow-summary article,.etf-windows article,.evidence-grid article,.candidate-grid article{min-width:0;padding:16px;border:1px solid #304d3e;border-radius:12px;background:#0d2118}.flow-summary strong{display:block;font-size:21px;color:#edf8f1;margin:10px 0 5px}.flow-panel small{display:block;font-size:12px;color:#a7c2b2;overflow-wrap:anywhere}.stamp{font-size:12px}.flow-panel .warning{background:#29281a;color:#e7c984;border-left:3px solid #b29752;padding:11px 14px;font-size:13px}.flow-panel details{margin-top:14px;border:1px solid #304d3e;border-radius:10px;padding:14px 16px}.flow-panel summary{color:#92efbc;font-weight:600;cursor:pointer}.flow-panel summary span{font-size:12px;color:#b4cabc;margin-left:12px}.evidence-grid{display:grid;grid-template-columns:repeat(3,minmax(0,1fr));gap:10px;margin-top:15px}.evidence-heading{display:flex;justify-content:space-between;gap:10px;align-items:start;margin-bottom:8px}.evidence-grid strong,.etf-windows strong{display:block;font-size:20px;color:#e3f3e9;overflow-wrap:anywhere}.evidence-grid article.muted{background:#0b1b14}.flow-panel .ready{color:#8fe9b5}.flow-panel .pending{color:#dbbd7f}.candidate-grid{display:grid;grid-template-columns:repeat(2,minmax(0,1fr));gap:10px;margin-top:14px}.flow-panel h3{margin:0 0 8px;font-size:16px}.flow-panel ul{padding-left:21px;margin-bottom:8px}.candidate-grid li,.candidate-grid p{font-size:13px}.candidate-grid li span{font-size:12px}.etf-list{list-style:none;padding:0!important}.etf-list button{width:100%;text-align:left;margin-bottom:5px}.revisions article{border-bottom:1px solid #304d3e;padding:12px 0;font-size:13px}.flow-panel a{color:#99e7ba}.etf-form{display:grid;grid-template-columns:repeat(2,minmax(0,1fr));gap:12px;border-top:1px solid #304d3e;margin-top:20px;padding-top:18px}.etf-form h3,.etf-form>p,.etf-form .wide{grid-column:1/-1}.etf-form label{font-size:13px;display:grid;gap:5px}.etf-form input,.etf-form select,.etf-form textarea{width:100%;box-sizing:border-box;background:#0a1b12;color:#e3f3e9;border:1px solid #4b6858;padding:10px;border-radius:6px;font:inherit;min-width:0;color-scheme:dark}.etf-form .check{display:flex;align-items:center}.etf-form .check input{width:18px;height:18px;flex:none}.history{padding-left:23px}.history li{padding:6px 0}.history button{text-align:left;width:100%;font-size:13px}.history strong{display:block;color:#e3f3e9}.flow-dialog{width:min(720px,calc(100vw - 28px));max-height:85dvh;box-sizing:border-box;overflow:auto;background:#10241a;color:#e1ede5;border:1px solid #527361;border-radius:14px;padding:22px;font-size:13px;line-height:1.6}.flow-dialog::backdrop{background:#0009}.flow-dialog h2{font-size:20px}.flow-dialog article{border-top:1px solid #365240;padding-top:12px;margin-top:14px}.flow-dialog h3{font-size:14px}.flow-dialog small{font-size:12px;color:#abc8b8}.flow-dialog p{overflow-wrap:anywhere}.flow-panel :deep(.help-hint-trigger){font-size:14px}
@media(max-width:1000px){.flow-summary,.etf-windows,.evidence-grid{grid-template-columns:repeat(2,minmax(0,1fr))}}@media(max-width:600px){.flow-panel header{align-items:start}.flow-panel header h2{font-size:22px}.flow-panel header button{font-size:12px;flex:none;padding:8px}.flow-summary,.etf-windows{gap:8px}.flow-summary article,.etf-windows article{padding:11px}.flow-summary strong{font-size:18px}.evidence-grid,.candidate-grid,.etf-form{grid-template-columns:minmax(0,1fr)}.flow-panel details{padding:12px}.flow-panel summary span{display:block;margin-left:15px}.flow-dialog{padding:15px}}
</style>
