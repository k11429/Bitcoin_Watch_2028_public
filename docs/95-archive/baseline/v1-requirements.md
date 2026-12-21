---
title: v1-requirements 문서 재정리 전 원문
type: overview
status: archived
owner: project
tags: [archive]
related: []
updated: 2026-09-09
---

# BTC 관제 2028

## 무료 V1 – AI 대화형 암호화폐 관제 시스템 요구사항

---

# 1. 프로젝트 목표

본 시스템은 2028년 비트코인 반감기까지 BTC와 관심 알트코인을 24시간 관제하고 다음 정보를 종합하여 사용자의 투자 판단을 지원한다.

- 실시간 글로벌/국내 가격
- 기술적 분석
- 주요 지지/저항
- 매수/매도 관심 신호
- 글로벌 위험환경
- 파생시장 데이터
- 온체인 데이터
- 사용자 포트폴리오
- 과거 백테스트
- 현재 신호의 역사적 성공률
- 모바일 Push
- AI와의 자연어 대화

시스템의 핵심 UX는 두 가지다.

### Dashboard

차트와 실제 숫자를 직접 확인한다.

### AI Analyst

사용자가 자연어로 질문하면 AI가 관제 서버의 실제 데이터를 조회하여 분석한다.

예:

> 지금 BTC 어때?

> LINK와 TAO 중 지금 어느 쪽이 좋아?

> 내 BTC 평단 기준으로 추가매수는 어때?

> 내 코인 중 지금 가장 위험한 것은?

> BTC가 MA120을 깨면 어떻게 대응해야 해?

> 현금 1,000만원으로 분할매수 계획 짜줘.

---

# 2. V1 기본 원칙

```text
무료 API 우선

자동매매 X

실시간 관제 O

AI Analyst O

사용자 관리 O

개인 포트폴리오 O

Push 알림 O

백테스트 O

Windows 운영 O

유료 데이터 X
```

무료 데이터 공급자가 제공하지 않는 기능 때문에 시스템 전체가 동작하지 않는 구조는 만들지 않는다.

---

# 3. 전체 시스템 구조

```text
                       DATA PROVIDERS

 Binance Spot     Upbit      Binance Futures / Bybit
      │             │                  │
      ├─────────────┼──────────────────┤
      │             │                  │
 CoinGecko        FRED           Coin Metrics
      │             │                  │
      └─────────────┴─────────┬────────┘
                              ▼

                   Windows 11 Server

                     Spring Boot
                         │
       ┌─────────────────┼────────────────────┐
       │                 │                    │
 Market Engine    Analysis Engine       User/Security
       │                 │                    │
       │          Signal Engine        Spring Security
       │                 │                    │
       │        Probability Engine             │
       │                 │                    │
       │          Backtest Engine              │
       │                 │                    │
       └────────────┬────┴───────────────┬────┘
                    ▼                    ▼
               PostgreSQL           AI Tool API
                                         │
                                         ▼
                                    AI Analyst
                                         │
                          REST / WebSocket
                                         │
                        ┌────────────────┴────────────┐
                        ▼                             ▼
                  PC Web Browser               Android APK
                       Vue                       WebView
                                                    │
                                                   FCM
```

---

# 4. 기술 스택

## Backend

```text
Java
Spring Boot
Spring Security
Spring WebSocket
JPA 또는 MyBatis
```

## Database

```text
PostgreSQL
```

## Frontend

```text
Vue
Responsive Web
```

## Android

```text
Java

WebView
Firebase Cloud Messaging
Notification
Deep Link
```

## OS

개발 및 V1 운영:

```text
Windows 11
```

---

# 5. 글로벌 암호화폐 데이터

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

# 6. 국내 가격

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

# 7. 기술적 지표 계산 원칙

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

# 8. 기본 기술적 분석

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

# 9. Timeframe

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

# 10. 장기 추세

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

# 11. Support / Resistance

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

# 12. 지지/저항 상태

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

# 13. 사전 알림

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

# 14. 추세 상태·환경 분석·종합 BTC Regime

