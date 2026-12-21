<script setup lang="ts">
import { nextTick, onBeforeUnmount, ref, useId, watch } from 'vue'
import type { TimingFeed } from '../timing'
const props = defineProps<{ open: boolean; asset: string; symbol: string; provider: string; collecting: boolean; source?: TimingFeed['source']; returnFocus?: HTMLElement | null }>()
const emit = defineEmits<{ dismiss: [] }>()
const dialog = ref<HTMLDialogElement | null>(null)
const titleId = useId(), descriptionId = useId()
const periods = [{ key: '4h', label: '4시간' }, { key: '1d', label: '일간' }, { key: '1w', label: '주간' }]
let previousFocus: HTMLElement | null = null
function onClosed() {
  if (dialog.value?.open) return
  emit('dismiss')
  if (document.querySelector('dialog[open], [aria-modal="true"]')) return
  const target = previousFocus?.isConnected && !previousFocus.matches(':disabled') ? previousFocus : props.returnFocus
  if (target?.isConnected && !target.matches(':disabled')) target.focus({ preventScroll: true })
}
watch(() => props.open, async open => {
  await nextTick()
  const el = dialog.value
  if (!el) return
  if (!props.open) { if (el.open) el.close(); return }
  if (!open || el.open) return
  // Never steal focus from an existing AI conversation or another modal.
  const other = document.querySelector('dialog[open], [aria-modal="true"]')
  if (other && other !== el) { emit('dismiss'); return }
  previousFocus = document.activeElement instanceof HTMLElement && document.activeElement !== document.body ? document.activeElement : null
  el.showModal()
}, { immediate: true })
onBeforeUnmount(() => { if (dialog.value?.open) dialog.value.close() })
</script>

<template>
  <Teleport to="body">
    <dialog ref="dialog" class="rule-refresh-dialog" :aria-labelledby="titleId" :aria-describedby="descriptionId" @cancel.prevent="emit('dismiss')" @close="onClosed">
      <button class="rule-refresh-close" type="button" aria-label="갱신 안내 닫기" autofocus @click="emit('dismiss')">×</button>
      <div class="rule-refresh-heading"><span class="rule-refresh-spinner" aria-hidden="true"></span><span class="rule-refresh-eyebrow">{{ asset }} · {{ provider === 'UPBIT' ? 'Upbit' : 'Binance' }} · {{ symbol }}</span></div>
      <h2 :id="titleId">{{ asset }} 분석 자료 갱신 중</h2>
      <p :id="descriptionId" class="rule-refresh-description" role="status">{{ collecting ? '거래소의 최신 마감 데이터를 확인하고 있어요. 갱신이 끝나면 이 창은 자동으로 닫혀요.' : '분석 결과와 데이터 상태를 불러오고 있어요. 잠시만 기다려 주세요.' }}</p>
      <section v-if="source" class="rule-refresh-counts" aria-label="현재 보관한 마감 봉">
        <p>현재 보관한 마감 봉</p>
        <dl><div v-for="period in periods" :key="period.key"><dt>{{ period.label }}</dt><dd>{{ source.candleCounts[period.key] ?? 0 }}<small>개</small></dd></div></dl>
      </section>
      <p class="rule-refresh-note">{{ source ? '표시된 개수는 완료율이 아니에요. 갱신 후에도 상장 이력이 짧은 종목의 주간 분석은 이력 부족으로 남을 수 있어요.' : '자료 갱신과 분석에 필요한 과거 이력 확보는 달라요. 부족한 이력을 임의로 채우지 않아요.' }}</p>
      <footer><button type="button" class="rule-refresh-dismiss" @click="emit('dismiss')">기다리지 않고 화면 보기</button><small>창을 닫아도 서버에서 시작한 수집은 계속돼요.</small></footer>
    </dialog>
  </Teleport>
</template>

<style scoped>
:global(html:has(.rule-refresh-dialog[open])){overflow:hidden}
.rule-refresh-dialog{box-sizing:border-box;width:min(480px,calc(100vw - 32px));max-width:none;max-height:calc(100dvh - 32px);padding:28px;border:1px solid #446d59;border-radius:20px;background:#0e211a;color:#e8f2ed;box-shadow:0 24px 90px #0008;overflow:auto;font-family:inherit}
.rule-refresh-dialog::backdrop{background:rgba(2,12,8,.76);backdrop-filter:blur(4px)}
.rule-refresh-close{position:absolute;right:14px;top:12px;width:34px;height:34px;padding:0;display:grid;place-items:center;border:1px solid #335443;border-radius:9px;background:#142c21;color:#cde4d7;font-size:25px;line-height:1;cursor:pointer}
.rule-refresh-heading{display:flex;align-items:center;gap:10px;padding-right:28px;margin-bottom:18px}.rule-refresh-eyebrow{font-size:12px;line-height:1.6;font-weight:650;color:#92dcb4;overflow-wrap:anywhere}
.rule-refresh-spinner{width:22px;height:22px;box-sizing:border-box;flex:none;border:2px solid #325842;border-top-color:#87f2b8;border-radius:50%;animation:rule-refresh-spin 1s linear infinite}
.rule-refresh-dialog h2{margin:0 0 10px;font-size:24px;line-height:1.45;letter-spacing:-.025em;overflow-wrap:anywhere}.rule-refresh-description{margin:0;color:#c0d5c9;font-size:14px;line-height:1.75}
.rule-refresh-counts{margin:20px 0 12px;padding:14px 16px;border:1px solid #314d3d;border-radius:12px;background:#10271c}.rule-refresh-counts p{margin:0 0 10px;color:#adc9b9;font-size:12px}.rule-refresh-counts dl{display:grid;grid-template-columns:repeat(3,minmax(0,1fr));margin:0;gap:12px}.rule-refresh-counts dt{color:#b6cec0;font-size:12px}.rule-refresh-counts dd{margin:3px 0 0;color:#e3f6eb;font-size:24px;font-weight:700;font-variant-numeric:tabular-nums}.rule-refresh-counts small{margin-left:4px;font-size:12px;font-weight:400;color:#adc9b9}
.rule-refresh-note{margin:12px 0 20px;font-size:12px;line-height:1.75;color:#9fb9aa}.rule-refresh-dialog footer{display:grid;gap:10px}.rule-refresh-dismiss{width:100%;padding:11px 14px;border:1px solid #529b75;border-radius:10px;background:#183a29;color:#9ef5c1;font:inherit;font-size:14px;font-weight:650;cursor:pointer}.rule-refresh-dialog footer small{color:#9fb9aa;font-size:11px;text-align:center;line-height:1.6}.rule-refresh-dialog button:focus-visible{outline:2px solid #9ef5c1;outline-offset:3px}
@keyframes rule-refresh-spin{to{transform:rotate(360deg)}}
@media(prefers-reduced-motion:reduce){.rule-refresh-spinner{animation:none;border-top-color:#b7ffd3}}
@media(max-width:480px){.rule-refresh-dialog{padding:24px 20px;border-radius:16px}.rule-refresh-dialog h2{font-size:22px}}
</style>
