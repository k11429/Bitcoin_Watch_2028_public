type Fetcher = (input: string, init?: RequestInit) => Promise<Pick<Response, 'status' | 'ok' | 'json'>>
export type MarketRefreshResult = 'QUEUED' | 'LIMITED' | 'AUTH' | 'FORBIDDEN' | 'ERROR'

export function marketRefreshMessage(result: MarketRefreshResult): string {
  return {
    QUEUED: '갱신 요청을 접수했어요. 수집 성공을 뜻하지는 않아요. 다음 화면 갱신(최대 30초)에서 수신 시각과 데이터 상태를 확인해 주세요.',
    LIMITED: '15분 갱신 간격 제한이거나 수집이 꺼진 상태예요. 잠시 후 다시 시도하거나 수집 설정을 확인해 주세요.',
    AUTH: '로그인 세션을 확인해 주세요. 다시 로그인한 뒤 갱신할 수 있어요.',
    FORBIDDEN: '갱신 권한이나 보안 토큰을 확인하지 못했어요. 새로고침 후 다시 시도해 주세요.',
    ERROR: '시장 데이터 갱신을 요청하지 못했어요. 기존 값은 그대로 두고 잠시 후 다시 확인해 주세요.',
  }[result]
}

/** Explicit user action only. A queued request is never reported as fresh data. */
export async function requestMarketRefresh(fetcher: Fetcher, signal?: AbortSignal): Promise<MarketRefreshResult> {
  try {
    const csrfResponse = await fetcher('/api/v1/auth/csrf', { signal, credentials: 'same-origin' })
    if (csrfResponse.status === 401) return 'AUTH'
    if (csrfResponse.status === 403) return 'FORBIDDEN'
    if (!csrfResponse.ok) return 'ERROR'
    const csrf: unknown = await csrfResponse.json()
    if (!csrf || typeof csrf !== 'object' || !('headerName' in csrf) || !('token' in csrf)
      || typeof csrf.headerName !== 'string' || !/^[!#$%&'*+.^_`|~\w-]+$/.test(csrf.headerName)
      || typeof csrf.token !== 'string' || !csrf.token || /[\r\n]/.test(csrf.token)) return 'ERROR'
    if (signal?.aborted) return 'ERROR'
    const response = await fetcher('/api/v1/market/environment/refresh-market', {
      method: 'POST', credentials: 'same-origin', headers: { [csrf.headerName]: csrf.token }, signal,
    })
    return response.status === 202 ? 'QUEUED' : response.status === 429 ? 'LIMITED'
      : response.status === 401 ? 'AUTH' : response.status === 403 ? 'FORBIDDEN' : 'ERROR'
  } catch { return 'ERROR' }
}
