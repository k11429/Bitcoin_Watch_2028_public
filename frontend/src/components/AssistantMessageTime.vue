<script setup lang="ts">
import {computed} from 'vue'
import {assistantTimestamp,assistantTurnTimestamp,type AssistantTurn} from '../assistant'
const props=defineProps<{turn:AssistantTurn;side:'question'|'answer'}>()
const at=computed(()=>assistantTurnTimestamp(props.turn,props.side))
const label=computed(()=>props.side==='question'?'질문 접수':props.turn.status==='FAILED'?'오류 확인':'답변 완료')
</script>
<template>
 <small v-if="at" class="assistant-message-time"><span>{{label}} · </span><time :datetime="at">{{assistantTimestamp(at)}}</time></small>
 <small v-else-if="side==='question'" class="assistant-message-time">질문 시각 기록 없음</small>
</template>
<style scoped>
.assistant-message-time{display:block;max-width:100%;margin:5px 3px 0;color:#afc7b9;font-size:11px;line-height:1.6;font-variant-numeric:tabular-nums;overflow-wrap:anywhere;font-weight:400}
.assistant-message-time time{font:inherit}
</style>
