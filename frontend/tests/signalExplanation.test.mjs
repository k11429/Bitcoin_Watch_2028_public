import test from 'node:test'
import assert from 'node:assert/strict'
import { readFile } from 'node:fs/promises'
import { runInNewContext } from 'node:vm'
import ts from 'typescript'
import { computed, createSSRApp, effectScope, nextTick, reactive, ref, shallowRef, watch } from 'vue'
import { renderToString } from 'vue/server-renderer'
import { createServer } from 'vite'
import vue from '@vitejs/plugin-vue'
import { validSignalExplanation, coverageFormula, signalItemStatus, signalStateLabel, signalRiskMeaning } from '../src/signalExplanation.ts'
import { parseSignal, parseAltSignal } from '../src/researchWorkspace.ts'
import { altSignalFixture, signalAltMarket, signalAt, signalFixture } from './fixtures/signal-explanation.mjs'

test('실제 응답의 다섯 영역 확보율에서 95% 계산식을 만든다', () => {
  const result = parseSignal(signalFixture())
  assert.equal(result.regimeCoveragePercent, 95)
  assert.equal(coverageFormula(result.explanation.coverageAreas), '(100 + 75 + 100 + 100 + 100) ÷ 5 = 95%')
  assert.equal(result.explanation.coverageAreas[1].items.filter(i => i.status === 'EXCLUDED').length, 1)
})

test('같은 95%라도 실제 영역 구성이 다르면 해당 구성을 표시한다', () => {
  const value = signalFixture()
  value.explanation.coverageAreas[1].coveragePercent = 100
  value.explanation.coverageAreas[3].coveragePercent = 75
  assert.equal(coverageFormula(parseSignal(value).explanation.coverageAreas), '(100 + 100 + 100 + 75 + 100) ÷ 5 = 95%')
})

test('확보율 정수 절삭과 불완전한 옛 입력의 계산식 생략을 구분한다', () => {
  const value = signalFixture()
  value.explanation.coverageAreas[1].coveragePercent = 100
  value.explanation.coverageAreas[4].coveragePercent = 66
  value.regimeCoveragePercent = 93
  assert.equal(coverageFormula(parseSignal(value).explanation.coverageAreas), '(100 + 100 + 100 + 100 + 66) ÷ 5 = 93.2% → 93% (소수점 버림)')
  value.explanation.coverageAreas = []
  assert.equal(coverageFormula(parseSignal(value).explanation.coverageAreas), null)
})

test('공동 최저 59점 상한 둘을 함께 표시하고 69점 상한은 추가 차감하지 않는다', () => {
  const { explanation } = parseSignal(signalFixture())
  assert.equal(explanation.scoreCeiling, 59)
  assert.equal(explanation.scoreReduction, 31)
  assert.deepEqual(explanation.scoreLimits.map(l => l.binding), [true, true, false])
})

test('위험 경고여도 소계가 상한 이하면 실제 감소는 0이다', () => {
  const result = parseSignal(signalFixture('zero'))
  assert.equal(result.state, 'RISK'); assert.equal(result.score, 40)
  assert.equal(result.explanation.scoreReduction, 0)
  assert.ok(result.explanation.scoreLimits.every(l => !l.binding))
})

test('활성 제한이 없으면 100점 기본 상한이며 안전 보장은 아니다', () => {
  const result = parseSignal(signalFixture('normal'))
  assert.equal(result.explanation.scoreCeiling, 100)
  assert.equal(result.explanation.scoreReduction, 0)
  assert.deepEqual(result.explanation.scoreLimits, [])
  assert.match(signalRiskMeaning(result.regimeRisk), /안전이나 상승을 보장하는 뜻은 아니/)
})

test('HELD는 상한과 감소가 null이고 최종 점수는 0이 아니다', () => {
  const result = parseSignal(signalFixture('held'))
  assert.equal(result.score, null); assert.equal(result.explanation.scoreCeiling, null)
  assert.equal(result.explanation.scoreReduction, null)
  assert.ok(result.explanation.scoreLimits.every(l => !l.binding))
  assert.ok(result.explanation.scoreLimits.some(l => l.ceiling === null))
})

test('설명이 없는 옛 응답과 명시적 null은 기존 점수를 그대로 유지한다', () => {
  const legacy = signalFixture('legacy')
  assert.equal(parseSignal(legacy).score, 59)
  assert.equal(parseSignal({ ...legacy, explanation: null }).explanation, null)
})

test('상세 근거의 다른 분석 시각·스냅샷·버전은 전체 응답을 거절한다', () => {
  for (const patch of [{ asOf: '2026-09-18T04:41:00Z' }, { regimeSnapshotId: 'a-newer-regime' }, { version: 'signal-explanation-v2' }]) {
    const value = signalFixture(); Object.assign(value.explanation, patch)
    assert.throws(() => parseSignal(value), /INVALID_RESPONSE/)
  }
})

