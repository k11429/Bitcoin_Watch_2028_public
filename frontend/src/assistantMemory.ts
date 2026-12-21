import type { InjectionKey } from 'vue'
import type { AssistantView, RuleFocus, RuleTimeframe } from './assistant.ts'

export interface AssistantDraft {
  id: string
  view: AssistantView | null
  question: string
  consent: boolean
  uncertainRequestId: string | null
  submittedDraft: string | null
  focus: RuleFocus
  timeframe: RuleTimeframe
  expired: boolean
}
/** Page-lifetime memory only. No browser disk storage, credentials or cross-account reuse. */
export class AssistantMemory {
  private owner: number | null = null
  private drafts = new Map<string, AssistantDraft>()
  setAccount(owner: number | null) {
    if (owner !== this.owner) this.drafts.clear()
    this.owner = owner
  }
  clear() { this.drafts.clear() }
  save(owner: number, scope: string, draft: AssistantDraft) {
    if (owner !== this.owner || (draft.view && (draft.view.accountId !== owner || draft.view.id !== draft.id))) return
    this.drafts.set(scope, { ...draft })
  }
  read(owner: number, scope: string) {
    const draft = owner === this.owner ? this.drafts.get(scope) : undefined
    return draft ? { ...draft } : null
  }
}
export const assistantMemoryKey: InjectionKey<AssistantMemory> = Symbol('assistant-memory')
