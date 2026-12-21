<script setup lang="ts">
import { computed, inject, nextTick, onUnmounted, ref, useId, watch } from 'vue'
import { assistantAccountKey, AssistantRequestError, requestAssistant, starterQuestions, assistantQuestion, ruleQuestionPrefix, ruleFocusLabels, ruleTimeframeLabels, hasRangeContext, assistantTimestamp, type AssistantView, type RuleFocus, type RuleTimeframe } from '../assistant'
import AssistantMessageTime from './AssistantMessageTime.vue'
import { AssistantMemory, assistantMemoryKey } from '../assistantMemory'
import { createRequestId } from '../requestId'
const props = defineProps<{ contextId?: string | null; scopeKey?: string; initialQuestion?: string; triggerLabel?: string; initialFocus?: RuleFocus; initialTimeframe?: RuleTimeframe }>()
const account = inject(assistantAccountKey, computed(() => null))
const memory = inject(assistantMemoryKey, new AssistantMemory())
memory.setAccount(account.value)
const dialog = ref<HTMLDialogElement | null>(null)
const input = ref<HTMLTextAreaElement | null>(null)
const view = ref<AssistantView | null>(null)
const question = ref(''), error = ref(''), busy = ref(false), consent = ref(false), frozenId = ref<string | null>(null)
const uncertainRequestId = ref<string | null>(null)
const submittedDraft = ref<string | null>(null), confirmNew = ref(false)
const uid = useId()
let controller: AbortController | undefined, generation = 0, active = false
const changed = computed(() => !!frozenId.value && props.contextId !== frozenId.value)
const pending = computed(() => view.value?.turns.some(t => t.status === 'PENDING') ?? false)
const remaining = computed(() => Math.max(0, (view.value?.maxQuestions ?? 10) - (view.value?.turns.length ?? 0)))
const expired = ref(false)
const focus = ref<RuleFocus>('comparison'), timeframe = ref<RuleTimeframe>('1d')
const comparison = computed(() => view.value?.context.kind === 'RULE_COMPARISON')
const rangeContext = computed(() => hasRangeContext(view.value?.context))
const canOpen = computed(() => account.value != null && (!!props.contextId || !!frozenId.value || !!memory.read(account.value, props.scopeKey ?? uid)))
const questionLimit = computed(() => 1200 - (comparison.value ? ruleQuestionPrefix(focus.value, timeframe.value).length : 0))
const questionTooLong = computed(() => question.value.trim().length > questionLimit.value)
function remember(scope = props.scopeKey ?? uid) {
  if (account.value == null || !frozenId.value) return
  memory.save(account.value, scope, { id: frozenId.value, view: view.value, question: question.value, consent: consent.value,
    uncertainRequestId: uncertainRequestId.value, submittedDraft: submittedDraft.value, focus: focus.value, timeframe: timeframe.value, expired: expired.value })
}
async function load(message?: { requestId: string; question: string; consent: boolean }) {
  if (account.value == null || !frozenId.value || busy.value) return
  const id = ++generation, owner = account.value, context = frozenId.value
  controller?.abort(); const task = new AbortController(); controller = task
  const timeout = setTimeout(() => task.abort(), message ? 50_000 : 15_000)
  busy.value = true; error.value = ''
  try {
    const result = await requestAssistant(owner, context, task.signal, message)
    if (!active || id !== generation || owner !== account.value) return
    view.value = result; expired.value = Date.parse(result.expiresAt) <= Date.now()
    if (uncertainRequestId.value) {
      const uncertain = result.turns.find(turn => turn.requestId === uncertainRequestId.value)
      if (uncertain && question.value === submittedDraft.value) question.value = ''
      if (!uncertain || uncertain.status !== 'PENDING') uncertainRequestId.value = null
      if (!uncertainRequestId.value) submittedDraft.value = null
    }
    if (message) question.value = ''
    await nextTick()
    if (message) dialog.value?.querySelector('.assistant-turn:last-of-type')?.scrollIntoView({ block: 'start' })
  } catch (e) {
    if (!active || id !== generation) return
    if (e instanceof AssistantRequestError && e.code === 'ACCOUNT_CHANGED') { memory.clear(); view.value = null; frozenId.value = null; question.value = ''; consent.value = false; expired.value = true; uncertainRequestId.value = null; submittedDraft.value = null }
    if (e instanceof AssistantRequestError && e.code === 'CONTEXT_UNAVAILABLE') expired.value = true
    error.value = e instanceof Error && e.name !== 'AbortError' && e.message !== 'INVALID_RESPONSE' ? e.message : '해설을 확인하지 못했어요. 다시 확인해 주세요.'
    if (e instanceof Error && e.name === 'AbortError' && message) error.value = '답변 수신이 늦어졌어요. 이미 전송됐을 수 있으니 “답변 상태 확인”을 눌러 주세요. 자동 재전송하지 않아요.'
  } finally { clearTimeout(timeout); if (active && id === generation) busy.value = false }
}
async function open(options?: { focus?: RuleFocus; timeframe?: RuleTimeframe }) {
  if (account.value == null || active) return
  const saved = memory.read(account.value, props.scopeKey ?? uid)
  if (saved) {
    frozenId.value = saved.id; view.value = saved.view; question.value = saved.question; consent.value = saved.consent
    uncertainRequestId.value = saved.uncertainRequestId; submittedDraft.value = saved.submittedDraft
    focus.value = saved.focus; timeframe.value = saved.timeframe
    expired.value = saved.expired || (!!saved.view && Date.parse(saved.view.expiresAt) <= Date.now())
  } else if (!frozenId.value) {
    if (!props.contextId) return
    frozenId.value = props.contextId; question.value = props.initialQuestion ?? ''
    focus.value = options?.focus ?? props.initialFocus ?? 'comparison'; timeframe.value = options?.timeframe ?? props.initialTimeframe ?? '1d'
  }
  if (!pending.value && !uncertainRequestId.value) {
    focus.value = options?.focus ?? focus.value; timeframe.value = options?.timeframe ?? timeframe.value
  }
  active = true; error.value = ''; confirmNew.value = false
  dialog.value?.showModal()
  // Closing is not a new conversation, even after the dashboard receives a new Context ID.
  if (!expired.value) await load()
}
function stop() { active = false; generation++; controller?.abort(); busy.value = false; dialog.value?.close(); confirmNew.value = false }
function close() { remember(); stop() }
function reset() { stop(); view.value = null; question.value = ''; frozenId.value = null; consent.value = false; uncertainRequestId.value = null; submittedDraft.value = null; expired.value = false; error.value = '' }
async function startNew() {
  if (!confirmNew.value || busy.value || pending.value || uncertainRequestId.value || !props.contextId || props.contextId === frozenId.value) return
  reset(); frozenId.value = props.contextId; question.value = props.initialQuestion ?? ''
  focus.value = props.initialFocus ?? 'comparison'; timeframe.value = props.initialTimeframe ?? '1d'
  remember(); await open()
}
async function send() {
  if (!active || account.value == null || !frozenId.value || !question.value.trim() || !consent.value || !view.value?.configured || !remaining.value || pending.value || expired.value || busy.value || uncertainRequestId.value || questionTooLong.value) return
  if (Date.parse(view.value.expiresAt) <= Date.now()) { expired.value = true; return }
  let outgoing: string, requestId: string
  error.value = ''
  try {
    outgoing = assistantQuestion(question.value, view.value.context.kind, focus.value, timeframe.value)
    requestId = createRequestId()
  } catch (failure) {
    error.value = failure instanceof Error ? failure.message : '질문 전송을 준비하지 못했어요. 질문은 아직 전송되지 않았어요.'
    return
  }
  uncertainRequestId.value = requestId; submittedDraft.value = question.value
  await load({ requestId, question: outgoing, consent: consent.value })
}
function showFact(id: string) {
  const facts = dialog.value?.querySelector<HTMLDetailsElement>('.assistant-facts')
  if (facts) facts.open = true
  const fact = document.getElementById(`${uid}-${id}`) as HTMLDetailsElement | null
  if (fact) { fact.open = true; fact.scrollIntoView({ block: 'nearest', behavior: 'smooth' }); fact.querySelector('summary')?.focus() }
}
watch(account, owner => { memory.setAccount(owner); reset() }, { flush: 'sync' })
watch(() => props.scopeKey, (_, previous) => { remember(previous ?? uid); reset() }, { flush: 'sync' })
onUnmounted(close)
defineExpose({ open, canOpen })
</script>

