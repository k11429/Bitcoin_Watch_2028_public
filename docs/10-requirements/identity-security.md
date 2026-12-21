---
title: 사용자·인증·보안
type: requirement
status: active
owner: project
tags: [documentation, requirement]
related: [indicator-dynamics]
updated: 2026-09-09
---

# 사용자·인증·보안

기존 V1 요구사항의 해당 장을 보존한다. 원래 장 번호는 추적용이다. 아래 내용은 목표 범위이며 [현재 구현](../00-overview/current-status.md)과 구분한다. 개발 순서는 [개정 계획](../00-overview/implementation-plan.md)을 따른다.

## 30. 사용자 관리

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


## 31. 사용자 계정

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


## 32. 로그인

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


## 33. V1 인증방식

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


## 34. Android 로그인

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


## 35. 비밀번호 보안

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


## 36. USERS 테이블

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


## 37. 로그인 실패 대응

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


## 38. Session 보안

Session Cookie는 기본적으로 다음 속성을 요구한다.

```text
HttpOnly = true

Secure = true      // HTTPS 운영

SameSite 설정
```

또한 로그인 성공 시 새로운 Session ID를 사용하여 Session Fixation 공격에 대비한다.

---


## 39. CSRF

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


## 40. 인증과 권한 분리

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


## 41. USER 기능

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


## 42. ADMIN 기능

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


## 43. V1 회원 생성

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


## 52. AI와 개인 데이터 보안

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


## 53. 모든 사용자 API 원칙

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


## 54. 데이터 격리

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


## 55. 공용 데이터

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


## 64. 로그아웃

로그아웃하면:

```text
Session invalidate

Security Context clear

Remember-Me 정보 제거
```

후 로그인 화면으로 이동한다.

Android WebView에서도 동일하게 적용한다.

---


## 65. 로그인 유지

V1에서는 선택적으로:

```text
☑ 로그인 유지
```

를 지원할 수 있다.

Spring Security/Spring Session은 Remember-Me와 세션 만료 정책을 연동할 수 있다.

일반 세션과 장기 로그인 유지 기간은 별도 설정한다.

---


## 66. 동시 로그인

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


## 67. HTTPS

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


## 68. API Key 보안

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


## 69. 로그 보안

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


## 70. 감사 로그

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


## 71. Admin과 사용자 개인정보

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



## 관련 문서

- [요구사항 목차](index.md)
- [지표 변화 추가 요구](indicator-dynamics.md)
