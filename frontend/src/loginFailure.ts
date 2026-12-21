export interface LoginFailureNotice {
  locked: boolean
  message: string
}

const object = (value: unknown): value is Record<string, unknown> => typeof value === 'object' && value !== null
const validTime = (value: unknown): value is string => typeof value === 'string' && Number.isFinite(Date.parse(value))

const lockTime = new Intl.DateTimeFormat('ko-KR', {
  timeZone: 'Asia/Seoul', year: 'numeric', month: '2-digit', day: '2-digit',
  hour: '2-digit', minute: '2-digit', second: '2-digit', hour12: false,
})

export function describeLoginFailure(value: unknown): LoginFailureNotice {
  if (object(value) && value.code === 'ACCOUNT_LOCKED') {
    const suffix = validTime(value.lockedUntil)
      ? `${lockTime.format(new Date(value.lockedUntil))} KST 이후 다시 로그인해 주세요.`
      : '잠금이 해제된 뒤 다시 로그인해 주세요.'
    return { locked: true, message: `계정이 잠겼어요. ${suffix}` }
  }
  return { locked: false, message: '아이디 또는 비밀번호를 확인해 주세요.' }
}
