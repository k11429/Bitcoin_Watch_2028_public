<script setup lang="ts">
import { computed, onUnmounted, reactive, ref } from 'vue'
import { flowNumber, flowTime } from '../marketFlow'
const props=defineProps<{isAdmin:boolean}>(),emit=defineEmits<{expired:[];saved:[]}>()
type Entry={id:string;revision:number;availableAt:string;input:{metric:string;value:number;observationAt:string;publishedAt:string;provider:string;definitionVersion:string;labelVersion:string;sourceUrl:string;note:string}}
const entries=ref<Entry[]>([]),notice=ref(''),busy=ref(false),loaded=ref(false)
const metrics=[['WHALE_BALANCE','엔티티 보정 고래 잔고','BTC'],['EXCHANGE_NETFLOW','거래소 순유입','BTC/day'],['LTH_REALIZED_PROFIT','장기보유자 실현이익','USD/day'],['STH_SOPR','단기보유자 SOPR','ratio'],['STH_REALIZED_PRICE','단기보유자 실현가격','USD'],['INSTITUTION_HOLDINGS','기관 공시 보유량','BTC'],['BTC_KRW','국내 BTC 가격','KRW'],['BTC_USDT','해외 BTC 가격','USDT'],['USD_KRW','달러·원 환율','KRW/USD'],['USDT_USD','USDT·달러 환율','USD/USDT']]
const form=reactive({metric:'WHALE_BALANCE',value:'',observationAt:'',publishedAt:'',provider:'',sourceUrl:'',definitionVersion:'',labelVersion:'',entityAdjusted:false,authorizedUse:false,note:''})
const unit=computed(()=>metrics.find(m=>m[0]===form.metric)?.[2])
let disposed=false,controller:AbortController|undefined
async function checked(response:Response){if(response.status===401){emit('expired');throw new Error('로그인이 만료됐어요.')}if(response.status===409)throw new Error('자료가 변경됐어요. 목록을 새로 읽고 다시 입력해 주세요.');if(!response.ok)throw new Error(response.status===403?'관리자 권한과 보안 토큰을 확인해 주세요.':'입력 값·출처·시각 또는 서버 연결을 확인해 주세요.');return response}
function parse(v:unknown):Entry[]{if(!Array.isArray(v)||v.length>500||!v.every(e=>e&&typeof e.id==='string'&&Number.isInteger(e.revision)&&typeof e.availableAt==='string'&&e.input&&metrics.some(m=>m[0]===e.input.metric)&&typeof e.input.value==='number'&&Number.isFinite(e.input.value)&&['observationAt','publishedAt','provider','definitionVersion','labelVersion','sourceUrl','note'].every(k=>typeof e.input[k]==='string')))throw new Error('외부 자료 응답을 확인하지 못했어요.');return v}
async function load(){if(busy.value)return;busy.value=true;notice.value='';const c=new AbortController();controller=c;const timer=setTimeout(()=>c.abort(),15000);try{const r=await checked(await fetch('/api/v1/market/btc/external-evidence',{cache:'no-store',signal:c.signal}));const rows=parse(await r.json());if(!disposed){entries.value=rows;loaded.value=true}}catch(e){if(!disposed)notice.value=e instanceof Error?e.message:'조회 실패'}finally{clearTimeout(timer);if(!disposed)busy.value=false}}
async function submit(){
 if(busy.value||!props.isAdmin)return;busy.value=true;notice.value='';const c=new AbortController();controller=c;const timer=setTimeout(()=>c.abort(),15000)
 try{const observationAt=new Date(form.observationAt+':00+09:00').toISOString(),publishedAt=new Date(form.publishedAt+':00+09:00').toISOString()
   if(!form.value.trim()||!Number.isFinite(Number(form.value)))throw new Error('관측 값을 확인해 주세요.')
   const expectedRevision=Math.max(0,...entries.value.filter(e=>e.input.metric===form.metric&&Date.parse(e.input.observationAt)===Date.parse(observationAt)).map(e=>e.revision))
   const t=await (await checked(await fetch('/api/v1/auth/csrf',{cache:'no-store',signal:c.signal}))).json()
   if(typeof t.token!=='string'||typeof t.headerName!=='string')throw new Error('보안 토큰을 확인하지 못했어요.')
   await checked(await fetch('/api/v1/admin/market/btc/external-evidence',{method:'POST',signal:c.signal,headers:{'Content-Type':'application/json',[t.headerName]:t.token},body:JSON.stringify({...form,value:Number(form.value),observationAt,publishedAt,expectedRevision})}))
   if(!disposed){notice.value='새 버전으로 저장했어요. 원문 정확성을 앱이 독립 검증한 것은 아니에요.';emit('saved');loaded.value=false}
 }catch(e){if(!disposed)notice.value=e instanceof Error?e.message:'저장 실패'}finally{clearTimeout(timer);if(!disposed)busy.value=false}
}
onUnmounted(()=>{disposed=true;controller?.abort()})
</script>
<template>
 <details class="external-panel" @toggle="(event)=>{if((event.target as HTMLDetailsElement).open&&!loaded)void load()}"><summary>온체인·기관·환율 자료 <span>허가된 출처 확인 입력</span></summary>
  <p>제공자 API 계약은 연결하지 않았어요. 확인한 원문만 입력하며 이전 기록을 지우지 않아요. 다른 제공자·정의·엔티티 라벨은 한 시계열로 합치지 않아요. 기관 공시는 보유 현황이지 매수한 시점의 증거가 아니에요.</p>
  <button type="button" :disabled="busy" @click="load">{{busy?'처리 중…':'자료 목록 확인'}}</button><p role="status">{{notice}}</p>
  <form v-if="isAdmin" @submit.prevent="submit">
   <label>지표<select v-model="form.metric" :disabled="busy"><option v-for="m in metrics" :key="m[0]" :value="m[0]">{{m[1]}}</option></select></label>
   <label>관측 값 · {{unit}}<input v-model="form.value" type="number" step="any" required :disabled="busy"></label>
   <label>관측 시각 · KST<input v-model="form.observationAt" type="datetime-local" required :disabled="busy"></label>
   <label>원문 공개 시각 · KST<input v-model="form.publishedAt" type="datetime-local" required :disabled="busy"></label>
   <label>제공자·기관<input v-model="form.provider" maxlength="80" minlength="2" required :disabled="busy"></label>
   <label>정의 버전<input v-model="form.definitionVersion" maxlength="120" minlength="2" required placeholder="예: provider-metric-v1" :disabled="busy"></label>
   <label>엔티티 라벨 버전<input v-model="form.labelVersion" maxlength="120" required placeholder="비해당이면 N/A" :disabled="busy"></label>
   <label>원문 주소 · HTTPS<input v-model="form.sourceUrl" type="url" maxlength="500" required :disabled="busy"></label>
   <label class="wide check"><input v-model="form.entityAdjusted" type="checkbox" :disabled="busy">원문이 엔티티 내부 이동을 보정한 지표임을 확인했어요. 공급 압력 계산에 필요해요.</label>
   <label class="wide check"><input v-model="form.authorizedUse" type="checkbox" required :disabled="busy">이 자료를 저장·사용할 권한이 있고 원문의 단위·시각·정의를 확인했어요.</label>
   <label class="wide">확인 메모·변경 사유<textarea v-model="form.note" required minlength="2" maxlength="500" rows="2" :disabled="busy"/></label>
   <button type="submit" :disabled="busy">확인한 자료 저장</button>
  </form>
  <p v-if="loaded&&!entries.length">등록된 자료가 없어요. 수집되지 않은 온체인·고래 자료는 미확인으로 유지합니다.</p>
  <ol><li v-for="e in entries.slice(0,30)" :key="e.id"><strong>{{metrics.find(m=>m[0]===e.input.metric)?.[1]}} · {{flowNumber(e.input.value)}} · 버전 {{e.revision}}</strong><p>{{e.input.provider}} · 관측 {{flowTime(e.input.observationAt)}} · 이용 가능 {{flowTime(e.availableAt)}}<br>{{e.input.sourceUrl}}<br>{{e.input.note}}</p></li></ol>
 </details>
</template>
<style scoped>
.external-panel{font-size:14px;line-height:1.6}.external-panel p{color:#b6cdbf}form{display:grid;grid-template-columns:repeat(2,minmax(0,1fr));gap:12px;margin-top:18px}label{display:grid;gap:5px;font-size:13px}.wide{grid-column:1/-1}input,select,textarea{box-sizing:border-box;width:100%;min-width:0;background:#0a1b12;color:#e3f3e9;border:1px solid #4b6858;padding:10px;border-radius:6px;font:inherit;color-scheme:dark}.check{display:flex;align-items:center}.check input{width:18px;height:18px;flex:none}button{background:#12271d;color:#a0f6c7;border:1px solid #456353;border-radius:8px;padding:9px 13px;font:inherit;cursor:pointer}button:disabled{opacity:.5}li p{overflow-wrap:anywhere;font-size:12px}@media(max-width:600px){form{grid-template-columns:1fr}}
</style>