<template>
  <button class="assistant-trigger" type="button" :disabled="!canOpen" aria-haspopup="dialog" @click="open()"><span aria-hidden="true">✦</span> {{ triggerLabel ?? 'AI에게 질문' }}</button>
  <Teleport to="body">
    <dialog ref="dialog" class="assistant-dialog" :aria-labelledby="`${uid}-title`" @cancel.prevent="close" @click.stop>
      <header class="assistant-heading">
        <div class="assistant-profile">
          <span class="assistant-avatar assistant-avatar--header" aria-hidden="true">✦</span>
          <div>
            <span class="assistant-presence"><i aria-hidden="true"></i> OpenAI 해설 · 읽기 전용</span>
            <h2 :id="`${uid}-title`">{{ comparison ? '규칙 비교와 AI 해설' : view?.context.title ?? '분석을 함께 읽어볼까요?' }}</h2>
          </div>
        </div>
        <button class="assistant-close" type="button" aria-label="AI 해설 닫기" @click="close"><span aria-hidden="true">×</span></button>
      </header>
      <section v-if="comparison" class="assistant-focus-panel" aria-label="다음 질문의 기준">
        <div class="assistant-focus-tabs" role="group" aria-label="질문 관점">
          <button v-for="(label, key) in ruleFocusLabels" :key="key" type="button" :aria-pressed="focus === key" :disabled="busy || pending || !!uncertainRequestId || key === 'range' && !rangeContext" @click="focus = key">{{ label }}</button>
        </div>
        <div class="assistant-focus-period"><label :for="`${uid}-period`">질문 기준 기간</label><select :id="`${uid}-period`" v-model="timeframe" :disabled="busy || pending || !!uncertainRequestId"><option v-for="(label, key) in ruleTimeframeLabels" :key="key" :value="key">{{ label }}</option></select><span>다음 질문부터 적용</span></div>
      </section>
      <div class="assistant-body">
        <div v-if="expired" class="assistant-system-message assistant-warning" role="status"><span aria-hidden="true">!</span><p>이 분석의 추가 질문 기간이 끝났어요. 이 페이지에 남아 있는 대화는 계속 읽을 수 있어요. 새로고침하면 이 화면 기록은 사라져요.</p></div>
        <section v-if="changed && contextId" class="assistant-resume" aria-label="대화 유지 및 새 분석">
          <p>기존 대화를 이어 보고 있어요. 최신 분석으로 바꾸려면 새 대화를 시작해 주세요.</p>
          <button v-if="!confirmNew" type="button" :disabled="busy || pending || !!uncertainRequestId" @click="confirmNew = true">새 분석으로 시작</button>
          <template v-else><p>현재 대화의 화면 기록과 작성 중인 질문을 비우고 새 분석으로 시작할까요? 이전 대화는 다시 열 수 없어요.</p><button type="button" @click="confirmNew = false">기존 대화 유지</button><button type="button" @click="startNew">비우고 새로 시작</button></template>
        </section>
        <div v-if="error" class="assistant-system-message assistant-warning" role="alert"><span aria-hidden="true">!</span><p>{{ error }}</p></div>
        <div v-if="busy && !view" class="assistant-loading" role="status"><span class="assistant-avatar" aria-hidden="true">✦</span><div><strong>분석 연결 중</strong><p>화면에 표시된 근거를 대화에 연결하고 있어요.</p></div></div>
        <template v-if="view">
          <div class="assistant-day-divider" aria-hidden="true"><span>이 분석을 기준으로 대화해요</span></div>
          <section class="assistant-context" aria-label="대화의 기준 분석">
            <div><span>고정 분석</span><strong>{{ view.context.market }} · {{ view.context.timeframe }}</strong></div>
            <p>분석 기준 시각 <time :datetime="view.context.asOf">{{ assistantTimestamp(view.context.asOf) }}</time> · {{ view.context.ruleVersion }}</p>
            <p>{{ changed ? '화면이 갱신돼도 이 대화는 위 분석에 고정돼요.' : '대화 중에는 이 분석을 기준으로 설명해요.' }}</p>
            <p v-if="comparison">근거 범위: 추세 방향 규칙 + 매매 시점 규칙{{rangeContext?' + 횡보장 반등 규칙':''}} · 4시간·일간·주간 전체<br>질문 기간·관점을 바꿔도 분석 시각은 그대로예요.<template v-if="!rangeContext"><br>이 고정 대화에는 횡보장 반등 근거가 없어요. 새 서버 적용 후 새 분석으로 시작하면 함께 확인할 수 있어요.</template></p>
          </section>
          <div class="assistant-message-row assistant-message-row--assistant assistant-welcome">
            <span class="assistant-avatar" aria-hidden="true">✦</span>
            <div class="assistant-message-stack">
              <small class="assistant-speaker">BTC Watch AI</small>
              <div class="assistant-bubble assistant-bubble--assistant assistant-guide"><strong>{{ comparison ? '규칙의 역할과 조건을 함께 설명해요' : '먼저 알아두면 좋아요' }}</strong><template v-if="comparison"><p><b>추세 방향 규칙</b>은 흐름의 방향, <b>매매 시점 규칙</b>은 진입·축소 조건과 대기 사유를 살펴요.</p><p v-if="rangeContext"><b>횡보장 반등 규칙</b>은 박스 조건과 하단 회복을 따로 살펴요. 별도 점수는 없고, 추세 혼재를 횡보로 간주하지 않아요.</p><p>점수는 승률이 아니며 규칙을 다수결로 합치지 않아요. 현재 분석 근거를 비교하며, 개인 보유 현황과 백테스트 결과는 이 대화에 포함되지 않아요.</p></template><template v-else><p>{{ view.context.guides[0] }}</p><p>{{ view.context.guides[1] }}</p></template></div>
            </div>
          </div>
          <div v-if="!view.configured" class="assistant-system-message assistant-warning"><span aria-hidden="true">!</span><p>OpenAI 연결 설정이 필요해요. 아직 AI 답변을 생성하거나 외부로 질문을 전송하지 않아요. 아래의 계산 기준·실제 분석 근거는 볼 수 있어요.</p></div>
          <div class="assistant-suggestions" aria-label="질문 예시"><span>{{ comparison ? ruleTimeframeLabels[timeframe] + ' · ' + ruleFocusLabels[focus] + ' 질문 예시' : '빠르게 물어보기' }}</span><button v-for="item in starterQuestions(view.context.kind, focus)" :key="item" type="button" :disabled="busy" @click="question = item; input?.focus()">{{ item }} <i aria-hidden="true">→</i></button></div>
          <section class="assistant-conversation" aria-label="질문과 답변" aria-live="polite" :aria-busy="busy">
            <article v-for="turn in view.turns" :key="turn.requestId" class="assistant-turn">
              <div class="assistant-message-row assistant-message-row--user"><div class="assistant-message-stack"><small class="assistant-speaker">나</small><p class="assistant-bubble assistant-bubble--user assistant-question">{{ turn.question }}</p><AssistantMessageTime :turn="turn" side="question" /></div></div>
              <div class="assistant-message-row assistant-message-row--assistant">
                <span class="assistant-avatar" aria-hidden="true">✦</span>
                <div class="assistant-message-stack">
                  <small class="assistant-speaker">BTC Watch AI · {{ turn.status === 'FAILED' ? '답변 미완료' : '근거 기반 해설' }}</small>
                  <div class="assistant-bubble assistant-bubble--assistant assistant-answer" :class="{ 'assistant-warning': turn.status === 'FAILED' }">
                    <p v-if="turn.status === 'PENDING'">답변을 작성 중이에요. 잠시 후 상태를 확인해 주세요.</p>
                    <p v-for="(paragraph, index) in turn.answer.split(/\n\s*\n/).filter(Boolean)" :key="index">{{ paragraph }}</p>
                    <div v-if="turn.evidenceIds.length" class="assistant-references"><button v-for="id in turn.evidenceIds" :key="id" type="button" @click="showFact(id)">[{{ id }}] 근거 보기</button></div>
                  </div>
                  <AssistantMessageTime :turn="turn" side="answer" />
                </div>
              </div>
            </article>
            <div v-if="busy && view" class="assistant-message-row assistant-message-row--assistant" role="status"><span class="assistant-avatar" aria-hidden="true">✦</span><div class="assistant-message-stack"><small class="assistant-speaker">BTC Watch AI</small><div class="assistant-typing"><i></i><i></i><i></i><span>분석 근거를 읽고 답변하고 있어요…</span></div></div></div>
          </section>
          <details class="assistant-facts"><summary><span aria-hidden="true">▣</span> 계산 기준 · 실제 분석 근거 {{ view.context.facts.length }}개 <i aria-hidden="true">⌄</i></summary><p v-for="guide in view.context.guides.slice(comparison ? 0 : 2)" :key="guide">{{ guide }}</p><details v-for="fact in view.context.facts" :id="`${uid}-${fact.id}`" :key="fact.id"><summary>[{{ fact.id }}] {{ fact.label }}</summary><p>{{ fact.text }}</p></details></details>
          <p class="assistant-limit"><span aria-hidden="true">ⓘ</span> AI 설명에는 오류가 있을 수 있어요. 근거 번호는 자료 연결이며 답변의 정확성을 보증하지 않아요. 매매 추천·주문 기능은 없어요.</p>
        </template>
      </div>
      <form class="assistant-composer" @submit.prevent="send">
        <div class="assistant-composer-meta"><strong>궁금한 내용을 물어보세요</strong><div><button type="button" :disabled="busy || expired" @click="load()">{{ uncertainRequestId ? '전송 결과 확인' : '답변 상태 확인' }}</button><span>{{ remaining }}회 남음</span></div></div>
        <p v-if="comparison" class="assistant-question-scope">함께 전송할 질문 기준: <strong>{{ ruleTimeframeLabels[timeframe] }} · {{ ruleFocusLabels[focus] }}</strong><span>{{ question.trim().length }} / {{ questionLimit }}자</span></p>
        <p v-if="questionTooLong" class="assistant-length-warning" role="alert">선택한 질문 기준을 포함하면 1,200자를 넘어요. 질문을 조금 줄여 주세요.</p>
        <div class="assistant-input-shell"><label class="assistant-visually-hidden" :for="`${uid}-question`">궁금한 내용을 물어보세요</label><textarea :id="`${uid}-question`" ref="input" v-model="question" :maxlength="questionLimit" rows="2" :placeholder="comparison ? '예: 추세 방향은 상승인데 매매 시점은 왜 대기야?' : '예: 점수가 높은데 왜 관망으로 나와?'" :disabled="busy || expired || !view?.configured" /><button class="assistant-send" type="submit" :aria-label="busy ? '답변 작성 중' : '질문 보내기'" :disabled="busy || pending || !!uncertainRequestId || expired || !view?.configured || !consent || !question.trim() || !remaining || questionTooLong"><span>{{ busy ? '답변 중' : '보내기' }}</span><i aria-hidden="true">↑</i></button></div>
        <label class="assistant-consent"><input v-model="consent" type="checkbox" :disabled="busy || !view?.configured"><span>{{ comparison ? '질문·최근 대화와 고정 분석의 추세 방향·매매 시점'+(rangeContext?'·횡보장 반등':'')+' 규칙 근거(4시간·일간·주간)를 OpenAI로 전송하는 데 동의해요.' : '질문·최근 대화와 위 분석 근거를 OpenAI로 전송하는 데 동의해요.' }} 비밀번호·API 키·개인정보는 입력하지 마세요.</span></label>
        <small class="assistant-retention">X·ESC는 창만 닫아요. 다시 열면 대화와 작성 중인 질문을 유지해요. 페이지 새로고침·로그아웃 시 화면 기록은 사라져요. 서버의 추가 질문 연결은 시작 후 30분 또는 재시작 시 종료돼요. 닫아도 전송된 요청의 사용료가 발생할 수 있어요.</small>
      </form>
    </dialog>
  </Teleport>
