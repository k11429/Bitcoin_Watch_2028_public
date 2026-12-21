<script setup lang="ts">
import { onUnmounted, ref } from 'vue'
import { marketRefreshMessage, requestMarketRefresh } from '../marketRefresh'
const pending = ref(false)
const message = ref('')
let active = true
let controller: AbortController | undefined
async function refresh() {
  if (pending.value) return
  pending.value = true; message.value = ''
  controller = new AbortController()
  const result = await requestMarketRefresh(fetch, controller.signal)
  if (!active) return
  message.value = marketRefreshMessage(result); pending.value = false
}
onUnmounted(() => { active = false; controller?.abort() })
</script>

<template>
  <div class="market-refresh-control">
    <button type="button" :disabled="pending" @click="refresh">{{ pending ? '갱신 요청 중…' : '시장 데이터 수동 갱신' }}</button>
    <p v-if="message" role="status">{{ message }}</p>
    <p>수동 갱신은 15분에 한 번 가능해요. 현재값을 새로 받아도 7일·30일 비교 이력이 바로 생기지는 않아요.</p>
  </div>
</template>

<style scoped>
.market-refresh-control { margin-top: 8px; font-size: .8125rem; line-height: 1.6; color: var(--muted); }
button { border: 1px solid var(--line); border-radius: 5px; padding: 6px 10px; background: transparent; color: var(--mint); font: inherit; cursor: pointer; }
button:disabled { opacity: .6; cursor: wait; }
button:focus-visible { outline: 2px solid var(--mint); outline-offset: 2px; }
p { margin: 5px 0 0; overflow-wrap: anywhere; word-break: keep-all; }
</style>
