<script setup lang="ts">
import {computed,ref} from 'vue'
import {compareRules,rulePeriods,type RuleView} from '../ruleComparison'
import {averageIds,componentGauge,gaugeLabel} from '../investmentOverview'
import {timingTitles,timingTone} from '../timing'
import type {TimingFeed} from '../timing'
import InvestmentGauge from './InvestmentGauge.vue'
import AssistantLauncher from './AssistantLauncher.vue'
import type {RuleTimeframe} from '../assistant'
import RangeReboundCard from './RangeReboundCard.vue'
import {rangeShort} from '../rangeRebound'

const props=defineProps<{feed:TimingFeed|null;now:number;failed?:boolean;explanationContextId?:string|null;mode?:RuleView;marketKey?:string;backtestAvailable?:boolean}>()
const mode=computed(()=>props.mode??'comparison')
const selected=ref<RuleTimeframe>('1d')
const assistant=ref<InstanceType<typeof AssistantLauncher>|null>(null)
const comparisons=computed(()=>rulePeriods.map(period=>({...period,...compareRules(props.feed,period.key,props.now,props.failed)})))
const current=computed(()=>comparisons.value.find(period=>period.key===selected.value)!)
const ma=computed(()=>current.value.trendUsable?componentGauge(current.value.trend,averageIds):null)
const structure=computed(()=>current.value.trendUsable?componentGauge(current.value.trend,['structure']):null)
const timing=computed(()=>current.value.timingUsable?current.value.timing:null)
const reasons=computed(()=>timing.value?timing.value.blockers:current.value.heldReasons.length?current.value.heldReasons:['최신 마감 자료를 확인한 뒤 시점 판단을 표시해요.'])
function time(value:string|null|undefined){return value?new Intl.DateTimeFormat('ko-KR',{year:'numeric',month:'2-digit',day:'2-digit',hour:'2-digit',minute:'2-digit',timeZone:'Asia/Seoul'}).format(new Date(value))+' KST':'자료 확인 중'}
function shortState(state:string){return ({HELD:'자료 확인',WAIT:'시점 대기',CHASE_WAIT:'추격 대기',BUY_REVIEW:'매수 검토',REDUCE_REVIEW:'위험 축소',PROFIT_REVIEW:'익절 검토',CONFLICT:'근거 충돌'} as Record<string,string>)[state]??'자료 확인'}
</script>

