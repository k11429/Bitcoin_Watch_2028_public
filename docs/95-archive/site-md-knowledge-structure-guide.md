---
title: 사용자 제공 MD 구조 가이드
type: overview
status: archived
owner: project
tags: [documentation, overview]
related: [indicator-dynamics]
updated: 2026-09-09
---

# 사이트 MD 문서 구조화 가이드

## 1. 목적

이 문서는 사이트 개발 과정에서 생성되는 Markdown(`.md`) 파일들을 단순한 문서 모음이 아니라,
**체계적인 프로젝트 지식베이스**로 관리하기 위한 가이드다.

핵심 아이디어는 다음 세 가지를 결합하는 것이다.

- **Docs-as-Code**: 문서를 코드처럼 Git으로 관리
- **MOC(Map of Content)**: 각 영역의 `index.md`가 허브 역할
- **ADR(Architecture Decision Record)**: 중요한 기술적 의사결정의 이유를 기록

이 구조를 사용하면 시간이 지나도 다음 질문에 빠르게 답할 수 있다.

- 이 기능은 어디에 정의되어 있는가?
- 왜 이 기술을 선택했는가?
- 로그인과 관련된 API/DB/보안 문서는 무엇인가?
- 아직 작성되지 않은 문서는 무엇인가?
- 특정 기능과 연관된 설계 문서를 한 번에 찾을 수 있는가?

---

# 2. 권장 전체 폴더 구조

```text
docs/
├─ README.md
│
├─ 00-overview/
│  ├─ index.md
│  ├─ project-overview.md
│  ├─ goals.md
│  └─ glossary.md
│
├─ 10-requirements/
│  ├─ index.md
│  ├─ functional.md
│  ├─ non-functional.md
│  └─ user-roles.md
│
├─ 20-architecture/
│  ├─ index.md
│  ├─ architecture-overview.md
│  ├─ frontend.md
│  ├─ backend.md
│  ├─ database.md
│  └─ authentication.md
│
├─ 30-features/
│  ├─ index.md
│  ├─ login/
│  │  ├─ index.md
│  │  ├─ flow.md
│  │  └─ api.md
│  │
│  ├─ dashboard/
│  │  └─ index.md
│  │
│  └─ notification/
│     └─ index.md
│
├─ 40-api/
│  ├─ index.md
│  ├─ api-overview.md
│  ├─ auth-api.md
│  └─ market-api.md
│
├─ 50-data/
│  ├─ index.md
│  ├─ database-schema.md
│  ├─ user.md
│  └─ price-data.md
│
├─ 60-ui/
│  ├─ index.md
│  ├─ screens.md
│  ├─ components.md
│  └─ responsive.md
│
├─ 70-operations/
│  ├─ index.md
│  ├─ deployment.md
│  ├─ monitoring.md
│  └─ security.md
│
├─ 80-decisions/
│  ├─ index.md
│  ├─ ADR-001-database.md
│  ├─ ADR-002-authentication.md
│  └─ ADR-003-market-data.md
│
└─ 90-troubleshooting/
   ├─ index.md
   ├─ common-errors.md
   └─ deployment-errors.md
```

---

# 3. 폴더별 역할

## 00-overview

프로젝트 전체를 이해하기 위한 문서.

예:

- 프로젝트 개요
- 목표
- 범위
- 용어집
- 주요 기술 스택

---

## 10-requirements

"무엇을 만들어야 하는가"를 정의한다.

예:

- 기능 요구사항
- 비기능 요구사항
- 사용자 역할
- 권한
- 서비스 범위

---

## 20-architecture

"어떻게 만들 것인가"를 정의한다.

예:

- 전체 시스템 구조
- Frontend
- Backend
- DB
- 인증
- 외부 연동

---

## 30-features

실제 기능 단위 문서.

예:

```text
login/
dashboard/
notification/
portfolio/
market-analysis/
```

기능마다 작은 문서 묶음을 만든다.

```text
login/
├─ index.md
├─ flow.md
├─ api.md
└─ validation.md
```

---

## 40-api

API 설계를 집중 관리한다.

예:

- 인증 API
- 사용자 API
- 시세 API
- 알림 API

---

## 50-data

데이터와 DB 구조를 관리한다.

예:

- DB Schema
- Entity
- Table 정의
- 데이터 수집 주기
- 데이터 보관 정책

---

## 60-ui

화면 및 UX 문서.

예:

- 화면 정의
- 컴포넌트
- 반응형 정책
- 모바일 WebView

---

## 70-operations

운영 관련 문서.

예:

- 배포
- 로그
- 모니터링
- 장애 대응
- 보안
- 백업

---

## 80-decisions

ADR 저장 영역.

기술적으로 중요한 결정은 반드시 기록한다.

---

## 90-troubleshooting

