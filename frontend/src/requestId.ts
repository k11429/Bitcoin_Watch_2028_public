type RandomSource = Pick<Crypto, 'getRandomValues'>

/** UUID v4 without secure-context-only APIs; this is a deduplication ID, not a credential. */
export function createRequestId(source: RandomSource | undefined = globalThis.crypto): string {
  const bytes = new Uint8Array(16)
  try {
    if (!source || typeof source.getRandomValues !== 'function') throw new Error('RANDOM_UNAVAILABLE')
    source.getRandomValues(bytes)
  } catch {
    // Do not fall back to timestamps or Math.random, or expose a browser exception as a silent failure.
    throw new Error('질문 전송 번호를 만들지 못했어요. 브라우저를 업데이트한 뒤 다시 시도해 주세요. 질문은 아직 전송되지 않았어요.')
  }
  bytes[6] = (bytes[6]! & 0x0f) | 0x40
  bytes[8] = (bytes[8]! & 0x3f) | 0x80
  const hex = Array.from(bytes, value => value.toString(16).padStart(2, '0')).join('')
  return `${hex.slice(0, 8)}-${hex.slice(8, 12)}-${hex.slice(12, 16)}-${hex.slice(16, 20)}-${hex.slice(20)}`
}
