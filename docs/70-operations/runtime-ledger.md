---
title: 서버 실행·연속성 장부
type: operation
status: active
owner: project
tags: [runtime, continuity, IR-05, IR-08]
related: [indicator-collection-quality]
updated: 2026-09-11
---

# 서버 실행·연속성 장부

Flyway V14부터 API 프로세스의 시작, 준비 완료, 1분 간격 생존 확인, 종료 결과를 PostgreSQL `application_runtime_session`에 남긴다. 이 장부는 지표 수집 실행 이력과 별개다. 서버가 살아 있었는지, 지표 수집기가 실행됐는지, 원천 데이터가 실제로 완전한지를 각각 다른 증거로 다룬다.

## 기록 범위

- 시작할 때 UUID 실행 ID와 `STARTING`을 저장하고, Spring 준비 완료 뒤 `READY`로 바꾼다.
- 준비 뒤 60초마다 현재 행의 `last_heartbeat_at`만 갱신한다. 매분 새 행을 만들지 않는다.
- 애플리케이션 종료 콜백이 DB 기록까지 마치면 `STOPPED_GRACEFULLY`, 준비 전에 종료되면 `STARTUP_FAILED`다.
- 다음 시작 시 종료 표시가 없는 이전 실행은 `INTERRUPTION_UNCONFIRMED`로 닫고, 이를 발견한 다음 실행 ID와 시각을 연결한다. 이는 강제 종료·PC 중단·DB 기록 실패 등을 구분한 확정 원인이 아니다.
- V14 적용 전 실행이나 중단은 소급 생성하지 않는다. 기존 3~4시간 중단도 이 장부만으로 복원하지 않는다.

`STOPPED_GRACEFULLY` 뒤 다음 시작까지는 기록된 정상 종료 구간, `STARTUP_FAILED` 뒤 다음 시작까지는 시작 실패 뒤 구간으로 표시한다. `INTERRUPTION_UNCONFIRMED`는 이전 마지막 생존 확인과 다음 시작 사이의 **관측 공백**이다. 정확한 장애 시작·복구 시각 또는 원인으로 표현하지 않는다.

## API와 화면

로그인 전용 `GET /api/v1/system/runtime-history`는 기본 24시간을 읽고 `hours=168`일 때만 7일을 읽는다. 추가·중복·지원하지 않는 파라미터는 400, 인증 실패는 401/403, 저장소 오류·500행 상한·5초 제한 초과는 503이다. 외부 호출이나 수집·발행·사용자 확인 쓰기를 실행하지 않는다.

응답 `runtime-history-v1`은 기준 시각, 범위, 60초 기록 주기, 현재 프로세스의 기록 오류 여부, 실행 목록과 관측 공백을 제공한다. 화면은 ‘수집·복구 상태’ 아래 접힌 ‘서버 실행 기록 · 24시간/7일’에서 요청할 때만 읽는다. 자동 갱신이나 가동률 백분율은 제공하지 않는다.

## 해석과 운영 한계

- 생존 기록이 있다고 개별 수집·저장·캔들 연속성이 정상인 것은 아니다. [지표 수집 이력](indicator-collection-quality.md)과 캔들 복구 상태를 함께 본다.
- 생존 기록 갱신 자체가 DB 장애로 실패할 수 있으며, 이때 현재 프로세스의 `runtimeStorageError`를 별도로 표시한다.
- 현재 `scripts/app.ps1`은 Windows 프로세스를 종료하므로 Spring 종료 콜백 완료를 보장하지 않는다. 이 도구로 정지한 실행은 다음 시작에서 원인 미확인 중단으로 분류될 수 있다.
- 단일 API 프로세스 운영을 기준으로 한다. 다중 인스턴스의 통합 가동률·호스트 식별·보존 기간·자동 삭제는 아직 구현하지 않았다.
- 백업 archive 읽기와 자동 테스트는 실제 장기 중단, 별도 DB 복원, 가동률 검증을 대신하지 않는다.

구조는 [현재 DB](../50-data/database-schema.md), 실행 절차는 [애플리케이션 생명주기](app-lifecycle.md), 실제 적용 상태는 [현재 구현 현황](../00-overview/current-status.md)을 따른다.

## 첫 적용 검증

2026-09-11 19:22~19:24 KST에 전체 백엔드604개·화면246개 테스트와 화면 빌드, 문서103개·내부 링크816개 검사를 통과한 실행 파일을 적용했다. PostgreSQL V14, 현재 실행 `READY`, 연속 두 heartbeat 갱신, Health UP, 신규 API 직접/프록시 비로그인401, 시작 WARN/ERROR0행·stderr0바이트를 확인했다. 적용 전 DB와 기존 JAR의 백업 archive 읽기는 성공했으며 계정·관심종목·확인 기준과 최초 공용 발행 해시를 보존했다. 실제 로그인 화면 조작·장기 중단·백업 복원·가동률 검증은 포함하지 않는다.