<template>
 <div class="rule-comparison" :class="{'rule-single':mode!=='comparison'}">
  <div class="rule-periods" role="group" :aria-label="mode==='comparison'?'세 규칙에 함께 적용할 분석 기간':'규칙의 분석 기간'">
   <button v-for="period in comparisons" :key="period.key" type="button" :aria-pressed="selected===period.key" :class="{active:selected===period.key}" @click="selected=period.key">
    <strong>{{period.label}}<span v-if="selected===period.key" aria-hidden="true">✓</span></strong>
    <span v-if="mode==='comparison'||mode==='legacy'"><i class="legacy-dot" aria-hidden="true"></i>추세 방향 <b>{{period.legacy.short}}</b></span>
    <span v-if="mode==='comparison'||mode==='timing'"><i class="timing-dot" aria-hidden="true"></i>매매 시점 <b>{{shortState(period.state)}}</b></span>
    <span v-if="mode==='comparison'||mode==='range'"><i class="range-dot" aria-hidden="true"></i>횡보장 반등 <b>{{period.rangePending?'서버 적용 대기':rangeShort(period.rangeState)}}</b></span>
   </button>
  </div>
  <div v-show="mode==='comparison'||mode==='range'" class="rule-ai-entry"><div><strong>규칙의 판단과 조건, AI와 함께 읽기</strong><p>{{current.label}}의 추세 방향·매매 시점·횡보장 반등 근거를 연결해요. 고정 분석에 포함된 실제 근거 범위를 대화창에서 확인해요.</p></div><AssistantLauncher ref="assistant" :context-id="failed?null:explanationContextId" :scope-key="`comparison:${marketKey??`${feed?.provider}:${feed?.symbol}`}`" :initial-focus="mode==='range'?'range':'comparison'" :initial-timeframe="selected" trigger-label="규칙 비교 질문" /><small v-if="!explanationContextId">분석 연결을 확인한 뒤 질문할 수 있어요. 이미 열었던 대화는 같은 종목에서 다시 볼 수 있어요.</small></div>
  <div class="rule-shared-basis">
   <template v-if="mode==='comparison'"><span><strong>{{current.label}} 비교</strong> · {{current.allSameClose?'세 규칙 같은 마감 기준':current.sameClose?'추세·시점 같은 마감 기준 · 횡보장 자료 확인':'기준 자료 확인'}}</span><span v-if="current.sameClose">{{time(current.trend?.asOf)}} 마감</span><span v-else>각 카드의 자료 상태와 마감 시각을 확인해요.</span></template>
   <template v-else><span><strong>{{current.label}} 분석</strong> · 마감된 캔들 기준</span><span>선택한 기간의 규칙만 표시해요. 다른 규칙과의 관계는 ‘세 규칙 비교’ 탭에서 확인해요.</span></template>
  </div>
  <div class="rule-cards">
   <article v-if="mode==='comparison'||mode==='legacy'" class="rule-card rule-legacy" aria-labelledby="legacy-rule-title">
    <header class="rule-card-heading"><span class="rule-tag">흐름 분석</span><h3 id="legacy-rule-title">추세 방향 규칙</h3><p>상승 흐름인가, 하락 흐름인가?</p></header>
    <button class="rule-ai-link" type="button" :disabled="!assistant?.canOpen" aria-haspopup="dialog" @click="assistant?.open({focus:'legacy',timeframe:selected})">✦ 추세 방향 규칙 질문</button>
    <div class="legacy-score-row">
     <div><span class="rule-metric-label">전체 추세 점수</span><strong class="rule-score">{{current.trendScore??'—'}}<small>/ 100</small></strong></div>
     <span class="rule-direction">{{gaugeLabel(current.trendScore)}}</span>
    </div>
    <div class="legacy-scale" :class="{held:current.trendScore===null}" role="img" :aria-label="current.trendScore===null?'추세 자료 확인 중':'전체 추세 점수 '+current.trendScore+' / 100'"><div v-if="current.trendScore!==null" :style="{left:'calc(8px + (100% - 16px) * '+current.trendScore/100+')'}"></div></div>
    <div class="legacy-scale-labels"><span>하락 조건</span><span>혼재</span><span>상승 조건</span></div>
    <section class="rule-action-box">
     <span class="rule-metric-label">백테스트에서 매매 조건으로 바꾸면</span>
     <h4>{{current.legacy.label}}</h4><p>{{current.legacy.detail}}</p>
    </section>
    <p class="rule-card-explanation">이동평균·기울기, 고점·저점 구조에 거래량과 변동성 조정을 함께 반영한 점수예요.</p>
    <div class="rule-thresholds" aria-label="추세 방향 규칙의 매매 기준"><span><b>60 이상</b> 매수 조건</span><span><b>40~59</b> 상태 유지</span><span><b>40 미만</b> 매도 조건</span></div>
    <p v-if="current.trendUsable&&current.trend?.status==='PARTIAL'" class="rule-data-note">보조 근거 일부 부족 · 확인된 근거로 계산했어요.</p>
    <p v-if="!current.trendUsable&&!failed&&feed&&now-Date.parse(feed.asOf)<=90000&&Date.parse(feed.asOf)<=now+5000&&current.trend?.warnings.length" class="rule-data-note">{{current.trend.warnings.join(' · ')}}</p>
    <p class="rule-card-time">기준 마감 {{time(current.trendUsable?current.trend?.asOf:null)}}</p>
    <details class="rule-card-details"><summary>추세를 만든 근거</summary>
     <p>전체 추세 점수는 50점에서 각 조건의 가감점을 더해요. 아래 두 계기판은 구성 요소이며 별도의 매매 규칙은 아니에요.</p>
     <div class="rule-component-gauges">
      <InvestmentGauge title="이동평균·기울기" :score="ma" detail="이동평균 관련 다섯 조건의 부분값" />
      <InvestmentGauge title="고점·저점 구조" :score="structure" :structure-mode="true" :structure-evidence="current.trend" detail="상승·혼재·하락의 3단계 분류 · 변화 강도 아님" />
     </div>
     <dl v-if="current.trendUsable" class="rule-contributions"><div v-for="part in current.trend?.contributions??[]" :key="part.id"><dt>{{part.label}}<b>{{part.points===null?'근거 부족':part.points>0?'+'+part.points:part.points}}</b></dt><dd>{{part.explanation}}</dd></div></dl>
     <ul v-if="current.trendUsable"><li v-for="warning in current.trend?.warnings??[]" :key="warning">{{warning}}</li></ul>
     <p v-else>자료가 확보되면 현재 추세의 구성 근거를 보여줘요.</p>
    </details>
   </article>
   <article v-if="mode==='comparison'||mode==='timing'" class="rule-card rule-timing" aria-labelledby="timing-rule-title">
    <header class="rule-card-heading"><span class="rule-tag">조건 분석</span><h3 id="timing-rule-title">매매 시점 규칙</h3><p>지금 진입·축소를 검토할 조건인가?</p></header>
    <button class="rule-ai-link" type="button" :disabled="!assistant?.canOpen" aria-haspopup="dialog" @click="assistant?.open({focus:'timing',timeframe:selected})">✦ 매매 시점 규칙 질문</button>
    <div class="timing-main-state" :data-tone="timingTone(current.state)"><span class="rule-metric-label">{{current.label}} 매매 시점</span><h4>{{timingTitles[current.state]}}</h4></div>
    <div class="rule-evidence-scores">
     <div><span>진입 근거</span><strong>{{timing?.entryScore??'—'}}<small>/ 100</small></strong><progress v-if="timing" aria-label="진입 근거" max="100" :value="timing.entryScore??0"/><div v-else class="rule-empty-bar"></div></div>
     <div><span>축소 근거</span><strong>{{timing?.exitScore??'—'}}<small>/ 100</small></strong><progress v-if="timing" aria-label="축소 근거" max="100" :value="timing.exitScore??0"/><div v-else class="rule-empty-bar"></div></div>
    </div>
    <p v-if="timing&&timing.rawEntryScore!==timing.entryScore" class="rule-cap-note">진입 조건 점수 {{timing.rawEntryScore}} → 대기 조건을 반영해 {{timing.entryScore}}로 제한</p>
    <section class="rule-action-box"><span class="rule-metric-label">{{reasons.length?'지금 확인할 조건':'가격 조건 확인'}}</span>
     <ul v-if="reasons.length"><li v-for="reason in reasons" :key="reason">{{reason}}</li></ul>
     <p v-else>표시된 조건과 함께 실제 보유량·현금·손실 제한 기준을 확인해요.</p>
     <p v-if="current.state==='PROFIT_REVIEW'">익절 검토는 실제 이익 중인 매매 물량에만 해당해요. 평균 매수가와 비용을 함께 확인해요.</p>
    </section>
    <div class="timing-balance"><span>보조값 · 시점 균형</span><strong>{{timing?.score??'—'}}<small>/ 100</small></strong></div>
    <p class="rule-card-explanation">시점 균형이 높아도 대기 조건이 있으면 매수 검토가 아니에요. 회복 확인·거래량·상위 방향을 함께 봐요.</p>
    <p class="rule-card-time">기준 마감 {{time(timing?.candleThrough)}}</p>
    <details class="rule-card-details"><summary>시점 점수·자료 시각과 계산 근거</summary>
     <p>시점 균형 = 50 + (진입 근거 − 축소 근거) ÷ 2를 반올림한 값이에요. 실제 판단은 위의 상태 문구를 따라요.</p>
     <p>진입 근거 70점 이상과 회복 등 필수 조건이 함께 맞아야 매수 검토가 돼요. 위험 축소·익절 검토는 각각 지지 이탈·약화 조건으로 판단해요.</p>
     <p>확인 방향: {{current.context}} · <template v-if="current.contextUsable">{{timing?.context?.score}} / 100{{timing?.context?.status==='PARTIAL'?' · 보조 근거 일부 부족':''}}</template><template v-else>자료 부족·지연으로 진입 참고 보류</template><br>마지막 상위 방향 마감 {{time(timing?.context?.candleThrough)}}</p>
     <dl v-if="timing" class="rule-contributions"><div v-for="part in timing.parts" :key="part.id"><dt>{{part.label}}<b>진입 +{{part.entry}} / 축소 +{{part.exit}}</b></dt><dd>{{part.detail}}</dd></div></dl>
     <ul><li v-for="note in timing?.notes??[]" :key="note">{{note}}</li></ul>
     <p v-if="timing"><small>규칙 {{timing.ruleVersion}} · 입력 기록 {{timing.inputHash.slice(0,12)}}</small></p>
    </details>
   </article>
   <RangeReboundCard v-if="mode==='comparison'||mode==='range'" :period="current.range" :usable="current.rangeUsable" :state="current.rangeState" :held-reasons="current.rangeHeldReasons" :pending="current.rangePending" :label="current.label" :currency="feed?.provider==='UPBIT'?'KRW':'USDT'" :can-ask="assistant?.canOpen" @ask="assistant?.open({focus:'range',timeframe:selected})" />
  </div>
  <aside v-if="mode==='comparison'" class="rule-reading" aria-live="polite"><span class="eyebrow">세 판단을 함께 읽기</span><p>{{current.note}}</p><small>기존 두 점수는 서로 다른 조건을 나타내며, 승률이나 상승 확률이 아니에요. 횡보장 반등은 별도 점수가 없어요. 숫자 크기로 우열을 정하거나 합산하지 않고 다수결로 매매를 결정하지 않아요. 매매 시점 규칙은 상위 방향을 확인할 때 추세 방향 점수를 참고해요.</small></aside>
  <details v-if="mode==='comparison'" class="rule-differences"><summary>세 규칙은 어떤 질문에 답하나요?</summary>
   <div class="rule-difference-grid"><div><h4>추세 방향 · 흐름을 따라가기</h4><p>이동평균과 고점·저점이 어느 방향인지 살펴요. 백테스트에서는 추세 점수 60 이상에 진입하고 40 미만에 정리해요. 40~59에서는 이전 현금·보유 상태를 유지해요.</p></div><div><h4>매매 시점 · 위치와 회복 확인하기</h4><p>눌림·돌파 위치, 회복 마감, RSI·MACD 변화, 거래량, 위쪽 여유와 하락 위험을 확인해요. ‘매수 시점 검토’ 등 상태가 가상 매매 조건이 되며 균형 점수만으로 거래하지 않아요.</p></div></div>
   <p>익절 검토는 신호 당시 마감 가격에서 비용을 빼도 이익인 경우에만 가상 매도해요. 두 규칙 모두 다음 봉 시작 가격에 거래 비용을 반영하므로 실제 모의 체결 손익은 달라질 수 있어요.</p>
   <p><strong>횡보장 반등</strong>은 고정한 박스 후보의 하단 이탈 후 회복을 살펴요. 추세가 혼재라는 이유만으로 박스로 간주하지 않으며, 조건을 충족해도 중심선 회복을 보장하지 않아요.</p>
   <p><strong>단순 보유</strong>는 한 번 사고 계속 보유했을 때와 세 매매 규칙의 성과를 비교하는 기준이에요.</p>
  </details>
  <footer class="rule-comparison-footer"><p><strong>{{backtestAvailable===false?'종목별 과거 성과 미검증':'과거 성과 비교 단계 · 미래 성과 미확인'}}</strong><br>{{backtestAvailable===false?'알트 백테스트는 장기 이력과 종목별 검증 준비 후 제공해요.':'‘세 규칙 비교’ 탭에서 백테스트를 실행할 수 있어요.'}} 규칙의 점수나 조건은 수익성을 보장하지 않아요.</p><span>분석 조회 {{time(feed?.asOf)}} · 1분마다 확인</span></footer>
 </div>
