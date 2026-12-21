---
title: 외부 시장 데이터
type: requirement
status: active
owner: project
tags: [documentation, requirement]
related: [indicator-dynamics]
updated: 2026-09-09
---

# 외부 시장 데이터

기존 V1 요구사항의 해당 장을 보존한다. 원래 장 번호는 추적용이다. 아래 내용은 목표 범위이며 [현재 구현](../00-overview/current-status.md)과 구분한다. 개발 순서는 [개정 계획](../00-overview/implementation-plan.md)을 따른다.

## 5. 글로벌 암호화폐 데이터

글로벌 기술적 분석의 기본 데이터 공급자는:

## Binance Spot

주요 대상:

```text
BTCUSDT
ETHUSDT
SOLUSDT
LINKUSDT
TAOUSDT
...
```

수집:

```text
현재가격
Trade
OHLCV
Volume
Orderbook
```

글로벌 기술적 분석의 Canonical Source는 기본적으로 Binance로 한다.

---


## 6. 국내 가격

국내 실제 매매가격은:

## Upbit

예:

```text
KRW-BTC
KRW-ETH
KRW-SOL
KRW-LINK
...
```

주요 용도:

- 실제 원화 거래가격
- 사용자 평가손익
- 사용자 평단 비교
- 글로벌 가격과 국내가격 차이
- 김치프리미엄

따라서:

```text
GLOBAL ANALYSIS
= Binance

MY ACTUAL KRW MARKET
= Upbit
```

로 구분한다.

---


## 16. 무료 파생시장 데이터

V1:

```text
Binance Futures

Bybit
```

주요 데이터:

```text
Funding Rate

Open Interest
```

가능한 경우:

```text
Long / Short Ratio
```

도 사용한다.

---


## 17. Funding + OI 해석

예:

```text
PRICE ↑

OI ↑

Funding ↑↑
```

이면 레버리지 Long 과열 가능성을 높게 평가한다.

반대로 모든 데이터를 하나의 고정규칙으로 해석하지 않고 Price/OI/Funding 조합으로 판단한다.

---


## 18. Crypto Market Context

CoinGecko 등을 통해:

```text
Total Crypto Market Cap

BTC Dominance

ETH Dominance

Market Volume
```

추적.

특히 BTC.D는 알트 시장 Risk-On/Off 판단에 사용한다.

---


## 19. Macro

무료 V1:

## FRED

주요 지표:

```text
VIX

US 10Y Yield
```

VIX:

```text
현재 수준

1D Change

5D Change

MA20
```

등으로 변환하여 Macro Risk를 판단한다.

---


## 20. On-chain

V1에서는 가능한 범위에서:

## Coin Metrics Community

사용.

검토 대상:

```text
MVRV

Realized Cap

Market Cap

Active Addresses

Supply 관련 데이터
```

On-chain은 단기 진입보다는 BTC 중장기 사이클 분석에 사용한다.

---


## 21. Google Trends

V1에서는 Optional Provider.

가능한 경우:

```text
Bitcoin

BTC

비트코인

Bitcoin Price

Bitcoin Crash
```

등을 추적.

용도:

```text
Retail Attention

FOMO

Panic
```

Google Trends가 작동하지 않아도 Signal Engine 전체가 정상적으로 작동해야 한다.

---


## 22. ETF / 통합 Liquidation

무료 V1에서는 필수 제외한다.

Provider 구조만 마련한다.

```text
EtfFlowProvider

LiquidationProvider
```

향후 유료 또는 안정적인 무료 데이터 공급자를 연결할 수 있게 한다.

---


## 23. Provider Architecture

각 외부 시스템은 인터페이스화한다.

예:

```text
MarketDataProvider
├ BinanceMarketProvider
└ UpbitMarketProvider


DerivativesProvider
├ BinanceFuturesProvider
└ BybitProvider


MacroProvider
└ FredProvider


OnChainProvider
└ CoinMetricsProvider
```

따라서 데이터 공급자를 교체해도 Signal Engine이나 AI 코드 변경을 최소화한다.

---


## 24. Provider 상태 감시

```text
Binance       ONLINE

Upbit         ONLINE

Bybit         ONLINE

FRED          ONLINE

CoinMetrics   ONLINE
```

장애 발생:

```text
Binance

NO DATA 42 sec

STATUS
DEGRADED
```

Signal Engine과 AI가 데이터 상태도 알아야 한다.

---


## 25. 데이터 품질 검사

다음 이상상태를 검사한다.

```text
Timestamp 지연

Candle 누락

WebSocket 단절

급격한 비정상 가격

Provider 데이터 불일치
```

중요 데이터가 신뢰할 수 없는 상태이면:

```text
DATA QUALITY WARNING

Signal Confidence Reduced
```

또는 Signal 생성을 일시 중단한다.

---



## 관련 문서

- [요구사항 목차](index.md)
- [지표 변화 추가 요구](indicator-dynamics.md)