2026-09-08 개정: 기존 MA 중심 Regime은 **추세 상태(Trend State)**로 구분한다.
종합 BTC Regime은 추세와 여러 환경을 함께 판단하는 별도 계층이다. 추세 상태로의 화면/API 전환과 MA·고저점·거래량·ATR 보완은 6단계에서 구현했으며, 실제 종합 엔진은 후속 구현 대상이다. 계획 변경만으로 구현 완료로 처리하지 않는다.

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

# 15. 알트코인 분석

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

# 16. 무료 파생시장 데이터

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

# 17. Funding + OI 해석

예:

```text
PRICE ↑

OI ↑

Funding ↑↑
```

이면 레버리지 Long 과열 가능성을 높게 평가한다.

반대로 모든 데이터를 하나의 고정규칙으로 해석하지 않고 Price/OI/Funding 조합으로 판단한다.

---

# 18. Crypto Market Context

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

# 19. Macro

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

# 20. On-chain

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

# 21. Google Trends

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

# 22. ETF / 통합 Liquidation

무료 V1에서는 필수 제외한다.

Provider 구조만 마련한다.

```text
EtfFlowProvider

LiquidationProvider
```

향후 유료 또는 안정적인 무료 데이터 공급자를 연결할 수 있게 한다.

---

# 23. Provider Architecture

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

# 24. Provider 상태 감시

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

# 25. 데이터 품질 검사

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

# 26. Regime 기반 Signal Engine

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

# 27. Signal과 확률 분리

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

# 28. 백테스트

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

# 29. 백테스트 무결성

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

# 30. 사용자 관리

시스템은 처음부터 다중 사용자를 지원한다.

시장정보는 공용으로 사용하고 개인 투자정보만 사용자별 분리한다.

```text
SHARED

시장가격
Candle
Indicator
VIX
Funding
OI
Support
Signal
Backtest


PRIVATE

Portfolio
Transaction
Trade Plan
Watchlist
Alert
AI Chat
Risk Setting
Dashboard Setting
Device
```

---

# 31. 사용자 계정

V1 계정:

```text
username

password

display_name

role

status
```

선택적으로 이메일 저장.

Role:

```text
ADMIN

USER
```

Status:

```text
ACTIVE

LOCKED

DISABLED
```

---

# 32. 로그인

PC와 Android 모두 **동일한 웹 로그인 시스템**을 사용한다.

```text
사용자
   ↓
Vue Login
   ↓
Spring Security
   ↓
USERS
   ↓
Password 검증
   ↓
Session 생성
   ↓
Dashboard
```

Spring Security는 인증정보를 HTTP Session에 유지하는 방식을 지원하며 동시 세션 제어 기능도 제공한다.

---

# 33. V1 인증방식

V1에서는:

## Session + Secure Cookie

방식을 사용한다.

JWT를 처음부터 도입하지 않는다.

이유:

```text
PC = 동일 Web

Android = WebView

Backend = 동일 Spring Boot
```

구조라 서버 세션이 단순하고 관리하기 쉽다.

향후 외부 API나 완전 Native Client를 공개하면 OAuth2/OIDC/JWT 도입을 검토한다.

---

# 34. Android 로그인

Android 앱:

```text
Java Native Shell
      ↓
WebView
      ↓
/login
```

PC와 동일한 Vue 로그인 화면을 사용한다.

로그인 후 WebView가 Session Cookie를 유지한다.

```text
앱 시작
 ↓
Session 확인
 ↓

유효
→ Dashboard

만료
→ Login
```

---

# 35. 비밀번호 보안

비밀번호 원문을 DB에 저장하지 않는다.

```text
password
X

password_hash
O
```

Spring Security의 `PasswordEncoder`를 사용한다.

V1에서는 BCrypt 기반으로 시작하고 Cost 값은 실제 서버에서 성능 테스트 후 결정한다. Spring Security는 bcrypt와 같은 adaptive one-way password hashing을 지원한다.

예:

```text
USERS

username
kim

password_hash
$2a$...
```

---

# 36. USERS 테이블

```text
USERS

id                BIGINT PK

username          VARCHAR UNIQUE

email             VARCHAR

display_name      VARCHAR

password_hash     VARCHAR

role              VARCHAR

status            VARCHAR

failed_login_count

last_login_at

created_at

updated_at
```

