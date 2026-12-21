export const NOW = Date.parse('2026-09-09T10:10:10Z')
export const iso = time => new Date(time).toISOString()
export const key = (provider = 'BINANCE_SPOT', timeframe = 'MINUTE_1') => ({ provider, symbol: provider === 'UPBIT' ? 'KRW-BTC' : 'BTCUSDT', timeframe })
export function fixture() {
  const configuredSeries = ['BINANCE_SPOT', 'UPBIT'].flatMap(p => ['MINUTE_1', 'MINUTE_5'].map(tf => key(p, tf)))
  const recovery = { generatedAt: iso(NOW), enabled: true, running: true, storageUnavailable: false, tickerStaleAfterMillis: 15000,
    configuredSeries, states: configuredSeries.map(key => ({ key, from: '2026-09-02T10:10:00Z', cursor: '2026-09-09T10:10:00Z',
      target: '2026-09-09T10:10:00Z', updatedAt: iso(NOW - 1000), nextAttempt: iso(NOW + 5000), status: 'CAUGHT_UP',
      failures: 0, savedPages: 51, unresolvedWindows: 0 })), gaps: [] }
  const overview = { generatedAt: iso(NOW), providers: ['BINANCE_SPOT', 'UPBIT'].map(provider => ({
    provider, symbol: key(provider).symbol, state: 'LIVE', enabled: true, connected: true, stale: false,
    lastReceivedAt: iso(NOW - 1000), dataAgeMillis: 1000,
  })) }
  return { recovery, overview }
}
export const loaded = (payload = fixture()) => ({ payload, receivedAt: NOW, loading: false, error: null })
