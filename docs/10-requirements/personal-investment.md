---
title: 개인 투자 정보
type: requirement
status: active
owner: project
tags: [documentation, requirement]
related: [indicator-dynamics]
updated: 2026-09-09
---

# 개인 투자 정보

기존 V1 요구사항의 해당 장을 보존한다. 원래 장 번호는 추적용이다. 아래 내용은 목표 범위이며 [현재 구현](../00-overview/current-status.md)과 구분한다. 개발 순서는 [개정 계획](../00-overview/implementation-plan.md)을 따른다.

## 2026-09-09 리뷰 후속 범위

- 11A의 작은 알트 Watchlist/ALT-BTC 비교와 11B의 비중·현금·가상 손실 노출을 분리한다. P0 경고 결함 해소와 각 데이터 계약을 갖추면 Signal/AI와 독립적으로 진행할 수 있으나 아직 미구현이다.
- 아래 Symbol 중심 목록은 최초 요구 예시이지 확정 DB 스키마가 아니다. 거래소/시장키·통화·평가 시각, 거래 원장·수수료·현금과 사용자 격리 계약을 구현 전에 보완한다. 예시 종목은 실제 수집 대상 선정이 아니다.
- 가상 하락 손실은 사용자가 정한 시나리오이며 수익 확률·매매 추천과 분리한다. Trade Plan 상태 변경을 실제 주문으로 연결하지 않는다.
- 마지막 확인 이후 변화·사실 기반 앱 내 알림(15A)은 Signal Alert·기기 Push(15B)와 별개다. 중복/확정/만료·사용자별 읽음 상태 정책이 먼저 필요하다.
- 구체 수용 기준은 [IR-07·09~11](../00-overview/investment-improvement-plan-2026-09-09.md)을 따른다.

## 44. 사용자별 Watchlist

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


## 45. 사용자별 포트폴리오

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


## 46. 거래 이력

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


## 47. 투자 설정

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


## 48. 사용자별 Alert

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


## 49. Push Device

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


## 50. 사용자별 Trade Plan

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


## 51. 사용자별 AI 대화

아래는 영속 대화의 목표 스키마다. 2026-09-10 구현한 [AI 해설12A](../30-features/ai-explanation-chat.md)는 개인정보·포트폴리오를 다루지 않고 PostgreSQL에 대화를 저장하지 않으며, 계정별 프로세스 메모리에서 최대30분만 유지한다. `CHAT_SESSION`/`CHAT_MESSAGE` 구현 완료로 해석하지 않는다.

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



## 관련 문서

- [요구사항 목차](index.md)
- [지표 변화 추가 요구](indicator-dynamics.md)