---

# 37. 로그인 실패 대응

로그인 실패 횟수를 추적한다.

예:

```text
5회 연속 실패
       ↓
TEMPORARY LOCK
```

잠금시간과 실패횟수는 설정값으로 관리한다.

로그인 성공 시 실패 횟수를 초기화한다.

---

# 38. Session 보안

Session Cookie는 기본적으로 다음 속성을 요구한다.

```text
HttpOnly = true

Secure = true      // HTTPS 운영

SameSite 설정
```

또한 로그인 성공 시 새로운 Session ID를 사용하여 Session Fixation 공격에 대비한다.

---

# 39. CSRF

Session Cookie 기반 인증을 사용하므로 CSRF 보호를 유지한다.

Vue SPA와 Spring Security의 CSRF Token을 연동한다.

Spring Security는 로그인 사용자가 존재하는 웹 애플리케이션에 대해 CSRF 보호 기능을 제공하며 SPA를 위한 별도 구성도 지원한다.

```text
Vue
 │
 ├─ Session Cookie
 │
 └─ CSRF Token
       ↓
Spring Security
```

다음 요청은 CSRF 검증 대상이다.

```text
POST

PUT

PATCH

DELETE
```

---

# 40. 인증과 권한 분리

로그인했다고 모든 기능을 사용할 수 있는 것은 아니다.

```text
Authentication
= 누구인가?

Authorization
= 무엇을 할 수 있는가?
```

ADMIN과 USER 권한을 서버에서 검사한다.

화면 메뉴를 숨기는 것만으로 권한을 제어하지 않는다.

Backend에서도 반드시 권한을 검사한다.

예:

```text
ADMIN API
→ ADMIN만 허용
```

---

# 41. USER 기능

일반 사용자는:

```text
Dashboard

Market

AI Analyst

Watchlist

Portfolio

Trade Plan

Signal

Backtest

Alert

User Settings
```

사용 가능.

---

# 42. ADMIN 기능

관리자:

```text
사용자 목록

사용자 생성

사용자 활성/비활성

계정 잠금 해제

Role 관리

Provider 상태

Collector 상태

WebSocket 상태

Push 상태

DB 상태

서버 Health

애플리케이션 로그
```

등을 관리한다.

---

# 43. V1 회원 생성

V1은 불특정 사용자가 자유롭게 가입하는 서비스가 아니다.

따라서 초기에는:

```text
ADMIN
 ↓
사용자 생성
 ↓
사용자 최초 로그인
 ↓
비밀번호 변경
```

방식을 권장한다.

공개 회원가입과 이메일 인증은 V2로 둔다.

---

# 44. 사용자별 Watchlist

```text
USER_WATCHLIST

id

user_id

symbol

enabled

display_order

created_at
```

예:

```text
USER A

BTC
ETH
LINK
TAO


USER B

BTC
SOL
XRP
```

---

# 45. 사용자별 포트폴리오

```text
PORTFOLIO_POSITION

id

user_id

symbol

quantity

average_buy_price

currency

updated_at
```

예:

```text
BTC

0.15

Average
93,000,000 KRW
```

---

# 46. 거래 이력

평균단가만 저장하는 것이 아니라 매수/매도 이력도 관리한다.

```text
PORTFOLIO_TRANSACTION

id

user_id

symbol

type

quantity

price

fee

traded_at
```

이를 통해 서버가:

```text
보유수량

평단

평가손익

실현손익
```

을 계산한다.

---

# 47. 투자 설정

사용자별:

```text
risk_profile

max_risk_percent

reward_ratio

signal_alert_threshold

support_alert_percent
```

등을 관리한다.

예:

```text
투자성향
중립

1회 Risk
1%

Signal Alert
70+

Support 접근
1%
```

---

# 48. 사용자별 Alert

```text
USER_ALERT

id

user_id

symbol

alert_type

condition

threshold

enabled

last_triggered_at
```

예:

```text
USER A

BTC

MA120_APPROACH

1%
```

또는:

```text
BTC

SIGNAL_SCORE

>= 75
```

---

# 49. Push Device

