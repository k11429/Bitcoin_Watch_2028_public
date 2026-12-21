---
title: 로그인 기능
type: feature
status: active
owner: project
tags: [documentation, feature]
related: [indicator-dynamics]
updated: 2026-09-11
---

# 로그인 기능

현재 Session 기반 로그인과 ADMIN/USER 권한을 사용한다. 가이드의 JWT 예시는 이 프로젝트의 결정이 아니다.


### 사용자 모델

- Role: `ADMIN`, `USER`
- Status: `ACTIVE`, `LOCKED`, `DISABLED`
- 사용자명은 정규화한 후 유일하게 관리
- 이메일, 표시 이름, 마지막 로그인 시각, 생성·수정 시각 저장
- 최초 생성된 계정은 비밀번호 변경이 필요한 상태로 시작
- 관리자 작업은 `audit_log`에 작업자, 대상, 결과, 상세 내용과 함께 기록

### 인증과 보안 정책

- 서버 측 HTTP Session 인증
- 로그인 성공 시 Session ID 변경으로 Session Fixation 방어
- 계정당 최대 동시 Session 4개, 새 로그인 시 오래된 Session 만료
- Session 기본 만료 시간 30분
- `JSESSIONID` Cookie에 `HttpOnly`, `SameSite=Lax` 적용
- HTTPS 배포 환경에서 `SESSION_COOKIE_SECURE=true`로 Secure Cookie 활성화
- BCrypt 기본 Cost 12로 비밀번호 단방향 저장
- 비밀번호는 12자 이상, 영문·숫자·특수문자를 모두 포함하고 UTF-8 72바이트 이하
- 로그인 5회 실패 시 15분 임시 잠금, 성공 시 실패 횟수 초기화
- 모든 상태 변경 요청에 CSRF 검증 적용
- 일반 인증 실패는 JSON 401, 임시 잠금은 JSON 423과 해제 예정 시각, 권한 부족은 JSON 403으로 응답
- 사용자 객체의 문자열 표현에서 비밀번호 Hash 제외

### 초기 관리자

다음 환경변수가 설정되어 있고 사용자 테이블이 비어 있을 때만 초기 관리자를 생성한다.

```text
BOOTSTRAP_ADMIN_USERNAME
BOOTSTRAP_ADMIN_PASSWORD
BOOTSTRAP_ADMIN_DISPLAY_NAME
```

초기 비밀번호는 설정 파일이나 문서에 저장하지 않으며, 최초 로그인 후 변경하도록 강제한다.

### 화면

- CSRF Token을 먼저 발급받은 뒤 로그인 요청
- 로그인 Session이 있으면 현재 사용자와 Role 표시
- 최초 로그인 사용자의 비밀번호 변경 Form 표시
- 로그아웃 후 인증 화면으로 복귀
- 로딩·통신 오류·일반 인증 실패 메시지를 표시하고, 잠금은 별도 경고 상자와 KST 해제 예정 시각으로 구분
- PC와 모바일 화면 폭 대응


## 관련 문서

- [인증 API](../../40-api/auth-api.md)
- [현재 DB](../../50-data/database-schema.md)
- [운영](../../70-operations/index.md)
- [기능 목차](../index.md)
