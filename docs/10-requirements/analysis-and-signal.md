---
title: Regime·Signal·AI·검증
type: requirement
status: active
owner: project
tags: [documentation, requirement]
related: [indicator-dynamics]
updated: 2026-09-09
---

# Regime·Signal·AI·검증

기존 V1 요구사항의 해당 장을 보존한다. 원래 장 번호는 추적용이다. 아래 내용은 목표 범위이며 [현재 구현](../00-overview/current-status.md)과 구분한다. 개발 순서는 [개정 계획](../00-overview/implementation-plan.md)을 따른다.

## 14. 추세 상태·환경 분석·종합 BTC Regime

2026-09-08 개정: 기존 MA 중심 Regime은 **추세 상태(Trend State)**로 구분한다.
종합 BTC Regime은 추세와 여러 환경을 함께 판단하는 별도 계층이다. 추세 상태로의 화면/API 전환과 MA·고저점·거래량·ATR 보완은 6단계에서 구현했으며, 종합 엔진 첫 버전은 9A에 구현되어 있다. 9B 저장/보충과 9C~9D 환경·파생 변화/흐름 시범 설명은 부분 구현했고 전체 9B~9F 완료는 아니다. [리뷰 반영 계획](../00-overview/investment-improvement-plan-2026-09-09.md)의 현행 경고 결함 수정과 운영·사용성·사전 관찰을 우선한다. 계획 변경만으로 구현 완료로 처리하지 않는다.

구현 흐름:

```text
추세 분석 → 여러 환경 분석 → 종합 Regime → Signal
```

추세와 환경은 독립적으로 계산하여 종합 Regime에서 합친다. 위 화살표는 구현 순서이며, 모든 분석을 하나의 직렬 점수로 계산한다는 뜻은 아니다.

## 추세 상태

- MA120·MA200·MA Slope와 4H·Daily·Weekly Trend
- High/Low Structure, Volume, ATR
- 방향과 강도, 주기별 상충 근거, 기준시각 및 데이터 충분성
- 기존 STRONG BULL/BULL/NEUTRAL/RISK-OFF/BEAR 및 MA 배점은 초기 구현의 규칙이다. 추세 전용 명칭과 의미를 정리하며 종합 시장 상태나 검증된 확률로 해석하지 않는다.

## 환경 분석

| 영역 | 역할 |
| --- | --- |
| Derivatives | Funding·OI·가격 조합에 따른 레버리지 쏠림·과열·축소 상태 |
| Macro | 거시 위험 선호/회피 환경 |
| Crypto Market | BTC/ETH 점유율, 시장 규모·거래량 및 시장 구조 |
| On-chain | 가용 데이터에 기반한 중장기 사이클·가치평가 맥락 |
| Sentiment | 선택적 보조 맥락; 미사용 시 누락 상태를 명시 |

무료 데이터의 실제 가용 범위는 Provider 구현 전에 확인한다. 지원하지 않는 지표는 관측값처럼 추정하여 채우지 않는다.

## 종합 BTC Regime

- 추세와 환경 결과를 합쳐 방향·위험을 구분하고 중장기 사이클을 보조 축으로 표시한다.
- 예시: `상승 추세 · 위험 증가`와 추세/파생/거시/시장/온체인별 근거. 이는 실제 현재 판단 또는 확정된 분류 규칙이 아니다.
- 서로 다른 평가 기간을 무조건 한 점수에 혼합하지 않고, 결합 규칙·위험 보정·상충 조건을 설명 가능하게 정의한다.
- 각 근거의 출처, 기준시각, 실제 공개/수신시각, 평가 기간, 신선도, 가용성, 규칙 버전을 보존한다.
- 누락·지연과 실제 중립을 구분한다. 필수 근거 부족 시 판단 보류, 선택 근거 부족 시 부분 분석 및 Coverage/Confidence 저하를 표시한다.
- 필수/선택 근거, 신선도 기준, 배점·경계값은 구현 시 정의하고 백테스트·기간 분리 검증 전에 성능이 검증된 것으로 표현하지 않는다.
- 최종 결과는 Signal의 시장 환경 조건이며, Signal Score나 수익 확률과는 별개다.

---


## 26. Regime 기반 Signal Engine

선행 분석:

```text
추세 + 파생·거시·시장·온체인 환경 → 종합 BTC Regime
종합 BTC Regime + 종목별 조건 → Signal
```

