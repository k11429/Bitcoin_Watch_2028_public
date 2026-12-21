import test from 'node:test'
import assert from 'node:assert/strict'
import { readFile } from 'node:fs/promises'
import { createServer } from 'vite'
import { computed, createSSRApp, provide } from 'vue'
import { renderToString } from 'vue/server-renderer'
import { assistantAccountKey } from '../src/assistant.ts'
test('AI 질문 진입점과 전송·근거·임시보관 고지를 렌더링한다', async () => {
  const server = await createServer({ server: { middlewareMode: true, hmr: false }, appType: 'custom', logLevel: 'error' })
  try {
    const { default: Launcher } = await server.ssrLoadModule('/src/components/AssistantLauncher.vue')
    const Root = { components: { Launcher }, setup() { provide(assistantAccountKey, computed(() => 12)) }, template: `<Launcher context-id="${'236b2d06-3441-4a92-bfd8-7aa496eea6cc'}" />` }
    const html = await renderToString(createSSRApp(Root))
    assert.ok(html.includes('AI에게 질문'))
    const source = await readFile(new URL('../src/components/AssistantLauncher.vue', import.meta.url), 'utf8')
    for (const word of ['읽기 전용', 'OpenAI로 전송', '30분', '근거']) assert.ok(source.includes(word), word)
    for (const className of ['assistant-profile', 'assistant-bubble--user', 'assistant-bubble--assistant', 'assistant-input-shell']) assert.ok(source.includes(className), className)
    for (const word of ['규칙 비교와 AI 해설', '추세 방향 규칙', '매매 시점 규칙', '횡보장 반등 규칙']) assert.ok(source.includes(word), word)
    assert.doesNotMatch(source, /기존 추세|신규 시점|기존·신규 규칙/)
    assert.match(source, /ACCOUNT_CHANGED/); assert.match(source, /controller\?\.abort\(\)/); assert.match(source, /createRequestId\(\)/)
  } finally { await server.close() }
})