</template>

<style scoped>
:global(html:has(.assistant-dialog[open])) { overflow: hidden; }
/* Messenger-style assistant surface. */
.assistant-trigger { display: inline-flex; align-items: center; gap: 6px; width: fit-content; padding: 7px 12px !important; border: 1px solid #508d73 !important; border-radius: 999px; color: #b1ffdc !important; background: #173b2c !important; cursor: pointer; font: inherit; font-size: .85rem !important; line-height: 1.35; white-space: nowrap; }
.assistant-trigger>span { color: #8cf0bc; font-size: 11px; }
.assistant-dialog { box-sizing: border-box; max-width: 100vw; width: min(540px, calc(100vw - 28px)); height: min(840px, calc(100dvh - 28px)); max-height: calc(100dvh - 28px); margin: 14px 14px 14px auto; padding: 0; overflow: hidden; border: 1px solid rgba(139,224,181,.38); border-radius: 22px; color: #e9f4ee; background: #091a14; box-shadow: 0 28px 90px #000c, 0 0 0 1px rgba(109,232,168,.06) inset; font-size: 15px; line-height: 1.62; }
.assistant-dialog[open] { display: flex; flex-direction: column; }
.assistant-resume { margin-bottom: 12px; padding: 10px 12px; border: 1px solid #345345; border-radius: 10px; color: #b9d1c3; font-size: 12px; }
.assistant-resume p { margin: 0 0 6px; }
.assistant-resume button { margin: 3px 8px 0 0; padding: 5px 8px; border: 1px solid #508d73; border-radius: 6px; color: #c8ffe3; background: #173b2c; font: inherit; }
.assistant-focus-panel { flex: none; padding: 10px 16px; border-bottom: 1px solid rgba(179,232,204,.16); background: #10291f; }
.assistant-focus-tabs { display: grid; grid-template-columns: repeat(3,minmax(0,1fr)); gap: 6px; }
.assistant-focus-tabs button { padding: 7px 5px; border: 1px solid #345345; border-radius: 8px; color: #adc7b9; background: #0d2119; font-size: 12px; }
.assistant-focus-tabs button[aria-pressed=true] { color: #c8ffe3; border-color: #80d4a6; background: #24533d; font-weight: 700; }
.assistant-focus-period { display: flex; align-items: center; flex-wrap: wrap; gap: 9px; margin-top: 9px; color: #aac6b7; font-size: 11px; }
.assistant-focus-period select { padding: 3px 22px 3px 9px; border: 1px solid #426650; border-radius: 6px; color: #e3f6ec; background: #10251b; font: inherit; font-size: 12px; }
.assistant-focus-period span { margin-left: auto; }
.assistant-question-scope { display: flex; flex-wrap: wrap; gap: 4px; margin: 0 0 7px; color: #9cbcab; font-size: 11px; }
.assistant-question-scope strong { color: #c3e8d4; font-weight: 500; }
.assistant-question-scope span { margin-left: auto; }
.assistant-length-warning { margin: 0 0 6px; color: #ffc296; font-size: 12px; }
.assistant-dialog::backdrop { background: rgba(0,8,5,.72); backdrop-filter: blur(2px); }
.assistant-heading { display: flex; flex: none; min-height: 82px; align-items: center; justify-content: space-between; gap: 12px; padding: 14px 16px; border-bottom: 1px solid rgba(179,232,204,.16); background: radial-gradient(circle at 8% 0,rgba(118,240,179,.17),transparent 45%),linear-gradient(135deg,#15382b,#0d281e); }
.assistant-profile { display: flex; min-width: 0; align-items: center; gap: 11px; }
.assistant-avatar { display: grid; flex: none; width: 30px; height: 30px; place-items: center; border: 1px solid rgba(150,255,204,.54); border-radius: 50%; color: #caffdf; background: linear-gradient(145deg,#277251,#164733); box-shadow: 0 4px 14px rgba(0,0,0,.22); font-size: 11px; line-height: 1; }
.assistant-heading .assistant-avatar--header { width: 42px; height: 42px; color: #caffdf; box-shadow: 0 0 0 4px rgba(114,238,174,.08),0 5px 16px rgba(0,0,0,.26); font-size: 15px; }
.assistant-heading .assistant-presence { display: flex; align-items: center; gap: 6px; color: #b8d2c5; font-size: 12px; line-height: 1.25; }
.assistant-presence i { width: 7px; height: 7px; border-radius: 50%; background: #76efae; box-shadow: 0 0 0 3px rgba(118,239,174,.11); }
.assistant-heading h2 { overflow: hidden; margin: 4px 0 0; color: #f2fbf6; font-size: 19px; font-weight: 700; letter-spacing: -.02em; line-height: 1.35; text-overflow: ellipsis; white-space: nowrap; }
.assistant-heading .assistant-close { display: grid; flex: none; width: 38px; height: 38px; place-items: center; padding: 0; border: 1px solid rgba(192,229,210,.18); border-radius: 50%; color: #dcebe4; background: rgba(5,18,12,.25); font-size: 27px; line-height: 1; }
.assistant-heading .assistant-close:hover { border-color: rgba(152,244,197,.5); background: rgba(92,188,139,.12); }
.assistant-body { flex: 1; min-height: 0; overflow-y: auto; padding: 14px 16px 18px; background: radial-gradient(circle,rgba(129,220,175,.055) 1px,transparent 1.2px) 0 0/18px 18px,#091a14; scrollbar-color: rgba(137,190,162,.46) transparent; scrollbar-gutter: stable; overscroll-behavior: contain; }
.assistant-body p { margin: 6px 0 12px; }
.assistant-day-divider { display: flex; align-items: center; gap: 9px; margin: 2px 0 12px; color: #8fa99c; font-size: 11px; text-align: center; }
.assistant-day-divider::before, .assistant-day-divider::after { height: 1px; background: rgba(177,221,199,.14); content: ''; flex: 1; }
.assistant-day-divider span { white-space: nowrap; }
.assistant-context { margin-bottom: 17px; padding: 11px 13px; border: 1px solid rgba(128,211,168,.22); border-radius: 13px; color: #b7cdc2; background: rgba(18,49,37,.74); box-shadow: 0 8px 24px rgba(0,0,0,.12); font-size: 12px; }
.assistant-context>div { display: flex; align-items: center; justify-content: space-between; gap: 10px; margin-bottom: 4px; }
.assistant-context>div>span { padding: 2px 7px; border-radius: 999px; color: #8ceab8; background: rgba(97,205,151,.12); font-size: 11px; white-space: nowrap; }
.assistant-context strong { overflow: hidden; color: #e2f6ec; font-size: 13px; text-overflow: ellipsis; white-space: nowrap; }
.assistant-context p { margin: 2px 0; }
.assistant-message-row { display: flex; align-items: flex-start; gap: 8px; width: 100%; }
.assistant-message-row--user { justify-content: flex-end; }
.assistant-message-stack { display: flex; min-width: 0; max-width: calc(100% - 38px); flex-direction: column; align-items: flex-start; }
.assistant-message-row--user .assistant-message-stack { max-width: 84%; align-items: flex-end; }
.assistant-dialog .assistant-speaker { margin: 0 3px 4px; color: #9db8aa; font-size: 11px; line-height: 1.3; }
.assistant-bubble { position: relative; margin: 0; padding: 11px 13px; border-radius: 4px 16px 16px; box-shadow: 0 7px 22px rgba(0,0,0,.12); }
.assistant-bubble--assistant { border: 1px solid rgba(168,216,192,.18); color: #dcebe3; background: #142d23; }
.assistant-bubble--user { border: 1px solid rgba(154,244,198,.24); border-radius: 16px 4px 16px 16px; color: #f3fff8; background: linear-gradient(145deg,#286247,#20523d); }
.assistant-guide { margin: 0; font-size: 14px; }
.assistant-guide strong { display: block; margin-bottom: 6px; color: #a7f2ca; }
.assistant-guide p:last-child, .assistant-answer p:last-of-type { margin-bottom: 2px; }
.assistant-suggestions { display: flex; flex-wrap: wrap; gap: 7px; margin: 13px 0 20px 38px; }
.assistant-suggestions>span { width: 100%; color: #91aa9d; font-size: 11px; }
.assistant-dialog button { cursor: pointer; font-family: inherit; }
.assistant-suggestions button { display: inline-flex; align-items: center; gap: 6px; padding: 7px 10px; border-color: rgba(113,212,161,.28); border-radius: 999px; color: #bce9d2; background: rgba(17,44,33,.82); font-size: 12px; }
.assistant-suggestions button:hover:not(:disabled) { border-color: rgba(126,237,182,.58); color: #dcf8e9; background: rgba(35,79,59,.88); }
.assistant-suggestions button i { color: #75dca6; font-size: 13px; font-style: normal; }
.assistant-conversation { display: grid; gap: 19px; }
.assistant-turn { display: grid; gap: 13px; margin: 0; }
.assistant-question { margin: 0 !important; padding: 11px 13px; border-radius: 16px 4px 16px 16px; background: linear-gradient(145deg,#286247,#20523d); white-space: pre-wrap; }
.assistant-answer { padding: 11px 13px; font-size: 14px; }
.assistant-answer p { white-space: pre-wrap; }
.assistant-references { display: flex; flex-wrap: wrap; gap: 6px; margin-top: 10px; padding-top: 9px; border-top: 1px solid rgba(171,218,194,.13); }
.assistant-references button { padding: 5px 8px; border-color: rgba(128,211,168,.24); border-radius: 8px; color: #aee8ca; background: rgba(4,18,12,.22); font-size: 11px; }
.assistant-typing { display: flex; align-items: center; gap: 4px; min-height: 43px; padding: 10px 14px; border: 1px solid rgba(168,216,192,.18); border-radius: 4px 16px 16px; background: #142d23; }
.assistant-typing i { width: 6px; height: 6px; border-radius: 50%; background: #80dbae; animation: assistant-pulse 1.1s ease-in-out infinite; }
.assistant-typing i:nth-child(2) { animation-delay: .15s; }
.assistant-typing i:nth-child(3) { animation-delay: .3s; }
.assistant-typing span { position: absolute; width: 1px; height: 1px; overflow: hidden; clip: rect(0 0 0 0); }
@keyframes assistant-pulse { 0%,60%,100% { opacity: .35; transform: translateY(0); } 30% { opacity: 1; transform: translateY(-2px); } }
.assistant-facts { margin: 20px 0 14px 38px; padding: 0; border: 1px solid rgba(132,203,167,.23); border-radius: 12px; color: #bfd3c9; background: rgba(12,35,25,.82); font-size: 12px; overflow: hidden; }
.assistant-facts>summary { display: flex; align-items: center; gap: 7px; padding: 10px 12px; color: #a4eac5; list-style: none; cursor: pointer; }
.assistant-facts>summary::-webkit-details-marker { display: none; }
.assistant-facts>summary>i { margin-left: auto; color: #79cfa4; font-style: normal; transition: transform .18s ease; }
.assistant-facts[open]>summary>i { transform: rotate(180deg); }
.assistant-facts>p { padding: 0 12px; }
.assistant-facts>details { margin: 0 12px; padding: 9px 0; border-top: 1px solid rgba(149,208,178,.16); }
.assistant-facts>details summary { color: #a8e3c4; cursor: pointer; }
.assistant-facts p { white-space: pre-wrap; }
.assistant-system-message { display: flex; align-items: flex-start; gap: 8px; margin: 12px 0; padding: 9px 11px; border: 1px solid rgba(246,198,107,.25); border-radius: 11px; color: #f6d995; background: rgba(85,62,22,.2); font-size: 13px; }
.assistant-system-message>span { display: grid; flex: none; width: 19px; height: 19px; place-items: center; border: 1px solid currentColor; border-radius: 50%; font-size: 11px; }
.assistant-system-message p { margin: 0; }
.assistant-system-message.assistant-warning { font-size: 13px; }
.assistant-warning { color: #ffe0a1; font-size: 14px; }
.assistant-loading { display: flex; align-items: center; gap: 10px; margin-top: 14px; padding: 13px; border-radius: 13px; background: #142d23; }
.assistant-loading strong { color: #dff5e9; }
.assistant-loading p { margin: 2px 0 0; color: #a9c2b6; font-size: 13px; }
.assistant-limit { display: flex; gap: 6px; margin: 0 0 2px 38px !important; color: #94aa9f; font-size: 11px; }
.assistant-composer { display: flex; flex: none; flex-direction: column; gap: 8px; padding: 11px 16px 13px; border-top: 1px solid rgba(179,232,204,.16); background: linear-gradient(180deg,#102b20,#0d241b); box-shadow: 0 -10px 28px rgba(0,0,0,.16); }
.assistant-composer-meta { display: flex; align-items: center; justify-content: space-between; gap: 10px; }
.assistant-composer-meta>strong { color: #dcebe4; font-size: 13px; font-weight: 650; }
.assistant-composer-meta>div { display: flex; align-items: center; gap: 8px; }
.assistant-composer-meta button { padding: 0; border: 0; color: #9fceb6; background: transparent; font-size: 11px; text-decoration: underline dotted; text-underline-offset: 3px; }
.assistant-composer-meta span { color: #8fa99c; font-size: 11px; white-space: nowrap; }
.assistant-input-shell { display: flex; align-items: flex-end; gap: 8px; padding: 7px 7px 7px 12px; border: 1px solid rgba(157,213,184,.34); border-radius: 17px; background: #071812; box-shadow: 0 6px 22px rgba(0,0,0,.18) inset; }
.assistant-input-shell:focus-within { border-color: rgba(131,247,188,.72); box-shadow: 0 0 0 3px rgba(131,247,188,.07); }
.assistant-input-shell textarea { width: 100%; min-height: 43px; max-height: 116px; padding: 8px 0; border: 0; border-radius: 0; outline: 0; color: #ecf8f2; background: transparent; resize: none; font: inherit; font-size: 15px; line-height: 1.45; }
.assistant-input-shell textarea::placeholder { color: #728e80; }
.assistant-send { display: flex; flex: none; align-items: center; gap: 6px; min-height: 38px; padding: 0 8px 0 11px; border: 1px solid #8ae6b4; border-radius: 999px; color: #082116; background: #8ae6b4; font-size: 12px; font-weight: 800; }
.assistant-send i { display: grid; width: 22px; height: 22px; place-items: center; border-radius: 50%; color: #dffff0; background: #174e37; font-size: 15px; font-style: normal; }
.assistant-consent { display: flex; align-items: flex-start; gap: 7px; color: #a9beb3; font-size: 11px; line-height: 1.45; }
.assistant-consent input { flex: none; width: 15px; height: 15px; margin: 1px 0; accent-color: #74e2ad; }
.assistant-dialog .assistant-retention { color: #7f998c; font-size: 10px; line-height: 1.4; }
.assistant-visually-hidden { position: absolute; width: 1px; height: 1px; margin: -1px; padding: 0; overflow: hidden; border: 0; clip: rect(0 0 0 0); white-space: nowrap; }
.assistant-dialog :is(p, label, strong, summary) { overflow-wrap: anywhere; word-break: keep-all; }
.assistant-dialog button:disabled, .assistant-trigger:disabled { opacity: .45; cursor: not-allowed; }
.assistant-dialog :focus-visible, .assistant-trigger:focus-visible { outline: 2px solid #9df5c7; outline-offset: 3px; }
@media(max-width:600px) { .assistant-dialog { width: calc(100vw - 12px); height: calc(100dvh - 12px); max-height: calc(100dvh - 12px); margin: 6px; border-radius: 18px; } .assistant-heading, .assistant-body, .assistant-composer { padding-left: 13px; padding-right: 13px; } .assistant-message-row--user .assistant-message-stack { max-width: 90%; } }
@media(max-width:420px) { .assistant-dialog { width: 100vw; height: 100dvh; max-height: 100dvh; margin: 0; border: 0; border-radius: 0; } .assistant-heading { min-height: 74px; } .assistant-heading .assistant-avatar--header { width: 38px; height: 38px; } .assistant-heading h2 { font-size: 17px; } .assistant-suggestions, .assistant-facts, .assistant-limit { margin-left: 0 !important; } .assistant-send>span { position: absolute; width: 1px; height: 1px; overflow: hidden; clip: rect(0 0 0 0); } .assistant-send { width: 38px; padding: 0; justify-content: center; } }
@media(max-height:650px) { .assistant-dialog .assistant-retention { display: none; } .assistant-dialog { height: calc(100dvh - 12px); max-height: calc(100dvh - 12px); margin-block: 6px; } }
@media(prefers-reduced-motion:reduce) { .assistant-typing i, .assistant-facts>summary>i { animation: none; transition: none; } }
</style>