- 종합 Regime을 시장 환경 보정/허용·제한 조건으로 적용한다.
- 종목별 기술적 조건, 지지·저항 Zone, ALT/BTC 상대강도로 진입 관심·관망·위험 경고를 평가한다.
- 결과는 0~100 점수와 근거 Breakdown, Coverage/Confidence, 기준시각 및 규칙 버전으로 제공한다.
- Regime이 소비한 Macro/Derivatives/Crypto/On-chain 등의 동일 근거를 Signal에서 다시 독립 가점으로 합산하지 않는다.
- 원천 근거 ID와 기여 경로를 보존하고 환경 보정과 종목별 점수의 역할을 구분한다.
- 선택 근거 누락 시 허용된 부분 점수만 정규화하며 부분 분석임을 표시한다. 필수 데이터나 종합 Regime 근거가 부족하면 Signal 생성을 보류한다.
- 기존 Technical/Macro/Derivatives/Crypto/On-chain/Sentiment의 직접 합산 예시는 이 구조로 대체한다. 배점과 임계값은 후속 구현·검증에서 확정한다.
- Signal Score와 Confidence는 성공 확률이 아니며, 실제 주문은 실행하지 않는다.

---


## 27. Signal과 확률 분리

```text
Signal Score 78
```

은 성공확률 78%를 뜻하지 않는다.

별도의 Historical Probability Engine에서:

```text
유사조건
147회

WIN
95

LOSS
52

Historical Win Rate
64.6%
```

처럼 계산한다.

---


## 28. 백테스트

기간:

```text
2022
2023
2024
2025
2026
```

평가:

```text
Trade Count

Win Rate

Average Win

Average Loss

Profit Factor

Expectancy

MDD

CAGR

Sharpe

Buy & Hold
```

---


## 29. 백테스트 무결성

Look-Ahead Bias를 금지한다.

```text
Pivot 발생시각

≠

Pivot 확정시각
```

실제 해당 시점에서 알 수 있었던 정보만 사용한다.

Walk-forward:

```text
2022
→ 2023 Test

2022~2023
→ 2024 Test

2022~2024
→ 2025 Test

2022~2025
→ 2026 Test
```

---


## 56. 개인화 분석

시장 Signal:

```text
BTC
BUY WATCH
78
```

자체는 공용이다.

하지만 사용자 결과는:

```text
MARKET SIGNAL
      +
PORTFOLIO
      +
CASH
      +
RISK SETTING
      +
TRADE PLAN
      ↓
PERSONAL ANALYSIS
```

로 만든다.

예:

### USER A

```text
BTC 보유 없음
현금 충분

→ 신규 진입 후보
```

### USER B

```text
BTC 비중 58%

→ Signal은 좋지만 추가매수 제한
```

---


## 57. AI Analyst

2026-09-10 첫 구현 경계: [화면 연동 AI 해설12A](../30-features/ai-explanation-chat.md)는 아래 전체 Tool 목록을 열지 않는다. 서버가 실제 화면에 반환한 공개 시장 분석을 고정하고, 사용자가 명시 동의한 질문에 의미·계산·한계를 설명하는 읽기 전용 범위다. 개인 Tool·과거 Signal·백테스트·저장·UI 제어는 여전히 목표 요구사항이며 구현 완료가 아니다.

AI는 다음 시스템 데이터를 Tool로 조회한다.

```text
getMarketSnapshot

getTechnicalIndicators

getSupportResistance

getMarketRegime

getMacroContext

getDerivativesContext

getCryptoMarketContext

getOnChainContext

getMyPortfolio

getMyPosition

getMyTradePlan

getCurrentSignal

getSignalHistory

compareCoins

runBacktest

simulateBuy

simulateSell

simulateScenario

saveMyTradePlan

getHalvingStatus
```

---


## 58. AI 응답 원칙

12A도 이 원칙을 적용한다. AI가 현재 값을 기억으로 보완하지 않고 서버가 고정한 근거에 없는 시세·변화·확률을 모른다고 답한다. 점수 계산은 기존 규칙 엔진에 남고 AI가 새 점수나 매매 결론을 만들지 않는다.

AI가 시세를 자신의 모델 기억으로 답해서는 안 된다.

```text
Price
→ Market Engine

MA / RSI
→ Technical Engine

Support
→ Support Engine

VIX
→ Macro Engine

Funding / OI
→ Derivatives Engine

Portfolio
→ Current User DB

Probability
→ Backtest Engine
```

AI는:

```text
질문 이해
       ↓
Tool 선택
       ↓
실제 데이터 조회
       ↓
결과 비교
       ↓
자연어 설명
```

역할을 한다.

---


## 59. AI + UI 제어

사용자:

> TAO 보여줘.

→ TAO Dashboard로 이동.

> 일봉으로 바꿔.

→ Timeframe 1D.

> MA120만 보여줘.

→ Chart Indicator 변경.

> VIX 같이 보여줘.

→ Macro Panel 표시.

AI는 분석뿐 아니라 UI Controller 역할도 수행한다.

---



## 관련 문서

- [요구사항 목차](index.md)
- [지표 변화 추가 요구](indicator-dynamics.md)