```text
USER_DEVICE

id

user_id

device_name

platform

fcm_token

enabled

last_seen_at
```

한 사용자가 여러 휴대폰을 사용할 수 있게 한다.

---

# 50. 사용자별 Trade Plan

예:

> BTC 95M에 200만원 1차 매수

저장:

```text
TRADE_PLAN

id

user_id

symbol

action

target_price

amount

status

created_at
```

상태:

```text
PLANNED

TRIGGERED

COMPLETED

CANCELLED
```

---

# 51. 사용자별 AI 대화

```text
CHAT_SESSION

id

user_id

title

created_at

updated_at
```

```text
CHAT_MESSAGE

id

session_id

user_id

role

message

created_at
```

사용자는 자신의 대화만 조회할 수 있다.

---

# 52. AI와 개인 데이터 보안

이 부분은 매우 중요하다.

AI에게 다음 Tool을 제공하지 않는다.

```text
getPortfolio(userId)
```

대신:

```text
getMyPortfolio()
```

를 제공한다.

서버 내부에서:

```text
Spring Security
       ↓
Current Authenticated User
       ↓
user_id
       ↓
Portfolio
```

를 결정한다.

즉 LLM이 임의로:

```text
userId = 2
```

를 넣어서 다른 사용자의 포트폴리오를 조회할 수 없게 한다.

---

# 53. 모든 사용자 API 원칙

잘못된 방식:

```text
GET /portfolio?userId=17
```

일반 사용자 API에서는 가급적 사용하지 않는다.

권장 방식:

```text
GET /api/me/portfolio
```

서버:

```text
현재 로그인 사용자
       ↓
USER_ID
       ↓
조회
```

이 방식으로 IDOR 유형의 사용자 데이터 노출 가능성을 줄인다.

---

# 54. 데이터 격리

개인정보가 포함되는 거의 모든 테이블에는:

```text
user_id
```

를 필수로 둔다.

예:

```text
PORTFOLIO_POSITION

TRADE_PLAN

USER_ALERT

USER_DEVICE

CHAT_SESSION

USER_SETTING
```

조회/수정/삭제 시에도 항상 현재 사용자 조건을 적용한다.

예:

```text
WHERE id = ?
AND user_id = CURRENT_USER
```

---

# 55. 공용 데이터

다음 데이터에는 일반적으로 USER\_ID가 필요 없다.

```text
MARKET

CANDLE

INDICATOR

SUPPORT_RESISTANCE

MACRO_DATA

DERIVATIVES_DATA

ONCHAIN_DATA

MARKET_REGIME

SIGNAL

BACKTEST
```

BTC MA120을 사용자 수만큼 반복 계산하지 않는다.

---

# 56. 개인화 분석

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

# 57. AI Analyst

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

# 58. AI 응답 원칙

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

# 59. AI + UI 제어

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

# 60. PC UI

```text
┌──────────────────────────────────────────────────────────────┐
│ BTC WATCH 2028                ● LIVE        USER ▼   🔔 ⚙ │
├───────────┬───────────────────────────────┬──────────────────┤
│ WATCHLIST │ MARKET                        │ AI ANALYST       │
│           │                               │                  │
│ BTC       │ BTC Chart                     │ 지금 BTC 어때?   │
│ ETH       │                               │                  │
│ SOL       │ Resistance                    │ AI Answer...     │
│ LINK      │                               │                  │
│ TAO       │ MA120                         │                  │
│           │ Support                       │                  │
│           │                               │                  │
│           │ RSI VIX OI Funding            │ 질문 입력...     │
├───────────┴───────────────────────────────┴──────────────────┤
│ Portfolio │ Signal │ Backtest │ Macro │ Halving │ Alert    │
└──────────────────────────────────────────────────────────────┘
```

---

# 61. 사용자 메뉴

```text
내 프로필

내 포트폴리오

투자 설정

Push 설정

로그인 기기

Dashboard 설정

비밀번호 변경

로그아웃
```

---

# 62. Android

Android 앱은 Java Native Shell + WebView 구조다.

Native 역할:

```text
WebView

FCM

Notification

Deep Link

Login Session
```

웹 UI는 PC와 동일한 Vue 프로젝트를 사용한다.

---

