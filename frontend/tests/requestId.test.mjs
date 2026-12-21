import test from 'node:test'
import assert from 'node:assert/strict'
import { webcrypto } from 'node:crypto'
import { readFile } from 'node:fs/promises'
import { runInNewContext } from 'node:vm'
import ts from 'typescript'
import { createRequestId } from '../src/requestId.ts'

const uuidV4 = /^[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/
const noRandomUUID = { getRandomValues: bytes => webcrypto.getRandomValues(bytes) }

test('randomUUID가 없는 LAN 환경에서 유효하고 서로 다른 UUID v4를 생성한다', () => {
  assert.equal(noRandomUUID.randomUUID, undefined)
  const ids = Array.from({ length: 1024 }, () => createRequestId(noRandomUUID))
  for (const id of ids) assert.match(id, uuidV4)
  assert.equal(new Set(ids).size, ids.length)
})

test('16바이트의 버전·변형 비트를 설정하고 선행 0을 보존한다', () => {
  let calls = 0
  const source = { getRandomValues(bytes) { calls++; assert.equal(bytes.length, 16); bytes.fill(0); return bytes } }
  assert.equal(createRequestId(source), '00000000-0000-4000-8000-000000000000')
  assert.equal(calls, 1)
  assert.equal(createRequestId({ getRandomValues: bytes => bytes.fill(255) }), 'ffffffff-ffff-4fff-bfff-ffffffffffff')
})

test('안전한 난수를 사용할 수 없으면 설명 가능한 오류를 반환한다', () => {
  for (const source of [null, {}, { getRandomValues: null }, { getRandomValues() { throw new Error('private browser failure') } }]) {
    assert.throws(() => createRequestId(source), error => {
      assert.match(error.message, /질문은 아직 전송되지 않았어요/)
      assert.doesNotMatch(error.message, /private browser failure|RANDOM_UNAVAILABLE/)
      return true
    })
  }
})

test('기본 전역 crypto를 사용하며 crypto 자체가 없는 환경도 처리한다', async () => {
  const source = await readFile(new URL('../src/requestId.ts', import.meta.url), 'utf8')
  const code = ts.transpileModule(source, { compilerOptions: { target: ts.ScriptTarget.ES2022, module: ts.ModuleKind.CommonJS } }).outputText
  for (const crypto of [noRandomUUID, undefined]) {
    const exports = {}
    runInNewContext(code, { exports, crypto })
    if (crypto) assert.match(exports.createRequestId(), uuidV4)
    else assert.throws(() => exports.createRequestId(), /질문은 아직 전송되지 않았어요/)
  }
})
