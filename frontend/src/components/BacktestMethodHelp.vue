<script setup lang="ts">
import {onBeforeUnmount,ref,useId} from 'vue'
withDefaults(defineProps<{rangeAvailable?:boolean}>(),{rangeAvailable:true})

const dialog=ref<HTMLDialogElement|null>(null)
const titleId=useId(),descriptionId=useId(),dialogId=useId()
let opener:HTMLElement|null=null
function open(event:MouseEvent){
 opener=event.currentTarget instanceof HTMLElement?event.currentTarget:null
 dialog.value?.showModal()
}
function close(){dialog.value?.close()}
function restoreFocus(){if(opener?.isConnected)opener.focus()}
function backdrop(event:MouseEvent){
 const element=dialog.value
 if(!element||event.target!==element)return
 const rect=element.getBoundingClientRect()
 if(event.clientX<rect.left||event.clientX>rect.right||event.clientY<rect.top||event.clientY>rect.bottom)close()
}
onBeforeUnmount(()=>{opener=null;close()})
defineExpose({open})
</script>

<template>
 <button class="backtest-help-trigger" type="button" aria-haspopup="dialog" :aria-controls="dialogId" @click="open"><span aria-hidden="true">ⓘ</span> 비교 방식·표 읽는 법</button>
 <dialog :id="dialogId" ref="dialog" class="backtest-method-dialog" :aria-labelledby="titleId" :aria-describedby="descriptionId" @cancel.prevent="close" @close="restoreFocus" @click="backdrop">
  <header class="method-help-heading">
   <div><span class="eyebrow">백테스트 이해하기</span><h2 :id="titleId">{{rangeAvailable?'네':'세'}} 방식은 어떻게 다른가요?</h2></div>
   <button type="button" autofocus aria-label="비교 방식 설명 닫기" @click="close">닫기 <span aria-hidden="true">×</span></button>
  </header>
  <div class="method-help-body">
   <p :id="descriptionId" class="method-help-intro">같은 기간에 같은 가상 자금으로 시작해, <strong>사고파는 방법만 바꿔 보는 비교</strong>예요. 실제 거래를 실행하지 않아요.</p>
   <div class="method-help-cards">
    <article class="method-timing">
     <span class="method-help-number">01 · 매매 시점 살피기</span>
     <h3>매매 시점 규칙</h3>
     <p class="method-help-summary">매수할 만한 위치와 회복 신호를 함께 확인해요.</p>
     <dl><dt>언제 사나요?</dt><dd>가격 위치·반등 또는 돌파·거래량 등을 보고, 매매 시점 규칙의 ‘매수 검토’ 조건이 맞으면 사요. 상위 흐름이 약하거나 너무 오른 상태에서는 진입을 보류해요.</dd><dt>언제 파나요?</dt><dd>위험이 커져 ‘비중 축소 검토’가 나오면 팔아요. ‘이익 실현 검토’는 신호 당시 가격으로 비용을 빼도 수익인 경우에 매도해요.</dd></dl>
     <p class="method-help-note">저점·고점을 정확히 맞히는 규칙은 아니에요. 매도 신호 다음에 가격이 급락하면 이익 실현을 의도한 거래도 손실로 끝날 수 있어요.</p>
    </article>
    <article class="method-trend">
     <span class="method-help-number">02 · 큰 흐름 따라가기</span>
     <h3>추세 방향 규칙</h3>
     <p class="method-help-summary">상승 흐름이 강할 때 사고, 흐름이 약해질 때까지 기다려요.</p>
     <dl><dt>언제 사나요?</dt><dd>선택한 분석 봉의 추세 방향 점수가 60점 이상이면 사요.</dd><dt>언제 파나요?</dt><dd>40점 미만이면 팔아요. 40~59점에서는 코인을 갖고 있었다면 보유하고, 현금이었다면 그대로 기다려요.</dd></dl>
     <p class="method-help-note">선택 주기의 추세 방향 점수에 위 매매 조건을 붙여 만든 비교용 가상 규칙이에요. 4시간·일간·주간을 합친 종합 방향 점수로 매매하는 것은 아니며, 과거에 앱이 실행했거나 내가 실제로 매매한 기록도 아니에요.</p>
    </article>
    <article class="method-hold">
     <span class="method-help-number">03 · 한 번 사고 기다리기</span>
     <h3>단순 보유</h3>
     <p class="method-help-summary">비교 시작에 한 번 산 뒤 끝까지 보유해요.</p>
     <dl><dt>언제 사나요?</dt><dd>실제 평가 기간이 시작되는 첫 체결 시점에 한 번 사요.</dd><dt>언제 파나요?</dt><dd>중간에는 팔지 않아요. 종료 시점 가격에서 예상 매도 비용을 빼서 마지막 보유 가치를 평가해요.</dd></dl>
     <p class="method-help-note">매매를 반복하는 것이 계속 보유하는 것보다 나았는지 확인하는 기준이에요. 수익률과 최대 낙폭은 계산해요. 매도까지 끝난 거래가 없어 승률만 ‘해당 없음’으로 표시해요. 계산 오류나 가격 자료 부족을 뜻하지 않아요.</p>
    </article>
    <article v-if="rangeAvailable" class="method-range">
     <span class="method-help-number">04 · 박스 하단 회복 확인</span><h3>횡보장 반등 규칙</h3>
     <p class="method-help-summary">고정한 박스 후보에서 하단 이탈 뒤 복귀를 확인해요.</p>
     <dl><dt>언제 사나요?</dt><dd>기울기·방향 효율·왕복·폭 네 조건과 하단 회복, 중심선까지 여유 / 무효화 거리 1 이상을 모두 확인해요. 최소 62봉이며 MA200·상위 기간은 독립 규칙의 필수 조건이 아니에요.</dd><dt>언제 파나요?</dt><dd>신호의 중심선·무효화선을 고정해요. 마감 기준 무효화선 이탈, 중심선 도달, 박스 조건 소멸, 보유 10봉 경과 순으로 종료 조건을 확인하고 다음 시가에 청산해요.</dd></dl>
     <p class="method-help-note">첫 연구 가설이며 별도 점수는 없어요. 밴드 접촉만으로 진입하지 않아요. 무효화선은 봉 중 손절 체결 가격이 아니므로 갭으로 손실이 커질 수 있어요.</p>
    </article>
   </div>
   <section class="method-help-reading" aria-label="결과 표 읽는 법">
    <h3>‘7 / 8’인데 수익률이 높을 수도 있나요?</h3>
    <p><strong>네. 매매 횟수나 승률만으로 전체 수익률이 정해지지는 않아요.</strong> 이익과 손실의 크기, 보유 중인 자산의 평가액도 영향을 줘요.</p>
    <dl>
     <div><dt>종료 거래 / 진입</dt><dd><strong>7 / 8</strong>이면 8번 샀고, 그중 7번은 팔기까지 끝났다는 뜻이에요. 나머지 1번은 보유 중이에요. 매수·매도를 각각 세면 총 15번 체결한 셈이에요.</dd></div>
     <div><dt>비용 차감 수익률</dt><dd>전체 평가 기간의 <strong>누적 수익률</strong>이에요. 예를 들어 +159.59%라면 시작 자금 100만원이 약 259만 5,900원으로 평가된다는 뜻이에요. 연간 수익률이 아니며, 마지막 보유분의 평가손익과 예상 매도 비용도 포함해요.</dd></div>
     <div><dt>과거 승률</dt><dd>매도까지 끝난 거래 중 비용을 빼고도 수익인 거래의 비율이에요. 예를 들어 7건 중 4건이 수익이면 <strong>57.14%</strong>예요. 아직 보유 중인 1건은 제외해요.</dd></div>
     <div><dt>최대 낙폭</dt><dd>가상 자산의 평가액이 이전 최고점에서 가장 크게 줄어든 비율이에요. 최종 수익이 높아도 중간에 큰 하락을 겪었을 수 있어요. 봉이 마감된 가격 기준으로 계산해요.</dd></div>
     <div><dt>보유 시간 비율</dt><dd>전체 평가 봉 중 코인을 보유한 봉의 비율이에요. 예를 들어 52%라면 평가 구간의 약 절반 동안 보유했다는 의미예요. 투자금의 52%만 샀다는 뜻은 아니에요.</dd></div>
    </dl>
    <p class="method-help-note">위 숫자는 표를 읽기 위한 예시예요. 선택한 기간과 조건에 따라 실제 결과는 달라져요. 종료 거래가 7건처럼 적으면 몇 번의 큰 수익에 결과가 좌우될 수 있어요. 과거 승률은 다음 거래의 성공 확률이 아니에요.</p>
   </section>
   <details class="method-help-assumptions">
    <summary>모든 방식에 공통으로 적용하는 조건</summary>
    <ul>
     <li>같은 실제 평가 기간·시작 자금·수수료·체결 차이를 적용해요. 지표 계산에 필요한 준비 자료 때문에 실제 평가 기간은 요청 기간보다 짧아질 수 있어요.</li>
     <li>봉이 마감된 뒤 신호를 확인하고 다음 봉의 시작 가격에 비용과 불리한 체결 차이를 반영해 거래해요.</li>
     <li>각 방식은 가상의 매매용 자금을 한 번에 매수하거나 매도하고, 다음 매수에는 남은 자금을 다시 사용해요. 장기 보유 물량과 매매 물량을 나눈 내 전체 자산 운용 결과는 아니에요.</li>
     <li>마지막에 남은 코인은 예상 매도 비용까지 뺀 평가액을 수익률에 포함해요. 실제로 매도한 거래가 아니므로 종료 거래 수와 승률에서는 제외해요.</li>
     <li>새 횡보장 반등도 기존 방식과 같은 공통 평가 기간을 사용해요. 더 짧은 준비 봉만으로 다른 기간을 유리하게 비교하지 않아요. 이전 v1 보고서는 저장된 세 방식을 그대로 보여줘요.</li>
     <li>7일·30일 조건 후 관측은 매매 시점 규칙의 BUY_REVIEW 표본에만 해당해요. 횡보장 반등의 관측값으로 해석하지 않아요.</li>
    </ul>
   </details>
  </div>
  <footer class="method-help-footer"><button type="button" @click="close">이해했어요</button></footer>
 </dialog>
