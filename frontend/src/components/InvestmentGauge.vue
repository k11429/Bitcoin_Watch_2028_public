<script setup lang="ts">
import { computed } from 'vue'
import { gaugeLabel } from '../investmentOverview'
import type { TrendEvidence } from '../trend'
const props=defineProps<{ title:string; score:number|null; detail:string; primary?:boolean; verdict?:string; verdictTone?:'held'|'neutral'|'up'|'down'; leftLabel?:string; centerLabel?:string; rightLabel?:string; valueLabel?:string; structureMode?:boolean; structureEvidence?:TrendEvidence }>()
const structurePart=computed(()=>{
 const parts=props.structureEvidence?.contributions.filter(p=>p.id==='structure')??[]
 return parts.length===1?parts[0]:undefined
})
const structureIndex=computed(()=>{
 const part=structurePart.value
 if(props.score===null||!['READY','PARTIAL'].includes(props.structureEvidence?.status??'')||!part||part.maximumPoints!==10||part.points===null||![-10,0,10].includes(part.points)||props.score!==50+part.points*5)return null
 return part.points<0?0:part.points>0?2:1
})
const shown=computed(()=>props.structureMode?structureIndex.value!==null:props.score!==null)
const tone=computed(()=>!shown.value?'held':props.structureMode?(structureIndex.value===0?'down':structureIndex.value===2?'up':'neutral'):props.verdictTone??(props.score!>=60?'up':props.score!<40?'down':'neutral'))
const label=computed(()=>!shown.value?'판단 보류':props.structureMode?['고점·저점 함께 하락','고점·저점 혼재 또는 동일','고점·저점 함께 상승'][structureIndex.value!]!:props.verdict??gaugeLabel(props.score))
// A categorical marker sits at a band's center; its angle never represents movement strength.
const needle=computed(()=>{
 if(!shown.value)return null
 const position=props.structureMode?(structureIndex.value!+.5)/3:props.score!/100
 return {x:160+106*Math.cos(Math.PI-position*Math.PI),y:148-106*Math.sin(Math.PI-position*Math.PI)}
})
const accessibleLabel=computed(()=>props.title+': '+label.value+(!shown.value?'':props.structureMode?', 3단계 구조 분류 · 변화 강도 아님':', '+(props.valueLabel??'방향값')+' '+props.score))
const structureLines=computed(()=>shown.value?structurePart.value?.explanation.split(' · ')??[]:[])
const structureWindow=computed(()=>props.structureEvidence?.timeframe==='4h'?'60개 4시간봉':props.structureEvidence?.timeframe==='1d'?'60개 일봉':'60개 주봉')
function arc(a:number,b:number) { const point=(p:number)=>({x:160+124*Math.cos(Math.PI-p/100*Math.PI),y:148-124*Math.sin(Math.PI-p/100*Math.PI)});const p=point(a),q=point(b);return 'M '+p.x+' '+p.y+' A 124 124 0 0 1 '+q.x+' '+q.y }
const colors=computed(()=>props.structureMode?['#397cdb','#bbc2cd','#ec655c']:['#397cdb','#76a1db','#bbc2cd','#e6a39c','#ec655c'])
</script>
<template>
  <article class="investment-gauge" :class="[tone,{primary}]">
    <h3>{{ title }}</h3>
    <svg viewBox="0 0 320 178" role="img" :aria-label="accessibleLabel">
      <path v-for="(color,i) in colors" :key="color" :d="arc(i*100/colors.length+0.8,(i+1)*100/colors.length-0.8)" fill="none" :stroke="!shown ? '#3c4946' : color" :opacity="structureMode&&shown&&i!==structureIndex?0.35:1" stroke-width="15" />
      <text x="24" y="176" text-anchor="start">{{leftLabel??(structureMode?'하락 구조':'하락')}}</text><text x="160" y="13" text-anchor="middle">{{centerLabel??(structureMode?'혼재':'중립')}}</text><text x="296" y="176" text-anchor="end">{{rightLabel??(structureMode?'상승 구조':'상승')}}</text>
      <line v-if="needle" x1="160" y1="148" :x2="needle.x" :y2="needle.y" stroke="currentColor" stroke-width="2.5" stroke-linecap="round" />
      <circle v-if="needle" cx="160" cy="148" r="5" fill="currentColor" />
      <text v-else x="160" y="134" text-anchor="middle">자료 확인 필요</text>
    </svg>
    <strong class="gauge-verdict">{{ label }}</strong><p>{{ detail }}</p>
    <details v-if="structureMode" class="structure-gauge-evidence">
      <summary>실제 고점·저점과 판정 방식</summary>
      <p>최근 {{structureWindow}}에서 좌우 각각 2개의 마감 봉보다 높은 곳을 고점, 낮은 곳을 저점으로 확인해요. 그중 최근 고점 2개와 저점 2개를 각각 비교해요.</p>
      <ul v-if="structureLines.length"><li v-for="line in structureLines" :key="line">{{line}}</li></ul>
      <p v-else>현재 사용할 수 있는 구조 근거가 부족하거나 오래되어 판정을 보류해요.</p>
      <p>고점과 저점이 모두 높아지면 상승, 모두 낮아지면 하락, 나머지는 혼재로 분류해요. 조금 낮아져도 같은 하락 분류이며, 하락 폭이나 하락 확률을 계산한 값은 아니에요.</p>
      <p>최근 2개 봉은 오른쪽 확인 봉이 아직 부족해 새 고점·저점 후보에서 제외해요. 따라서 가격이 반등해도 마지막으로 확정된 하락 구조가 남아 있을 수 있어요. 표시된 확정 시각의 Z는 UTC예요.</p>
    </details>
  </article>
</template>

<style scoped>
.structure-gauge-evidence{margin:12px auto 0;max-width:390px;text-align:left;font-size:13px;line-height:1.7}
.structure-gauge-evidence summary{color:var(--mint);text-align:center}.structure-gauge-evidence p{font-size:13px;margin:12px 0;color:var(--muted);word-break:keep-all;overflow-wrap:anywhere}.structure-gauge-evidence ul{padding-left:18px;color:#e7f1eb;overflow-wrap:anywhere}.structure-gauge-evidence li+li{margin-top:8px}
</style>