# 63. Push

```text
Spring Boot
      ↓
Firebase Cloud Messaging
      ↓
USER_DEVICE
      ↓
Android
```

사용자별 Alert 조건을 확인한 후 해당 사용자의 기기에만 발송한다.

---

# 64. 로그아웃

로그아웃하면:

```text
Session invalidate

Security Context clear

Remember-Me 정보 제거
```

후 로그인 화면으로 이동한다.

Android WebView에서도 동일하게 적용한다.

---

# 65. 로그인 유지

V1에서는 선택적으로:

```text
☑ 로그인 유지
```

를 지원할 수 있다.

Spring Security/Spring Session은 Remember-Me와 세션 만료 정책을 연동할 수 있다.

일반 세션과 장기 로그인 유지 기간은 별도 설정한다.

---

# 66. 동시 로그인

기본적으로:

```text
PC Browser

+

Android
```

동시 로그인을 허용한다.

향후 설정에서:

```text
로그인 기기 목록

강제 로그아웃

최대 동시 Session
```

기능을 제공할 수 있다.

Spring Security는 사용자별 concurrent session control을 지원한다.

---

# 67. HTTPS

실제 외부접속 환경에서는:

```text
HTTP
X

HTTPS
O
```

를 원칙으로 한다.

특히:

```text
Password

Session Cookie

Portfolio

AI Chat

Push Device Token
```

등이 네트워크를 통과하기 때문에 외부 서비스 시 HTTPS를 필수로 한다.

---

# 68. API Key 보안

V1은 자동매매가 없으므로 거래용 Upbit/Binance API Key를 사용하지 않는 것을 우선한다.

시세 Public API만으로 가능한 데이터는 Public API를 사용한다.

향후 Secret이 필요한 Provider가 생기면:

```text
source code
X

Git repository
X

application.yml 평문
가급적 X
```

환경변수 또는 별도 Secret 설정으로 관리한다.

---

# 69. 로그 보안

애플리케이션 로그에 다음 정보를 그대로 기록하지 않는다.

```text
Password

Session ID

Cookie

FCM Token 전체

Provider API Secret

AI API Key
```

개인 금융정보 역시 필요 이상의 로그를 남기지 않는다.

---

# 70. 감사 로그

관리 행위는 별도 기록한다.

```text
AUDIT_LOG

admin_user_id

action

target_user_id

timestamp

result
```

예:

```text
ADMIN

DISABLE USER

USER 17

SUCCESS
```

---

# 71. Admin과 사용자 개인정보

ADMIN이라고 해서 일반 사용자의:

```text
AI 대화

Portfolio 상세

Trade Plan
```

을 무조건 열람하도록 만들지 않는다.

시스템 관리권한과 사용자 개인 투자정보 접근권한을 분리하는 방향으로 설계한다.

V1에서도 불필요한 개인정보 노출을 최소화한다.

---

# 72. PostgreSQL 주요 테이블

```text
USERS

USER_WATCHLIST

USER_INVESTMENT_SETTING

USER_DEVICE

USER_ALERT

USER_DASHBOARD_SETTING

PORTFOLIO_POSITION

PORTFOLIO_TRANSACTION

TRADE_PLAN

CHAT_SESSION

CHAT_MESSAGE


MARKET

CANDLE

INDICATOR

SUPPORT_RESISTANCE

MACRO_DATA

DERIVATIVES_DATA

CRYPTO_MARKET_DATA

ONCHAIN_DATA

MARKET_REGIME

SIGNAL

SIGNAL_RESULT

BACKTEST

BACKTEST_TRADE

PROVIDER_STATUS

AUDIT_LOG
```

---

# 73. 2028 Halving

다음 Bitcoin Halving을:

```text
현재 Block Height

남은 Block

최근 평균 Block Time

예상 Halving 날짜

D-Day
```

형태로 표시한다.

반감기 자체를 단독 매수 Signal로 사용하지 않고 장기 Market Context로 사용한다.

---

# 74. V1 자동매매 제외

V1:

```text
시장 관제
      ↓
Signal
      ↓
AI 분석
      ↓
Trade Plan
      ↓
Push
      ↓
Paper Trading
      ↓
Backtest
```