</template>

<style scoped>
.method-range{--method-color:#c5a0f3}.method-help-cards{grid-template-columns:repeat(2,minmax(0,1fr))!important}@media(max-width:760px){.method-help-cards{grid-template-columns:1fr!important}}
.backtest-help-trigger{display:inline-flex;align-items:center;gap:7px;margin:0 0 16px;font-size:14px}
.backtest-method-dialog{box-sizing:border-box;width:min(1040px,calc(100% - 32px));max-height:calc(100dvh - 40px);margin:auto;padding:0;overflow:auto;overscroll-behavior:contain;border:1px solid var(--line);border-radius:16px;background:#0c1b15;color:#e7f1eb;box-shadow:0 28px 100px #0009;font-size:14px;line-height:1.7;word-break:keep-all;overflow-wrap:anywhere}
.backtest-method-dialog::backdrop{background:rgba(2,8,5,.8);backdrop-filter:blur(4px)}
.method-help-heading{display:flex;justify-content:space-between;align-items:flex-start;gap:18px;padding:22px 26px;border-bottom:1px solid var(--line)}
.method-help-heading h2{font-size:24px;margin:7px 0 0}.method-help-heading button{flex-shrink:0;white-space:nowrap}
.method-help-body{padding:0 26px 22px}.method-help-intro{margin:20px 0}.method-help-intro strong{color:var(--mint)}
.method-help-cards{display:grid;grid-template-columns:repeat(3,minmax(0,1fr));gap:14px}.method-help-cards article{min-width:0;padding:18px;border:1px solid var(--line);border-top:3px solid var(--method-color);border-radius:12px;background:rgba(255,255,255,.025)}
.method-timing{--method-color:#83f7bc}.method-trend{--method-color:#e7bb7d}.method-hold{--method-color:#94acdb}
.method-help-number{font-size:12px;color:var(--method-color)}.method-help-cards h3{margin:8px 0;font-size:18px;color:var(--method-color)}.method-help-summary{min-height:3.3em;margin:0 0 16px;color:#e7f1eb}
.method-help-cards dl{margin:0}.method-help-cards dt{margin-top:14px;font-weight:700}.method-help-cards dd{margin:5px 0 0;color:var(--muted)}
.method-help-note{font-size:13px;color:var(--muted)}.method-help-cards .method-help-note{margin:18px 0 0;padding-top:14px;border-top:1px solid var(--line)}
.method-help-reading{margin-top:26px}.method-help-reading h3{font-size:19px;margin:0 0 8px}.method-help-reading>p{margin:8px 0 16px}.method-help-reading dl{margin:0}.method-help-reading dl>div{display:grid;grid-template-columns:135px minmax(0,1fr);gap:18px;padding:14px 0;border-top:1px solid var(--line)}.method-help-reading dt{font-weight:700}.method-help-reading dd{margin:0;color:var(--muted)}.method-help-reading dd strong{color:#e7f1eb}
.method-help-assumptions{margin-top:20px}.method-help-assumptions ul{padding-left:20px;margin-bottom:0;color:var(--muted)}.method-help-assumptions li+li{margin-top:10px}
.method-help-footer{display:flex;justify-content:flex-end;padding:16px 26px;border-top:1px solid var(--line)}
@media(max-width:760px){.method-help-cards{grid-template-columns:1fr}.method-help-summary{min-height:0}.method-help-reading dl>div{grid-template-columns:1fr;gap:5px}.method-help-heading,.method-help-footer{padding:18px}.method-help-body{padding:0 18px 18px}.method-help-heading h2{font-size:20px}.backtest-method-dialog{width:calc(100% - 24px);max-height:calc(100dvh - 24px)}.method-help-heading button{padding:8px 10px}}
</style>