test('확보율의 중복·알 수 없는 영역·합계 불일치·다른 비중을 거절한다', () => {
  const mutations = [
    e => { e.coverageAreas[1].coveragePercent = 100 },
    e => { e.coverageAreas[1].id = 'TREND' },
    e => { e.coverageAreas[0].id = 'ETF' },
    e => { e.coverageAreas[0].weightPercent = 25 },
    e => { e.coverageAreas[0].coveragePercent = 99.5 },
    e => { e.coverageAreas.push(e.coverageAreas[0]) },
  ]
  for (const mutate of mutations) { const value = signalFixture(); mutate(value.explanation); assert.throws(() => parseSignal(value), /INVALID_RESPONSE/) }
})

test('잘못된 감소·최저 상한·공동 상한 표시·상한 중복을 거절한다', () => {
  const mutations = [
    e => { e.scoreReduction = 30 }, e => { e.scoreCeiling = 69 },
    e => { e.scoreLimits[0].binding = false }, e => { e.scoreLimits[2].binding = true },
    e => { e.scoreLimits[2].id = e.scoreLimits[0].id },
    e => { e.scoreLimits[0].ceiling = null }, e => { e.scoreLimits[0].ceiling = 59.5 },
    e => { e.scoreLimits[0].binding = 'true' }, e => { e.scoreLimits[0].observed = null },
  ]
  for (const mutate of mutations) { const value = signalFixture(); mutate(value.explanation); assert.throws(() => parseSignal(value), /INVALID_RESPONSE/) }
})

test('HELD에 실제 감소·숫자 상한·binding을 섞거나 소계 없는 최종 점수를 거절한다', () => {
  for (const mutate of [e => { e.scoreReduction = 0 }, e => { e.scoreCeiling = 59 }, e => { e.scoreLimits[0].binding = true }]) {
    const value = signalFixture('held'); mutate(value.explanation); assert.throws(() => parseSignal(value))
  }
  const scored = signalFixture(); scored.technicalSubtotal = null; assert.throws(() => parseSignal(scored))
})

test('반영 가능·위험 근거의 미래 시각은 거절하되 제외 이유의 원래 시각은 보존한다', () => {
  const future = '2026-09-19T04:40:00Z'
  for (const field of ['observedAt', 'receivedAt']) {
    const value = signalFixture(); value.explanation.riskItems[0][field] = future; assert.throws(() => parseSignal(value))
    const excluded = signalFixture(); excluded.explanation.coverageAreas[1].items[2][field] = future
    assert.equal(parseSignal(excluded).explanation.coverageAreas[1].items[2][field], future)
  }
})

test('누락·비정상 날짜·알 수 없는 상태·자료형을 근거로 표시하지 않는다', () => {
  for (const patch of [{ observedAt: 'not-a-date' }, { receivedAt: undefined }, { status: 'SAFE' }, { criterion: 20 }]) {
    const value = signalFixture(); Object.assign(value.explanation.riskItems[0], patch); assert.throws(() => parseSignal(value))
  }
  for (const bad of [false, [], {}, { ...signalFixture().explanation, notes: [null] }]) assert.equal(validSignalExplanation(bad, signalFixture()), false)
})

test('알트 응답에서도 BTC 시장 제한과 종목 자체 제한을 같은 분석으로 검증한다', () => {
  const result = parseAltSignal(altSignalFixture(), 12, signalAltMarket).result
  assert.equal(result.market, 'UPBIT:KRW-SOL'); assert.equal(result.score, 59)
  assert.ok(result.explanation.scoreLimits.some(l => l.id === 'alt-relative' && l.ceiling === 69 && !l.binding))
  assert.throws(() => parseAltSignal(altSignalFixture(), 13, signalAltMarket))
  assert.throws(() => parseAltSignal(altSignalFixture(), 12, { ...signalAltMarket, symbol: 'KRW-ETH', asset: 'ETH' }))
})

test('상태 표시는 자료 부족·정상 관측·위험 경고를 안전이나 매도 지시로 바꾸지 않는다', () => {
  assert.equal(signalItemStatus('EXCLUDED'), '반영 제외')
  assert.equal(signalItemStatus('UNAVAILABLE'), '상세 자료 없음')
  assert.equal(signalStateLabel('HELD'), '판단 보류')
  assert.match(signalRiskMeaning('CAUTION'), /점수와 별개로/)
  assert.match(signalRiskMeaning('PARTIAL_UNKNOWN'), /정상·안전으로 간주하지 않/)
})

const panelSource = await readFile(new URL('../src/components/SignalPanel.vue', import.meta.url), 'utf8')
const dialogSource = await readFile(new URL('../src/components/SignalExplanationDialog.vue', import.meta.url), 'utf8')
function compileSetup(source) {
  return ts.transpileModule(source.match(/<script setup lang="ts">([\s\S]*?)<\/script>/)[1].replace(/^import .*$/gm, ''), { compilerOptions: { target: ts.ScriptTarget.ES2022, module: ts.ModuleKind.ESNext } }).outputText
}
async function flush() { await nextTick(); await new Promise(setImmediate); await nextTick() }

