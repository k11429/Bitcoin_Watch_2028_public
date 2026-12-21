export const solUpbit = { provider: 'UPBIT', symbol: 'KRW-SOL', asset: 'SOL', quote: 'KRW', name: '솔라나' }
export const btcUpbit = { provider: 'UPBIT', symbol: 'KRW-BTC', asset: 'BTC', quote: 'KRW', name: '비트코인' }
export const solBinance = { provider: 'BINANCE_SPOT', symbol: 'SOLUSDT', asset: 'SOL', quote: 'USDT', name: '솔라나' }
export const fixtureRequest = (market = solUpbit) => ({ provider: market.provider, symbol: market.symbol, timeframe: '1d', from: '2024-01-01', through: '2026-09-01', feePercent: 0.05, slippagePercent: 0.02 })

export function historyFixture(request, stage = 0, status = stage >= 2 ? 'READY' : 'COLLECTING') {
  const frames = [...new Set([request.timeframe, request.timeframe === '4h' ? '1d' : '1w'])]
  const ranges = frames.map((timeframe, index) => {
    const interval = timeframe === '4h' ? 14400000 : timeframe === '1d' ? 86400000 : 604800000
    const through = new Date(request.through + 'T00:00:00Z').toISOString()
    const from = new Date(Date.parse(request.from + 'T00:00:00Z') - 201 * interval).toISOString()
    const expectedIntervals = Math.round((Date.parse(through) - Date.parse(from)) / interval)
    const ready = stage >= 2 || stage === 1 && index === 0
    const candles = ready ? Math.min(expectedIntervals, timeframe === '1w' ? 330 : 850) : index === 0 ? 200 : 0
    return { timeframe, from, through, cursorBefore: ready ? from : through,
      status: status === 'PAUSED' ? 'PAUSED' : ready ? 'READY' : candles ? 'COLLECTING' : 'PENDING', candles, expectedIntervals }
  })
  return { status, completedRanges: ranges.filter(range => range.status === 'READY').length, totalRanges: frames.length,
    fetchedPages: stage === 0 ? 1 : stage === 1 ? 5 : 7, storedCandles: ranges.reduce((total, range) => total + range.candles, 0), ranges,
    notes: ['검수용 가상 수집 자료예요. 실제 거래소나 계정에 요청하지 않아요.', '표시된 개수는 완료율이 아니에요.'] }
}

export function completedFixture(request) {
  const through = new Date(request.through + 'T00:00:00Z').toISOString()
  const from = new Date(Date.parse(through) - 86400000).toISOString()
  return { version: 'btc-backtest-v1', timingVersion: 'btc-timing-v1', trendVersion: 'trend-v2.1', inputHash: 'a'.repeat(64),
    asOf: new Date().toISOString(), request: { ...request }, status: 'RESEARCH_ONLY', evaluationFrom: from, evaluationThrough: through,
    evaluatedBars: 1, heldSignals: 0, coverage: [{ timeframe: request.timeframe, candles: 202, from, through }],
    strategies: ['timing', 'trend', 'hold'].map(id => ({ id, title: id, returnPercent: 0, maxDrawdownPercent: 0, entries: 0,
      completedTrades: 0, wins: 0, losses: 0, breakevens: 0, winRate: null, exposurePercent: 0, openPosition: false,
      openReturnPercent: 0, trades: [], equity: [{ at: from, value: 1 }, { at: through, value: 1 }] })),
    outcomes: [7, 30].map(days => ({ days, eligibleSignals: 0, completed: 0, profitable: 0, skippedOverlap: 0, unfinished: 0,
      observedRate: null, assessment: 'SMALL_SAMPLE' })), notes: ['화면 검수를 위한 가상 결과예요. 실제 SOL 또는 BTC 수익률이 아니에요.'] }
}

export function jobFixture(request = fixtureRequest(), status = 'COLLECTING', options = {}) {
  const alt = request.symbol !== (request.provider === 'UPBIT' ? 'KRW-BTC' : 'BTCUSDT')
  return { id: options.id ?? '00000000-0000-4000-8000-000000000012', status, requestedAt: new Date().toISOString(), request: { ...request },
    result: status === 'COMPLETED' ? completedFixture(request) : null,
    error: status === 'FAILED' ? '검수용 수집 일시 중단 · 보관 자료는 유지돼요.' : null,
    ...(alt ? { accountId: options.accountId ?? 12,
      history: historyFixture(request, options.stage ?? (status === 'COLLECTING' || status === 'FAILED' ? 0 : 2), status === 'FAILED' ? 'PAUSED' : undefined) } : {}) }
}
