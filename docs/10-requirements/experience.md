---
title: 화면·모바일·알림
type: requirement
status: active
owner: project
tags: [documentation, requirement]
related: [indicator-dynamics]
updated: 2026-09-09
---

# 화면·모바일·알림

기존 V1 요구사항의 해당 장을 보존한다. 원래 장 번호는 추적용이다. 아래 내용은 목표 범위이며 [현재 구현](../00-overview/current-status.md)과 구분한다. 개발 순서는 [개정 계획](../00-overview/implementation-plan.md)을 따른다.

## 60. PC UI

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


## 61. 사용자 메뉴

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


## 62. Android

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


## 63. Push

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


## 73. 2028 Halving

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



## 관련 문서

- [요구사항 목차](index.md)
- [지표 변화 추가 요구](indicator-dynamics.md)
