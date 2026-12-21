---
title: 기술적 시장 분석
type: requirement
status: active
owner: project
tags: [documentation, requirement]
related: [indicator-dynamics]
updated: 2026-09-09
---

# 기술적 시장 분석

기존 V1 요구사항의 해당 장을 보존한다. 원래 장 번호는 추적용이다. 아래 내용은 목표 범위이며 [현재 구현](../00-overview/current-status.md)과 구분한다. 개발 순서는 [개정 계획](../00-overview/implementation-plan.md)을 따른다.

## 7. 기술적 지표 계산 원칙

MA, RSI 등의 결과를 외부 사이트에서 가져오지 않는다.

```text
Binance OHLCV
      ↓
Java Technical Engine
      ↓

MA
EMA
RSI
MACD
ATR
Bollinger
Volume Analysis
```

실시간 분석과 과거 백테스트에서 **동일한 Java 계산코드**를 사용한다.

---


## 8. 기본 기술적 분석

V1:

```text
MA20
MA60
MA120
MA200

EMA20
EMA50

RSI14

MACD

ATR14

Bollinger Band

Volume

Volume MA20
```

향후:

```text
VWAP
ADX
OBV
Stochastic
```

추가 가능.

---


## 9. Timeframe

```text
1m
15m
1H
4H
1D
1W
```

투자 Signal에서는 특히:

```text
4H
Daily
Weekly
```

를 중요하게 사용한다.

---


## 10. 장기 추세

특히:

```text
MA120
MA200
```

을 핵심 장기추세 지표로 사용한다.

분석:

```text
Price vs MA120

Price vs MA200

MA120 Slope

MA200 Slope
```

---


## 11. Support / Resistance

단일 가격이 아니라 Zone 방식으로 관리한다.

예:

```text
BTC SUPPORT

103.5M ~ 104.0M

Support Score
92 / 100
```

근거:

```text
4H Pivot

Daily Pivot

Weekly Pivot

MA120 / MA200

과거 Touch 횟수

거래량

반등 크기

최근성
```

---


## 12. 지지/저항 상태

```text
WATCH

APPROACH

TOUCH

BOUNCE

BREAK

CONFIRMED
```

가격이 주요 Zone에 도착하기 전부터 감시한다.

---


## 13. 사전 알림

예:

```text
BTC SUPPORT APPROACH

현재가
104.8M

Support
103.5~104.0M

Distance
0.8%

Support Score
92
```

사용자 설정에 따라 Push 발송.

---


## 15. 알트코인 분석

알트 자체 차트만 사용하지 않는다.

```text
ALT Technical
       +
종합 BTC Regime (환경 보정/허용·제한)
       +
ALT/BTC Relative Strength
       =
ALT Final Signal
```

BTC 종합 Regime이 위험상태이면 알트 Signal을 보정하거나 생성을 제한할 수 있다. 위 식은 역할 구성도이며 같은 원천 근거를 중복 합산하는 식이 아니다.

---



## 관련 문서

- [요구사항 목차](index.md)
- [지표 변화 추가 요구](indicator-dynamics.md)