실제 주문은 하지 않는다.

충분한 검증 후 별도 V2 기능으로 검토한다.

---

# 75. V1 사용자/보안 기능 범위

반드시 구현:

```text
ID/Password 로그인

Spring Security

BCrypt Password

HTTP Session

Secure Cookie

CSRF

ADMIN / USER

사용자 활성/비활성

로그인 실패 관리

로그아웃

Watchlist

Portfolio

Transaction

Investment Settings

Trade Plan

User Alert

FCM Device

AI Chat History

Dashboard Setting

사용자별 데이터 격리

Admin Dashboard
```

---

# 76. V2 이후 검토

```text
Google Login

Kakao Login

Apple Login

Email Verification

2FA

Passkey

OAuth2/OIDC

Public API

JWT 기반 외부 Client

유료회원

사용자 구독등급

자동매매
```

---

# 77. V1 개발순서

2026-09-08 개정. 상세 범위·완료 기준·현재 상태는 [구현 단계 계획](구현%20단계%20계획.md)을 기준으로 한다.
이전 Phase 순서는 아래 순서로 대체하며, 완료된 기반 기능을 다시 구현하지 않는다.

1. 프로젝트 기반
2. 사용자·권한·로그인
3. Binance·Upbit 시장 수집
4. Candle·기술지표
5. Vue 실시간 대시보드
6. 지지·저항 Zone과 추세 상태 보완 — 구현 완료
7. 파생시장 환경 분석 Funding·OI — 다음 진행 대상
8. Macro·Crypto Context·On-chain
9. 종합 BTC Regime
10. Regime 기반 Signal Engine 0~100
11. Portfolio·Watchlist·Trade Plan
12. AI Analyst와 Tool Calling
13. 2022~2026 Backtest Engine
14. Walk-forward와 Historical Probability
15. Alert와 FCM Push
16. Android WebView APK
17. 2028 Halving 모듈
18. 통합·보안·출시 준비

핵심 선후관계는 **추세 분석 → 여러 환경 분석 → 종합 Regime → Signal**이다.
과거 검증에서는 당시 공개된 데이터만 사용하며 환경 역사 데이터가 부족한 구간은 제한 모델로 구분한다.

---

# 78. 시스템 핵심 데이터 구조

```text
                    SHARED MARKET DATA
                            │
             ┌──────────────┼──────────────┐
             │              │              │
          PRICE          SIGNAL        BACKTEST
             │              │              │
             └──────────────┼──────────────┘
                            │
              ┌─────────────┼─────────────┐
              │             │             │
            USER 1        USER 2        USER 3
              │             │             │
          Portfolio      Portfolio      Portfolio
          TradePlan      TradePlan      TradePlan
          Settings       Settings       Settings
              │             │             │
              ▼             ▼             ▼
          PERSONAL      PERSONAL      PERSONAL
         AI ANALYST    AI ANALYST    AI ANALYST
```

---

# 79. 최종 정의

무료 V1의 핵심은:

```text
GLOBAL MARKET
+
KOREA MARKET
+
TECHNICAL
+
DERIVATIVES
+
MACRO
+
CRYPTO MARKET
+
ON-CHAIN
+
USER ACCOUNT
+
PORTFOLIO
+
BACKTEST
+
AI ANALYST
```

를 하나로 연결하는 것이다.

시장 데이터와 분석 결과는 모든 사용자에게 공유하지만,

```text
Portfolio

Trade Plan

Watchlist

Alert

Risk Setting

AI Conversation

Device
```

는 사용자 계정별로 철저하게 분리한다.

AI는 자신이 사용자를 선택하지 않는다.

**Spring Security가 인증한 Current User를 서버가 결정하고, AI는 그 사용자에게 허용된 Tool만 호출한다.**

따라서 본 시스템의 최종 목표는:

> **무료 공개 데이터를 기반으로 글로벌·국내 암호화폐 시장을 실시간 관제하면서, 로그인한 각 사용자의 포트폴리오와 투자계획을 이해하고 자연어 대화를 통해 개인화된 분석을 제공하는 보안 중심의 AI 투자 관제 시스템**

으로 정의한다.