실제 장애와 해결 방법을 기록한다.

예:

```text
apache-500-error.md
oracle-connection-error.md
websocket-timeout.md
```

---

# 4. MOC(Map of Content)

각 폴더에는 가능하면 `index.md`를 둔다.

`index.md`는 그 영역의 "목차 + 설명 + 연결 허브" 역할을 한다.

예:

```markdown
# 사용자 인증

## 개요

사용자 로그인, JWT 발급, Refresh Token 및 권한 관리를 담당한다.

## 관련 문서

- [로그인 흐름](./flow.md)
- [인증 API](./api.md)
- [사용자 데이터](../../50-data/user.md)
- [보안 정책](../../70-operations/security.md)

## 주요 기능

- 로그인
- 로그아웃
- 토큰 갱신
- 비밀번호 변경
- 권한 관리

## 관련 결정

- [ADR-002 인증 방식 결정](../../80-decisions/ADR-002-authentication.md)
```

이 방식의 장점은 파일이 폴더 구조로만 연결되는 것이 아니라
**문서끼리 의미적으로 연결된다는 것**이다.

---

# 5. Markdown Front Matter

모든 문서 상단에 메타데이터를 붙이는 것을 권장한다.

```markdown
---
title: 사용자 로그인
type: feature
status: active
owner: backend
tags:
  - auth
  - security
related:
  - authentication
  - user
updated: 2026-09-09
---

# 사용자 로그인
```

---

# 6. 권장 Front Matter 필드

## title

문서 제목.

```yaml
title: 사용자 로그인
```

## type

문서 종류.

권장 값:

```text
overview
requirement
architecture
feature
api
data
ui
operation
decision
troubleshooting
```

## status

문서 상태.

권장 값:

```text
draft
active
deprecated
archived
```

## owner

담당 영역.

예:

```text
frontend
backend
database
infra
security
```

## tags

검색 및 AI 분석용 태그.

예:

```yaml
tags:
  - auth
  - security
  - jwt
```

## related

관련 개념.

```yaml
related:
  - user
  - authentication
  - permission
```

## updated

최종 수정일.

```yaml
updated: 2026-09-09
```

---

# 7. 표준 Markdown 링크 사용

Obsidian 스타일 링크:

```text
[[사용자 인증]]
```

보다는 가능하면 표준 Markdown 링크를 사용한다.

```markdown
[사용자 인증](../architecture/authentication.md)
```

이유:

- GitHub에서 동작
- VS Code에서 동작
- 정적 사이트 생성기에서 동작
- 다른 Markdown 도구와 호환
- AI/자동화 도구에서 처리하기 쉬움

---

# 8. ADR (Architecture Decision Record)

ADR은 중요한 기술적 결정의 "결론"이 아니라
**왜 그렇게 결정했는지를 기록하는 문서**다.

파일명 예:

```text
ADR-001-use-postgresql.md
ADR-002-use-jwt.md
ADR-003-use-upbit-websocket.md
```

---

# 9. ADR 기본 템플릿

```markdown
# ADR-003 Upbit WebSocket 사용

## 상태

Accepted

## 배경

실시간 코인 가격을 받아야 한다.

후보:

- REST Polling
- Upbit WebSocket
- Binance WebSocket

## 결정

국내 원화 시세는 Upbit WebSocket을 사용한다.

## 이유

- 실시간성
- 무료
- 구현 난이도가 낮음

## 단점

업비트만 사용할 경우 글로벌 시장 데이터가 부족하다.

## 향후

Binance 가격 데이터를 추가한다.
```

---

# 10. 기능 문서 기본 템플릿

```markdown
---
title: 기능명
type: feature
status: draft
owner: backend
tags: []
related: []
updated: YYYY-MM-DD
---

# 기능명

## 목적

이 기능이 필요한 이유.

## 사용자 시나리오

사용자가 어떤 상황에서 이 기능을 사용하는지 작성한다.

## 기능 요구사항

- 요구사항 1
- 요구사항 2

## 처리 흐름

1. 사용자 요청
2. 서버 검증
3. 데이터 처리
4. 결과 반환

## API

관련 API 링크.

## 데이터

관련 DB 문서 링크.

## 예외 처리

발생 가능한 오류와 처리 방법.

## 보안

인증/인가/입력값 검증 등의 보안 항목.

## 관련 문서

- 관련 문서 1
- 관련 문서 2

## 관련 ADR

- ADR-XXX
```

---

# 11. API 문서 기본 템플릿

