<script setup lang="ts">
import { computed } from 'vue'
import HelpHint from './HelpHint.vue'
import { environmentMetricHelp, type EnvironmentHelpMetric } from '../environmentHelp'

const props = defineProps<{ metricId: string; metric?: EnvironmentHelpMetric; triggerLabel?: string }>()
const guide = computed(() => environmentMetricHelp(props.metricId, props.metric))
</script>

<template>
  <HelpHint v-if="guide" :label="guide.label" :text="guide.text" :sections="guide.sections" small-text>
    {{ triggerLabel ?? guide.label }} <span aria-hidden="true">ⓘ</span>
  </HelpHint>
</template>
