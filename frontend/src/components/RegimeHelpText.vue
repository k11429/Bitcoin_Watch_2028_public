<script setup lang="ts">
import { computed } from 'vue'
import HelpHint from './HelpHint.vue'
import { regimeTextParts, regimeTermHelp } from '../regimeHelp'
import { environmentMetricHelp, type EnvironmentHelpMetric } from '../environmentHelp'

const props = defineProps<{
  text: string
  vixHelp?: 'first' | 'none'
  context: { direction: string; vix?: EnvironmentHelpMetric; mvrv?: EnvironmentHelpMetric }
}>()
const parts = computed(() => regimeTextParts(props.text, props.vixHelp ?? 'none').map(part => {
  const guide = !part.term ? null : part.term === 'VIX' || part.term === 'MVRV'
    ? environmentMetricHelp(part.term, part.term === 'VIX' ? props.context.vix : props.context.mvrv)
    : regimeTermHelp(part.term, part.term === 'DIRECTION' && part.text !== '가격 방향' ? part.text : props.context.direction)
  return { ...part, guide, helpText: guide?.sections.map(s => `${s.title}\n${s.body}`).join('\n\n') ?? '' }
}))
</script>

<template>
  <span><template v-for="(part, index) in parts" :key="index"><HelpHint v-if="part.guide" :label="part.guide.label" :text="part.helpText" :sections="part.guide.sections" small-text>{{ part.text }}<span aria-hidden="true"> ⓘ</span></HelpHint><template v-else>{{ part.text }}</template></template></span>
</template>