```markdown
---
title: 사용자 로그인 API
type: api
status: active
owner: backend
tags:
  - api
  - auth
updated: YYYY-MM-DD
---

# 사용자 로그인 API

## Endpoint

POST /api/auth/login

## Request

```json
{
  "id": "user01",
  "password": "password"
}
```

## Response

```json
{
  "accessToken": "...",
  "refreshToken": "..."
}
```

## Error

| Code | 설명 |
|---|---|
| 400 | 요청 오류 |
| 401 | 인증 실패 |
| 500 | 서버 오류 |

## 관련 문서

- [사용자 인증](../20-architecture/authentication.md)
- [사용자 테이블](../50-data/user.md)
```

---

# 12. 장애 문서 기본 템플릿

```markdown
---
title: 장애명
type: troubleshooting
status: active
tags:
  - troubleshooting
updated: YYYY-MM-DD
---

# 장애명

## 발생 일시

YYYY-MM-DD HH:mm

## 증상

발생한 현상을 기록한다.

## 영향

사용자/시스템 영향.

## 원인

확인된 원인.

## 분석 과정

1. 로그 확인
2. 시스템 상태 확인
3. 원인 후보 제거
4. 최종 원인 확인

## 해결 방법

실제 적용한 해결 방법.

## 재발 방지

향후 개선 사항.

## 관련 문서

- 관련 시스템 문서
- 관련 ADR
```

---

# 13. 문서 작성 핵심 원칙

## 원칙 1. 한 MD에는 하나의 주제만

나쁜 예:

```text
server.md
```

안에 Apache, Tomcat, Redis, DB, 배포 절차가 모두 존재.

좋은 예:

```text
apache.md
tomcat.md
redis.md
database.md
deployment.md
```

---

## 원칙 2. 폴더마다 index.md

폴더의 목적과 관련 문서들을 한눈에 볼 수 있게 한다.

---

## 원칙 3. 관련 문서끼리 링크

문서를 단순히 폴더에 넣는 것으로 끝내지 않는다.

예:

```markdown
## 관련 문서

- [사용자 테이블](../../50-data/user.md)
- [JWT 인증](../../20-architecture/authentication.md)
- [보안 정책](../../70-operations/security.md)
```

---

## 원칙 4. 결정은 ADR로 남긴다

"무엇을 사용했다"보다

"왜 그것을 사용했는가"

를 남기는 것이 중요하다.

---

## 원칙 5. Front Matter 사용

메타데이터가 있어야 검색, 자동 분류, AI 분석이 쉬워진다.

---

# 14. AI와 결합했을 때 가능한 질문

이 구조로 문서를 관리하면 AI에게 다음과 같은 질문을 할 수 있다.

```text
status가 draft인 문서만 찾아줘.
```

```text
security 태그가 붙은 문서를 전부 검토해줘.
```

```text
authentication과 관련된 문서를 전부 요약해줘.
```

```text
로그인 기능과 연관된 API, DB, 보안 문서를 찾아줘.
```

```text
프로젝트에서 아직 구현되지 않은 기능을 정리해줘.
```

```text
ADR 기준으로 현재 기술 스택을 선택한 이유를 설명해줘.
```

```text
최근 장애 문서들을 분석해서 반복되는 원인을 찾아줘.
```

---

# 15. AI가 이해하기 좋은 문서 구조

AI를 사용할 계획이라면 문서를 너무 길게 만들지 않는 것이 좋다.

권장:

```text
한 파일 = 한 개념
```

예:

```text
authentication.md
jwt.md
refresh-token.md
login-flow.md
permission.md
```

피할 구조:

```text
security-all-in-one.md
```

파일 하나에 인증, 인가, 암호화, API 보안, 개인정보, 로그 정책 등을 모두 넣는 방식.

---

# 16. 권장 문서 관계

예를 들어 로그인 기능은 다음처럼 연결할 수 있다.

```text
                         ┌──────────────┐
                         │ login/index  │
                         └──────┬───────┘
                                │
                 ┌──────────────┼──────────────┐
                 │              │              │
                 ▼              ▼              ▼
           login-flow       auth-api       user-data
                 │              │              │
                 └──────────────┼──────────────┘
                                │
                                ▼
                         authentication
                                │
                                ▼
                           security
                                │
                                ▼
                           ADR-002
```

이런 구조가 문서 기반 지식 그래프다.

---

# 17. 루트 README.md 예시

```markdown
# Project Documentation

## 프로젝트 개요

- [프로젝트 소개](./00-overview/project-overview.md)
- [목표](./00-overview/goals.md)

## 요구사항

- [기능 요구사항](./10-requirements/functional.md)
- [비기능 요구사항](./10-requirements/non-functional.md)

## Architecture

- [Architecture Overview](./20-architecture/architecture-overview.md)
- [Frontend](./20-architecture/frontend.md)
- [Backend](./20-architecture/backend.md)
- [Database](./20-architecture/database.md)

## Features

- [로그인](./30-features/login/index.md)
- [Dashboard](./30-features/dashboard/index.md)
- [Notification](./30-features/notification/index.md)

## API

- [API Overview](./40-api/api-overview.md)

## Data

- [Database Schema](./50-data/database-schema.md)

## Operations

- [Deployment](./70-operations/deployment.md)
- [Monitoring](./70-operations/monitoring.md)
- [Security](./70-operations/security.md)

## Decisions

- [Architecture Decision Records](./80-decisions/index.md)

## Troubleshooting

- [Troubleshooting](./90-troubleshooting/index.md)
```

