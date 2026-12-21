import { onMounted, onUnmounted, ref } from 'vue'
import type { DynamicsReport } from './indicatorDynamics'
import type { RecoveryReport } from './historyRecovery'

const report = ref<DynamicsReport | null>(null)
const failed = ref(false)
const recovery = ref<RecoveryReport | null>(null)
const recoveryFailed = ref(false)
let users = 0
let timer: number | undefined
let request = 0
async function load() {
  const id = ++request
  void loadRecovery(id)
  try {
    const response = await fetch('/api/v1/market/history/dynamics')
    if (!response.ok) throw new Error()
    const result = await response.json() as DynamicsReport
    if (users > 0 && id === request) { report.value = result; failed.value = false }
  } catch { if (users > 0 && id === request) { report.value = null; failed.value = true } }
}
async function loadRecovery(id: number) {
  try {
    const response = await fetch('/api/v1/market/history/recovery')
    if (!response.ok) throw new Error()
    const result = await response.json() as RecoveryReport
    if (users > 0 && id === request) { recovery.value = result; recoveryFailed.value = false }
  } catch { if (users > 0 && id === request) { recovery.value = null; recoveryFailed.value = true } }
}
export function useIndicatorDynamics() {
  onMounted(() => { if (++users === 1) { void load(); timer = window.setInterval(() => { void load() }, 30_000) } })
  onUnmounted(() => { if (--users === 0) { window.clearInterval(timer); request++; report.value = null; failed.value = false; recovery.value = null; recoveryFailed.value = false } })
  return { report, failed, recovery, recoveryFailed }
}