test('열린 설명은 자동 갱신된 다른 응답으로 바뀌지 않고 재열기 때만 갱신한다', async t => {
  const feed = ref({ result: signalFixture() }), error = ref(''), now = ref(Date.parse(signalAt)), scope = effectScope()
  class FakeHTMLElement {}
  const bindings = { computed, ref, shallowRef, watch, defineProps: () => ({}), defineEmits: () => () => {}, HTMLElement: FakeHTMLElement,
    useWorkspaceFeed: () => ({ data: feed, error, now, loading: ref(false), load() {}, explanationContextId: ref(null) }) }
  const app = scope.run(() => runInNewContext(`(() => { ${compileSetup(panelSource)}\nreturn { openDetail, detailOpen, detailData, detailStale }; })()`, bindings))
  t.after(() => scope.stop())
  app.openDetail('coverage', { currentTarget: new FakeHTMLElement() })
  assert.equal(app.detailData.value.regimeSnapshotId, 'ui-regime-1')
  feed.value = { result: signalFixture('normal', signalAt, 2) }; await flush()
  assert.equal(app.detailData.value.regimeSnapshotId, 'ui-regime-1')
  assert.equal(app.detailData.value.regimeCoveragePercent, 95)
  now.value += 91_000; assert.equal(app.detailStale.value, true)
  app.openDetail('score', { currentTarget: new FakeHTMLElement() })
  assert.equal(app.detailData.value.regimeSnapshotId, 'ui-regime-2')
  feed.value = null; await flush()
  assert.equal(app.detailOpen.value, false); assert.equal(app.detailData.value, null)
})

test('native dialog는 선택 항목으로 열고 닫은 후 포커스를 돌려주며 다른 대화창을 가리지 않는다', async t => {
  const props = reactive({ open: false, initialTab: 'coverage', data: signalFixture(), stale: false }), events = [], unmount = [], scope = effectScope()
  let other = null, opened = 0, closed = 0, focused = 0
  props.returnFocus = { isConnected: true, focus() { focused++ } }
  const bindings = { computed, ref, watch, nextTick, useId: () => 'detail-test', coverageFormula,
    defineProps: () => props, defineEmits: () => event => events.push(event), onBeforeUnmount: callback => unmount.push(callback), document: { querySelector: () => other } }
  const app = scope.run(() => runInNewContext(`(() => { ${compileSetup(dialogSource)}\nreturn { dialog, tab, restoreFocus }; })()`, bindings))
  app.dialog.value = { open: false, showModal() { this.open = true; opened++ }, close() { this.open = false; closed++ } }
  t.after(() => { unmount.forEach(callback => callback()); scope.stop() })
  await flush(); props.open = true; await flush()
  assert.equal(opened, 1); assert.equal(app.tab.value, 'coverage')
  props.open = false; await flush(); app.restoreFocus()
  assert.equal(closed, 1); assert.equal(focused, 1)
  other = { open: true }; props.open = true; await flush()
  assert.equal(opened, 1); assert.deepEqual(events, ['dismiss', 'dismiss'])
  assert.match(dialogSource, /@cancel\.prevent="emit\('dismiss'\)"/)
  assert.doesNotMatch(dialogSource, /@click\.self/)
  assert.match(panelSource, /aria-haspopup="dialog"/)
})

test('실제 팝업에 위험 수치·95% 분해·상한 소계·옛 응답 안내를 렌더링한다', async () => {
  const server = await createServer({ configFile: false, plugins: [vue()], server: { middlewareMode: true, hmr: false }, appType: 'custom', logLevel: 'error' })
  try {
    const { default: Dialog } = await server.ssrLoadModule('/src/components/SignalExplanationDialog.vue')
    async function render(scenario, initialTab, stale = false) {
      const context = {}
      await renderToString(createSSRApp(Dialog, { open: true, data: signalFixture(scenario), initialTab, stale }), context)
      return context.teleports.body
    }
    const risk = await render('risk95', 'risk')
    for (const word of ['왜 위험 경고인가요?', '미국 10년물 국채 금리', '4.80%', '4.5% 이상', '이 분석의 계산 시각']) assert.ok(risk.includes(word), word)
    const coverage = await render('risk95', 'coverage')
    assert.ok(coverage.includes('(100 + 75 + 100 + 100 + 100) ÷ 5 = 95%'))
    assert.ok(coverage.includes('Bybit 가격·OI')); assert.ok(coverage.includes('반영 제외')); assert.ok(coverage.includes('정확도·승률·상승 확률이 아니에요'))
    const score = await render('risk95', 'score')
    for (const word of ['상한 적용으로 31점 낮아졌어요', '0.50 ATR', '같은 최저 상한은 함께 표시', '추가로 낮추지는 않음']) assert.ok(score.includes(word), word)
    assert.ok((await render('zero', 'score')).includes('상한에 의한 실제 점수 감소는 없어요'))
    assert.ok((await render('held', 'score')).includes('보류는 0점이 아니에요'))
    assert.ok((await render('legacy', 'coverage')).includes('당시 세부 근거가 포함되지 않았어요'))
    assert.ok((await render('risk95', 'risk', true)).includes('열린 팝업에 다른 시점의 자료를 섞지 않아요'))
    assert.match(risk, /aria-labelledby=/); assert.match(risk, /aria-describedby=/)
  } finally { await server.close() }
})
