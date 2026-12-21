---
title: 인증 API
type: api
status: active
owner: project
tags: [documentation, api]
related: [indicator-dynamics]
updated: 2026-09-11
---

# 인증 API

현재 Session 인증·CSRF 사용. 로그인은 Form 방식이며 JWT 발급 API가 아니다.

| Method | 경로 | 권한 | 설명 |
| --- | --- | --- | --- |
| `GET` | `/api/v1/auth/csrf` | 공개 | CSRF Header·Parameter 이름과 Token 발급 |
| `POST` | `/api/v1/auth/login` | 공개+CSRF | Form 방식 사용자명·비밀번호 로그인 |
| `GET` | `/api/v1/auth/me` | 로그인 | 현재 사용자 정보 조회 |
| `POST` | `/api/v1/auth/change-password` | 로그인+CSRF | 현재 비밀번호 확인 후 새 비밀번호 적용 |
| `POST` | `/api/v1/auth/logout` | 로그인+CSRF | Session과 Cookie 무효화 |
| `GET` | `/api/v1/admin/users` | ADMIN | 전체 사용자 조회 |
| `POST` | `/api/v1/admin/users` | ADMIN+CSRF | ADMIN 또는 USER 생성 |
| `PATCH` | `/api/v1/admin/users/{userId}/status` | ADMIN+CSRF | 계정 상태 변경 |
| `POST` | `/api/v1/admin/users/{userId}/unlock` | ADMIN+CSRF | 잠금과 실패 횟수 초기화 |

일반 인증 오류는 401 `AUTHENTICATION_FAILED`, 5번째 실패부터 또는 이미 잠긴 계정은 423 `ACCOUNT_LOCKED`다. 잠금 응답은 ISO Instant `lockedUntil`과 `Retry-After`를 제공하며 화면은 KST 해제 예정 시각을 표시한다. 존재하지 않거나 비활성인 계정은 잠금 정보로 계정 존재 여부를 추가 노출하지 않는다. 권한 오류는403이다. CSRF 토큰을 먼저 확보하고 세션 쿠키를 유지하며 비밀번호/쿠키를 문서에 기록하지 않는다.

- [로그인 기능](../30-features/login/index.md)
- [API 목차](index.md)
