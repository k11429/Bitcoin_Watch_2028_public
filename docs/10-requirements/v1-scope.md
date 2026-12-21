---
title: V1 범위와 원칙
type: requirement
status: active
owner: project
tags: [documentation, requirement]
related: [indicator-dynamics]
updated: 2026-09-09
---

# V1 범위와 원칙

기존 V1 요구사항의 해당 장을 보존한다. 원래 장 번호는 추적용이다. 아래 내용은 목표 범위이며 [현재 구현](../00-overview/current-status.md)과 구분한다. 개발 순서는 [개정 계획](../00-overview/implementation-plan.md)을 따른다.

## 1. 프로젝트 목표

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


## 2. V1 기본 원칙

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


## 74. V1 자동매매 제외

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


## 75. V1 사용자/보안 기능 범위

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


## 76. V2 이후 검토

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


## 79. 최종 정의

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


## 관련 문서

- [요구사항 목차](index.md)
- [지표 변화 추가 요구](indicator-dynamics.md)
