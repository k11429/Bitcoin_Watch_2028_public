import test from 'node:test'
import assert from 'node:assert/strict'
import { describeLoginFailure } from '../src/loginFailure.ts'

test('잠긴 계정은 일반 비밀번호 오류와 구분하고 KST 해제 시각을 표시한다', () => {
  const notice = describeLoginFailure({ code: 'ACCOUNT_LOCKED', lockedUntil: '2026-09-11T11:39:14.942280Z' })
  assert.equal(notice.locked, true)
  assert.match(notice.message, /계정이 잠겼어요/)
  assert.match(notice.message, /2026.*09.*11.*20.*39.*14.*KST/)
})

test('해제 시각이 없거나 손상돼도 잠금 사실은 유지한다', () => {
  for (const lockedUntil of [null, '', 'not-a-time']) {
    const notice = describeLoginFailure({ code: 'ACCOUNT_LOCKED', lockedUntil })
    assert.equal(notice.locked, true)
    assert.match(notice.message, /잠금이 해제된 뒤/)
  }
})

test('없는 계정과 일반 인증 실패는 계정 존재 여부를 추측하지 않는다', () => {
  for (const value of [null, {}, { code: 'AUTHENTICATION_FAILED' }, { code: 'ACCOUNT_DISABLED' }]) {
    assert.deepEqual(describeLoginFailure(value), { locked: false, message: '아이디 또는 비밀번호를 확인해 주세요.' })
  }
})