</template>

<style scoped>
.range-dot{width:6px;height:6px;border-radius:50%;background:#c5a0f3}.rule-cards{grid-template-columns:repeat(3,minmax(0,1fr))!important}.rule-single .rule-cards{grid-template-columns:minmax(0,1fr)!important}@media(max-width:1120px){.rule-cards{grid-template-columns:1fr!important}}@media(max-width:480px){.rule-periods button{grid-template-columns:65px minmax(0,1fr)!important}.rule-periods button>strong{grid-row:1 / 4}.rule-periods button>span{grid-column:2}.rule-periods button>span b{width:auto!important;padding-left:0!important}}
.rule-ai-entry{display:flex;align-items:center;flex-wrap:wrap;justify-content:space-between;gap:12px;padding:16px 18px;border:1px solid #38644e;border-radius:12px;background:rgba(131,247,188,.045)}.rule-ai-entry strong{font-size:14px;color:#c2efda}.rule-ai-entry p{margin:6px 0 0;color:var(--muted);font-size:12px}.rule-ai-entry small{width:100%;font-size:12px;color:var(--muted)}.rule-ai-link{margin-top:14px;padding:6px 10px;font-size:12px;color:var(--rule-color);background:transparent;border-color:var(--line);border-radius:7px}.rule-ai-link:disabled{opacity:.45;cursor:default}
.rule-comparison{display:grid;gap:18px}.rule-periods{display:grid;grid-template-columns:repeat(3,minmax(0,1fr));gap:12px;margin-top:10px}.rule-periods button{display:grid;gap:7px;text-align:left;background:rgba(255,255,255,.025);padding:16px 18px;color:#dce8e1}.rule-periods button.active{border-color:var(--mint);background:rgba(131,247,188,.06)}.rule-periods button>strong{display:flex;justify-content:space-between;font-size:17px;margin-bottom:4px}.rule-periods button>strong span{color:var(--mint)}.rule-periods button>span{display:flex;align-items:center;gap:8px;font-size:13px;color:var(--muted)}.rule-periods b{margin-left:auto;font-weight:500;color:#e7f1eb}.legacy-dot,.timing-dot{width:6px;height:6px;border-radius:50%;background:#e7bb7d}.timing-dot{background:#83f7bc}
.rule-shared-basis{display:flex;flex-wrap:wrap;justify-content:space-between;gap:8px;color:var(--muted);font-size:13px}.rule-shared-basis strong{color:#e7f1eb}
.rule-cards{display:grid;grid-template-columns:repeat(2,minmax(0,1fr));gap:20px;align-items:start}.rule-card{min-width:0;padding:24px;border:1px solid var(--line);border-top:3px solid var(--rule-color);border-radius:14px;background:rgba(255,255,255,.025)}.rule-legacy{--rule-color:#e7bb7d}.rule-timing{--rule-color:#83f7bc}.rule-card-heading{padding-bottom:18px;border-bottom:1px solid var(--line)}.rule-tag{display:inline-block;font-size:12px;color:var(--rule-color);border:1px solid color-mix(in srgb,var(--rule-color) 35%,transparent);border-radius:6px;padding:3px 8px}.rule-card-heading h3{font-size:25px;margin:10px 0 5px}.rule-card-heading p{margin:0;color:var(--muted);font-size:14px}
.legacy-score-row{display:flex;justify-content:space-between;align-items:center;gap:12px;margin:22px 0 16px}.rule-metric-label{display:block;color:var(--muted);font-size:13px}.rule-score{display:block;font-size:48px;line-height:1.25;margin-top:6px;letter-spacing:-1px}.rule-score small,.rule-evidence-scores small,.timing-balance small{display:inline;font-size:13px;font-weight:400;color:var(--muted);margin-left:6px;letter-spacing:0}.rule-direction{max-width:48%;font-size:14px;line-height:1.6;text-align:right;color:var(--rule-color)}
.legacy-scale{position:relative;height:10px;border-radius:8px;background:linear-gradient(to right,#467db3 0%,#467db3 40%,#9caea3 40%,#9caea3 60%,#bf796e 60%,#bf796e 100%);margin:8px 0}.legacy-scale>div{position:absolute;top:-4px;transform:translateX(-50%);width:4px;height:18px;border-radius:3px;background:#fff;box-shadow:0 0 0 2px #0c1b15}.legacy-scale-labels{display:flex;justify-content:space-between;font-size:12px;color:var(--muted);margin:10px 0 20px}
.rule-action-box{padding:16px;border:1px solid var(--line);border-radius:10px;background:rgba(0,0,0,.13);margin:18px 0}.rule-action-box h4{font-size:20px;margin:7px 0;color:#eef7f1}.rule-action-box p{font-size:14px;margin:8px 0 0;color:var(--muted)}.rule-action-box ul{padding-left:18px;font-size:14px;margin:10px 0 0}.rule-action-box li+li{margin-top:7px}.rule-card-explanation{font-size:13px;color:var(--muted);margin:14px 0}.rule-thresholds{display:flex;flex-wrap:wrap;gap:6px;font-size:12px}.rule-thresholds span{border:1px solid var(--line);border-radius:6px;padding:7px 8px}.rule-thresholds b{font-weight:600;color:var(--rule-color)}.rule-card-time{font-size:12px;color:var(--muted);padding-top:14px;border-top:1px solid var(--line);margin:20px 0 14px}.rule-data-note,.rule-cap-note{font-size:12px;color:#e7bb7d;line-height:1.7}
.timing-main-state{margin:22px 0 18px}.timing-main-state h4{font-size:25px;margin:8px 0;line-height:1.4}.timing-main-state[data-tone=up] h4{color:#ffb2a0}.timing-main-state[data-tone=down] h4{color:#a5c9ff}.timing-main-state[data-tone=held] h4{color:var(--muted)}.rule-evidence-scores{display:grid;grid-template-columns:1fr 1fr;gap:22px}.rule-evidence-scores>div{display:grid;gap:7px}.rule-evidence-scores span{font-size:13px;color:var(--muted)}.rule-evidence-scores strong{font-size:30px}.rule-evidence-scores progress{width:100%;height:8px;accent-color:#ec8d80}.rule-evidence-scores>div+div progress{accent-color:#80aef2}.rule-empty-bar{height:8px;border-radius:8px;background:#2c3b33}.timing-balance{display:flex;justify-content:space-between;align-items:center;gap:14px;font-size:13px;color:var(--muted);padding-top:2px}.timing-balance strong{font-size:20px;color:#dce8e1}
.rule-card-details{font-size:13px}.rule-card-details summary{color:var(--rule-color)}.rule-card-details p,.rule-card-details li,.rule-contributions dd{color:var(--muted);line-height:1.75}.rule-card-details ul{padding-left:18px}.rule-component-gauges{display:grid;grid-template-columns:1fr;gap:8px}.rule-component-gauges :deep(.investment-gauge svg){max-width:250px}.rule-contributions{margin:16px 0 0}.rule-contributions>div{padding:12px 0;border-top:1px solid var(--line)}.rule-contributions dt{display:flex;flex-wrap:wrap;justify-content:space-between;gap:6px;color:#e7f1eb}.rule-contributions dt b{font-size:12px;color:var(--rule-color)}.rule-contributions dd{margin:6px 0 0}
.rule-reading{padding:18px 20px;border-left:3px solid var(--mint);border-radius:0 10px 10px 0;background:rgba(131,247,188,.045)}.rule-reading p{margin:8px 0 10px;font-size:15px}.rule-reading small{font-size:13px;color:var(--muted)}.rule-differences{font-size:14px}.rule-differences summary{color:var(--mint)}.rule-differences p{color:var(--muted)}.rule-difference-grid{display:grid;grid-template-columns:1fr 1fr;gap:24px}.rule-difference-grid h4{margin:18px 0 6px}.rule-difference-grid p{margin:0}.rule-comparison-footer{display:flex;flex-wrap:wrap;align-items:end;justify-content:space-between;gap:12px;font-size:12px;color:var(--muted)}.rule-comparison-footer p{margin:0}.rule-comparison-footer strong{font-size:13px;color:#e7bb7d}
.rule-comparison p,.rule-comparison li,.rule-comparison dd,.rule-comparison h4{word-break:keep-all;overflow-wrap:anywhere}
.legacy-scale.held{background:#3c4946}
.rule-single .rule-cards{grid-template-columns:minmax(0,1fr)}
.rule-single .rule-card{width:100%;max-width:100%;box-sizing:border-box}
.rule-single .rule-component-gauges{grid-template-columns:repeat(2,minmax(0,1fr))}
@media(max-width:600px){.rule-single .rule-component-gauges{grid-template-columns:1fr}}
@media(max-width:480px){.rule-single .rule-periods button{grid-template-columns:65px minmax(0,1fr)}.rule-single .rule-periods button>strong{grid-row:auto}}
@media(max-width:820px){.rule-cards{grid-template-columns:1fr}.rule-card{padding:20px}.rule-periods{gap:8px}.rule-periods button{padding:12px 10px}.rule-periods button>span{gap:5px;font-size:12px}.rule-periods b{margin-left:0}.rule-difference-grid{grid-template-columns:1fr;gap:0}}
@media(max-width:480px){.rule-periods{grid-template-columns:1fr}.rule-periods button{grid-template-columns:65px 1fr 1fr;gap:8px;align-items:center}.rule-periods button>strong{margin:0;font-size:15px}.rule-periods button>span{flex-wrap:wrap}.rule-periods b{width:100%;padding-left:11px}.rule-card{padding:17px}.rule-card-heading h3{font-size:23px}.rule-score{font-size:42px}.timing-main-state h4{font-size:23px}.rule-shared-basis{font-size:12px}}
</style>
