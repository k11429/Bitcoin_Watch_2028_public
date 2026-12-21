package com.bitcoinwatch.market.environment;

import java.time.Duration;

enum EnvironmentMetric {
    VIX("MACRO", "FRED_VIX", "VIX", "지수", "https://www.cboe.com/tradable_products/vix/vix_historical_data",
            "미국 주식 옵션에서 산출한 향후 30일 기대 변동성의 일별 종가입니다. BTC 자체의 변동성이 아닙니다.", 168),
    YIELD_10Y("MACRO", "FRED_YIELD", "미국 10년물 금리", "%", "https://home.treasury.gov/treasury-daily-interest-rate-xml-feed",
            "미국 재무부 명목 국채 수익률 곡선의 10년 고정만기 수익률(BC_10YEAR), 연율 %입니다. 연준 기준금리와 다릅니다. 4.5% 이상은 높은 금리 수준이라는 초기 표시 규칙이며 BTC 하락의 확정 원인은 아닙니다.", 168),
    BTC_DOMINANCE("CRYPTO", "COINGECKO", "BTC 도미넌스", "%", "https://www.coingecko.com/en/global-charts",
            "CoinGecko 집계 BTC 시가총액 ÷ 전체 암호화폐 시가총액 × 100. 비중이지 자금 유입액이나 비중 변화율이 아닙니다.", 1),
    ETH_DOMINANCE("CRYPTO", "COINGECKO", "ETH 도미넌스", "%", "https://www.coingecko.com/en/global-charts",
            "CoinGecko 집계 ETH 시가총액 ÷ 전체 암호화폐 시가총액 × 100. 집계 범위에 스테이블코인도 포함됩니다.", 1),
    MARKET_CAP("CRYPTO", "COINGECKO", "전체 시가총액", "USD", "https://www.coingecko.com/en/global-charts",
            "CoinGecko가 집계한 암호화폐 시가총액 합계입니다. 현재 스냅샷만으로 이전 대비 증감을 추정하지 않습니다.", 1),
    VOLUME_24H("CRYPTO", "COINGECKO", "전체 24시간 거래대금", "USD", "https://www.coingecko.com/en/global-charts",
            "CoinGecko 집계 최근 24시간 거래대금입니다. 거래 활동량이며 순매수·순유입액이 아닙니다.", 1),
    MVRV("ONCHAIN", "COINMETRICS", "BTC MVRV", "배", "https://docs.coinmetrics.io/asset-metrics/market/capmvrvcur",
            "Coin Metrics의 CapMVRVCur = 시장 시가총액 ÷ 실현 시가총액. 실현 시가총액은 코인이 마지막으로 이동한 시점 가격에 기초하며 실제 전체 보유자의 매수가와 같지 않습니다.", 72),
    ACTIVE_ADDRESSES("ONCHAIN", "COINMETRICS", "BTC 활성 주소", "개/일", "https://docs.coinmetrics.io/asset-metrics/addresses/adractcnt",
            "하루 동안 전송에 참여한 고유 주소 수(AdrActCnt). 사람 수가 아닙니다. 변화율 = (최근 7일 평균 ÷ 직전 7일 평균 − 1) × 100, 연속 14일 자료가 있어야 계산합니다.", 72),
    TRANSACTIONS("ONCHAIN", "COINMETRICS", "BTC 거래 건수", "건/일", "https://docs.coinmetrics.io/asset-metrics/transactions/txcnt",
            "일별 온체인 거래 건수(TxCnt). 거래소 체결 건수와 다릅니다. 변화율 = (최근 7일 평균 ÷ 직전 7일 평균 − 1) × 100, 가격 방향을 뜻하지 않습니다.", 72);

    final String domain, provider, label, unit, source, formula;
    final Duration maxAge;
    EnvironmentMetric(String domain, String provider, String label, String unit, String source, String formula, int hours) {
        this.domain = domain; this.provider = provider; this.label = label; this.unit = unit; this.source = source; this.formula = formula;
        this.maxAge = Duration.ofHours(hours);
    }
}