---

# 18. 프로젝트가 커질 때의 확장 구조

규모가 커지면 다음 영역을 추가할 수 있다.

```text
docs/
├─ 35-use-cases/
├─ 45-integrations/
├─ 55-domain/
├─ 65-testing/
├─ 75-infrastructure/
├─ 85-rfc/
└─ 95-archive/
```

## integrations

외부 시스템 연동.

예:

```text
upbit.md
binance.md
telegram.md
google-trends.md
```

## domain

비즈니스 도메인 정의.

예:

```text
user.md
asset.md
portfolio.md
market.md
signal.md
```

## testing

테스트 정책.

예:

```text
unit-test.md
integration-test.md
e2e-test.md
```

## infrastructure

서버/인프라 문서.

예:

```text
docker.md
nginx.md
database-server.md
monitoring.md
```

---

# 19. 코인 시세 추적 사이트에 적용한 예

```text
docs/
├─ 00-overview/
│  ├─ project-overview.md
│  └─ goals.md
│
├─ 10-requirements/
│  ├─ market-monitoring.md
│  ├─ technical-analysis.md
│  ├─ notification.md
│  └─ user-management.md
│
├─ 20-architecture/
│  ├─ architecture-overview.md
│  ├─ backend.md
│  ├─ frontend.md
│  ├─ authentication.md
│  └─ realtime-data.md
│
├─ 30-features/
│  ├─ market-dashboard/
│  ├─ portfolio/
│  ├─ support-resistance/
│  ├─ buy-sell-signal/
│  ├─ alert/
│  └─ ai-chat/
│
├─ 40-api/
│  ├─ market-api.md
│  ├─ portfolio-api.md
│  ├─ signal-api.md
│  └─ user-api.md
│
├─ 45-integrations/
│  ├─ upbit.md
│  ├─ binance.md
│  ├─ fear-greed-index.md
│  ├─ google-trends.md
│  └─ vix.md
│
├─ 50-data/
│  ├─ user.md
│  ├─ coin.md
│  ├─ price.md
│  ├─ indicator.md
│  └─ signal.md
│
├─ 60-ui/
│  ├─ dashboard.md
│  ├─ chart.md
│  ├─ portfolio.md
│  └─ mobile.md
│
├─ 70-operations/
│  ├─ deployment.md
│  ├─ security.md
│  ├─ monitoring.md
│  └─ backup.md
│
├─ 80-decisions/
│  ├─ ADR-001-backend-language.md
│  ├─ ADR-002-database.md
│  ├─ ADR-003-upbit-websocket.md
│  └─ ADR-004-authentication.md
│
└─ 90-troubleshooting/
```

---

# 20. 최종 권장 규칙

프로젝트 전체에서 다음 규칙만 일관되게 지켜도 문서 품질이 크게 올라간다.

1. **한 Markdown 파일에는 하나의 주제만 작성한다.**
2. **각 주요 폴더에는 `index.md`를 둔다.**
3. **관련 문서끼리는 표준 Markdown 링크로 연결한다.**
4. **중요한 기술적 결정은 ADR로 남긴다.**
5. **모든 문서에 Front Matter를 붙인다.**
6. **문서 상태를 draft / active / deprecated / archived로 관리한다.**
7. **문서 제목과 파일 이름은 의미가 명확하게 만든다.**
8. **장애 해결 기록은 Troubleshooting에 남긴다.**
9. **오래된 문서는 삭제하지 말고 필요하면 archive한다.**
10. **README.md가 전체 문서의 시작점이 되도록 한다.**

---

# 21. 최종 목표

좋은 Markdown 문서 구조의 목표는 단순히 파일을 예쁘게 정리하는 것이 아니다.

최종적으로는 다음 구조를 만드는 것이다.

```text
코드
  ↕
설계 문서
  ↕
기능 문서
  ↕
API
  ↕
데이터
  ↕
운영
  ↕
ADR
  ↕
장애 기록
```

그리고 이 모든 문서가 서로 링크된다.

이렇게 구성하면 Markdown 폴더 자체가 하나의

**프로젝트 지식 그래프(Project Knowledge Graph)**

가 된다.

이 구조는 GitHub, VS Code, Obsidian, AI/RAG 시스템과 모두 잘 맞으며,
향후 AI에게 프로젝트 전체를 분석하게 할 때도 매우 유리하다.
