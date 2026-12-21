<script setup lang="ts">
import { computed, nextTick, onMounted, onUnmounted, ref, useId, watch } from 'vue'
import { helpPosition } from '../dataQuality'

const props = defineProps<{ label: string; text: string; actionClass?: string; hoverLabelOnly?: boolean; smallText?: boolean; sections?: { title: string; body: string }[] }>()
const paragraphs = computed(() => props.text.split(/\n\s*\n/).filter(Boolean))
const emit = defineEmits<{ activate: [] }>()
const id = useId()
const trigger = ref<HTMLButtonElement | null>(null)
const tip = ref<HTMLElement | null>(null)
const visible = ref(false)
let pinned = false
let delay: number | undefined
function close() {
  window.clearTimeout(delay)
  pinned = false
  visible.value = false
  if (tip.value?.matches(':popover-open')) tip.value.hidePopover()
}
async function show() {
  window.clearTimeout(delay)
  visible.value = true
  await nextTick()
  if (!visible.value || !tip.value || !trigger.value) return
  if (!tip.value.matches(':popover-open')) tip.value.showPopover()
  const rect = tip.value.getBoundingClientRect()
  const anchor = props.hoverLabelOnly ? trigger.value.querySelector('[data-help-label]') ?? trigger.value : trigger.value
  const position = helpPosition(anchor.getBoundingClientRect(), rect.width, rect.height, window.innerWidth, window.innerHeight)
  tip.value.style.left = `${position.left}px`
  tip.value.style.top = `${position.top}px`
}
function leave() {
  if (!pinned && (document.activeElement !== trigger.value || props.hoverLabelOnly && !trigger.value?.matches(':focus-visible'))) delay = window.setTimeout(close, 150)
}
function labelEnter(event: PointerEvent) { if (event.pointerType === 'mouse') void show() }
function toggle() {
  if (props.actionClass) { close(); emit('activate') }
  else if (pinned) close()
  else { pinned = true; void show() }
}
function outside(event: PointerEvent) {
  if (visible.value && !trigger.value?.contains(event.target as Node) && !tip.value?.contains(event.target as Node)) close()
}
function escape(event: KeyboardEvent) {
  if (event.key === 'Escape' && visible.value) {
    event.preventDefault(); event.stopImmediatePropagation(); close()
  }
}
function scroll(event: Event) { if (!tip.value?.contains(event.target as Node)) close() }
watch(() => [props.label, props.text], close)
onMounted(() => {
  document.addEventListener('pointerdown', outside)
  document.addEventListener('keydown', escape, true)
  document.addEventListener('scroll', scroll, true)
  window.addEventListener('resize', close)
})
onUnmounted(() => {
  close()
  document.removeEventListener('pointerdown', outside)
  document.removeEventListener('keydown', escape, true)
  document.removeEventListener('scroll', scroll, true)
  window.removeEventListener('resize', close)
})
</script>

<template>
  <span class="help-hint" :class="{ 'help-hint-card': actionClass }">
    <button ref="trigger" type="button" :class="actionClass || 'help-hint-trigger'" :aria-label="`${label} · 설명`" :aria-describedby="id" :aria-haspopup="actionClass ? 'dialog' : undefined"
      @pointerenter="!hoverLabelOnly && ($event.pointerType === 'mouse') && show()" @pointerleave="leave" @focus="show" @blur="close" @click.stop="toggle">
      <slot :show-help="labelEnter" :hide-help="leave">{{ label }} <span aria-hidden="true">ⓘ</span></slot>
    </button>
    <span :id="id" ref="tip" popover="manual" role="tooltip" class="help-hint-tip" :class="{ 'help-hint-detailed': sections?.length, 'help-hint-small': smallText }" @pointerenter="show" @pointerleave="leave">
      <strong class="help-hint-title">{{ label }}</strong>
      <template v-if="sections?.length"><span v-for="section in sections" :key="section.title" class="help-hint-section"><strong>{{ section.title }}</strong><span>{{ section.body }}</span></span></template>
      <template v-else><span v-for="(paragraph, index) in paragraphs" :key="index" class="help-hint-paragraph">{{ paragraph }}</span></template>
    </span>
  </span>
</template>

<style scoped>
.help-hint { display: inline; }
.help-hint-card { display: contents; }
.help-hint-card>button:focus-visible { outline: 2px solid var(--mint, #83f7bc); outline-offset: -3px; }
.help-hint .help-hint-trigger { display: inline; padding: 2px 0; min-height: 24px; border: 0; border-radius: 2px; background: transparent; color: inherit; font: inherit; font-size: max(0.875rem, 1em); text-align: left; cursor: help; white-space: normal; text-decoration: underline dotted; text-underline-offset: 4px; }
.help-hint .help-hint-trigger:hover { color: #edf7f1; }
.help-hint .help-hint-trigger:focus-visible { outline: 2px solid var(--mint, #83f7bc); outline-offset: 3px; }
.help-hint .help-hint-tip { position: fixed; inset: auto; margin: 0; box-sizing: border-box; width: min(340px, calc(100vw - 16px)); max-height: min(620px, calc(100dvh - 24px)); overflow-y: auto; padding: 14px 16px; border: 1px solid #405b4e; border-radius: 8px; background: #13231c; color: #d7e4dd; box-shadow: 0 10px 32px #0009; font-family: var(--font-ui); font-size: 0.875rem; font-weight: 400; line-height: 1.55; white-space: normal; word-break: keep-all; overflow-wrap: anywhere; text-align: left; }
.help-hint .help-hint-detailed { width: min(460px, calc(100vw - 16px)); }
.help-hint-title { display: block; margin-bottom: 10px; padding-bottom: 8px; border-bottom: 1px solid #304b3d; color: #f1f7f3; font-size: 0.9375rem; font-weight: 600; }
.help-hint-section { display: block; margin-top: 10px; }
.help-hint-section>strong { display: block; margin-bottom: 3px; color: #a4c7b5; font-size: 0.8125rem; font-weight: 600; }
.help-hint-section>span, .help-hint-paragraph { display: block; white-space: pre-line; }
.help-hint-paragraph+.help-hint-paragraph { margin-top: 10px; }
.help-hint .help-hint-tip.help-hint-small { width: min(500px, calc(100vw - 16px)); padding: 10px 12px; font-size: 0.75rem; line-height: 1.45; }
.help-hint-small .help-hint-title { margin-bottom: 6px; padding-bottom: 6px; font-size: 0.8125rem; }
.help-hint-small .help-hint-section { margin-top: 6px; }
.help-hint-small .help-hint-section>strong { font-size: 0.75rem; }
</style>
