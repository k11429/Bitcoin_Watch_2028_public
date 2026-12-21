---
title: 현재 데이터베이스
type: data
status: active
owner: project
tags: [documentation, data]
related: [indicator-dynamics]
updated: 2026-09-17
---

# 현재 데이터베이스

PostgreSQL 런타임을 사용하며 소스의 마이그레이션은 Flyway V1~V16이다. 아래는 소스의 테이블 요약이며 운영 서버의 실제 적용 버전은 [현재 현황](../00-overview/current-status.md)을 따른다. 전체 컬럼/제약은 [마이그레이션 원본](../../backend/src/main/resources/db/migration/V1__create_system_metadata.sql)을 시작으로 확인한다.

## Flyway V16 — 관심 알트 장기 백테스트 원천

[V16](../../backend/src/main/resources/db/migration/V16__create_alt_backtest_history.sql)은 `alt_backtest_candle`에 거래소·종목·주기·시작 시각을 키로 과거 OHLCV와 원천 사건/실제 수신/저장 시각을 보존한다. 가격·거래량은 10진 문자열로 저장하여 고정 scale 변환을 피한다. `alt_backtest_history_range`는 정확한 수집 범위별 커서·상태·페이지 수·오류를 저장한다. 오류 때 커서를 진전시키거나 다른 요청 범위의 커서를 그대로 재사용하지 않는다. BTC 캔들·현재 분석 캐시·계정/개인 판단 기록을 덮어쓰지 않는 추가형 변경이다. 상세 보관/재개/계산 경계는 [알트 장기 백테스트](../30-features/alt-backtest.md)를 따른다. 실제 V16 적용은 현재 현황과 구분한다.

## Flyway V15 — 개인 투자 기준·판단 기록

[V15](../../backend/src/main/resources/db/migration/V15__create_investment_workspace.sql)는 계정당 활성 BTC 기준 `investment_plan`, 변경 전 기준도 보존하는 `investment_plan_version`, 당시 근거와 판단을 담는 `investment_decision`을 추가한다. 기준 버전과 요청 ID의 유일성 및 계정/기준 버전 참조를 적용한다. 숫자는 10진 문자열로 왕복하며, 개인 기준과 판단은 AI 설명 문맥에 연결하지 않는다. 자동 거래·실현 손익·백테스트 결과가 아니며 [기능 계약](../30-features/investment-workspace.md)을 따른다.

## Flyway V14 — 서버 실행·연속성 장부

[V14](../../backend/src/main/resources/db/migration/V14__create_application_runtime_ledger.sql)는 `application_runtime_session`에 API 프로세스의 시작·준비·마지막 1분 생존 확인·정상 종료 또는 다음 시작에서 발견한 원인 미확인 중단을 저장한다. V14 이전 중단을 소급 생성하지 않고, 지표 수집 실행·원천 데이터 완전성·가동률과도 합산하지 않는다. 상태와 시각의 제약, 조회 범위 및 운영 한계는 [서버 실행·연속성 장부](../70-operations/runtime-ledger.md)를 따른다.

## Flyway V13 — 정산 전 Funding 수집 실행

[V13](../../backend/src/main/resources/db/migration/V13__create_funding_quote_run.sql)은 `funding_quote_run`에 실행 UUID·공급자·시작/결과 기록 시각·성공/원천 실패/저장 실패를 보존한다. 기존 V12 값과 마지막 상태로 과거 실행을 생성하지 않는다. 공급자 FK·결과/시각 제약·범위 인덱스와 성공 원자성, 집계 범위는 [실행 기록 계약](funding-quote-executions.md)을 따른다.

## Flyway V12 — 정산 전 Funding 관측

[V12](../../backend/src/main/resources/db/migration/V12__create_funding_quote_history.sql)은 공용`funding_quote`(공급자·원천 관측시각 복합 PK, 최초 수신시각·요율 원정밀도 문자열·다음 정산·확인된 주기·원천 URL)와`funding_quote_collection`(시도·성공/실패 상태)을 추가한다. 중복 수신은 최초 수신시각을 유지하고 동일 원천 시각의 내용 충돌은 덮어쓰지 않는다. 실제 정산 이력·기존 수집 상태·공용 발행 원문과 분리하며 재시작 후 이전 값/실패 상태를 복원한다. [계산·결측·조회 범위](../30-features/market-analysis/derivatives-multi-window.md). 보존 기간/자동 삭제 정책은 아직 없다.

## Flyway V11 — 개인 관심종목과 공용 비교 캐시

[V11](../../backend/src/main/resources/db/migration/V11__create_personal_watchlist.sql)은 `personal_watchlist`(사용자·거래소·종목 복합 PK), `watchlist_membership_event`(등록/제거 사건), `watchlist_market_cache`(시장별 최신 시세·일봉 JSON 캐시)를 추가한다. 사용자 잠금으로 동시 변경을 직렬화하며 목록과 등록 사건을 함께 커밋한다. 공용 캐시는 최신 비교용이고 원천 정정/과거 가용성 이력이 보존된 백테스트 원장이 아니다. 기존 BTC 캔들·Regime·발행 본문은 변경하지 않는다. Signal 미리보기는 읽기 전용 계산으로 별도 Signal 테이블을 만들지 않는다. [API와 화면 범위](../60-ui/watchlist-and-signal.md).

알트 Signal v0.2는 같은 캐시 테이블의 `SIGNAL:<provider>:<symbol>` 키에 최근 4시간 마감 캔들 최대 200개를 저장한다. 일반 시세/일봉 키와 분리하며 새 DDL은 없다. 이것은 최신 분석용 입력 캐시이며 과거 Signal 점수 이력은 저장하지 않는다.


### Flyway V1

- `system_metadata`: 시스템 Schema Metadata
- 초기 Schema 표식 `foundation-v1` 저장

### Flyway V2

- `users`: 계정, Role, 상태, BCrypt Hash, 잠금, 최초 비밀번호 변경 여부
- `audit_log`: 관리자 사용자 생성·상태 변경·잠금 해제 이력
- 사용자명 Unique Constraint
- Role과 Status Check Constraint
- 감사 로그 발생 시각과 작업자 Index

### Flyway V3

- `market_candles`: 거래소별·종목별·타임프레임별 OHLCV
- 동일 Candle 중복 방지 Unique Constraint
- Provider·타임프레임·출처·시간·가격 관계 Check Constraint
- 최신 Candle 조회와 갱신 점검을 위한 Index


## Flyway V4

주봉·월봉 timeframe을 market_candles 제약에 추가했다. [V4](../../backend/src/main/resources/db/migration/V4__add_weekly_monthly_candle_timeframes.sql).

## Flyway V5와 남은 저장 범위

환경·파생 관측 버전과 종합 Regime Snapshot 영속 저장은 Flyway V5로 추가했다. [실제 저장 구조](observation-history.md)를 참고한다. 과거 원천 발표/정정 시각의 소급 복원과 캔들 정정 버전 저장은 아직 없다.

## Flyway V6

`market_history_recovery`에 공급자별 보충 진행 위치·재시도를, `market_history_recovery_gap`에 미확보/범위 밖 구간을 보존한다. 기존 계정·캔들·V5 관측은 유지한다. [복구 규칙](../30-features/market-analysis/history-recovery.md).

## Flyway V7 — Zone 사건 장부

[V7 마이그레이션](../../backend/src/main/resources/db/migration/V7__create_zone_event_ledger.sql)은 기존 계정·캔들·관측 테이블을 변경하지 않고 다음 테이블을 추가한다.

| 테이블 | 주요 컬럼·제약 | 역할 |
| --- | --- | --- |
| `market_zone_event_scope` | `scope_key` 기본키, `input_fingerprint`, `evaluated_at`, `closed_through`, `received_through` | 허용된 BTC 두 시장×8주기 16개 범위. 행 잠금·동일 입력 캐시와 오래된 요청의 상태 회귀 방지 기준 |
| `market_zone_event` | `id` 기본키, 범위 외래키, `occurred_at`, `first_detected_at`, `event_state`, `payload_json` | 첫 기록 경계·군집 Pivot·근거 봉·시각을 고정하고 현재 사건 추적 상태를 저장 |

`event_state`는 `BREAK/CONFIRMED/INVALIDATED/EXPIRED`로 제한하고 범위·발생시각 인덱스를 둔다. 사건 ID와 범위 잠금으로 동시 조회 중복을 억제한다. JSON은 발생/확인/복귀/추적 종료와 원천 수신/서버 최초 기록 시각을 구분한다.

이 장부는 인증된 구조 API 조회 시 기존의 마감된 캔들을 재구성한 결과다. V5 Regime Snapshot 또는 아직 미구현인 모든 실제 발행 path·사용자 열람 기록과 같지 않다. 별도 상시 감시나 개인 알림 저장소도 아니다. 자세한 계약은 [Zone 사건 규칙](../30-features/market-analysis/zone-events.md)을 따른다.

V7은 추가형이므로 이전 애플리케이션으로 복귀할 때 새 테이블을 남겨도 기존 기능은 이를 사용하지 않는다. 이미 적용한 V7을 수정·삭제하거나 사건 테이블을 지우는 방식으로 복귀하지 않는다. 운영 DB 적용·백업·실제 복귀 검증 완료 여부는 현재 현황에 따로 기록한다.

## Flyway V8 — 당시 판단의 공용 발행 기록

[V8 마이그레이션](../../backend/src/main/resources/db/migration/V8__create_analysis_publication.sql)은 발행 잠금·본문과 수집/관측/봉/사건 참조의 여섯 테이블을 추가한다. 기존 계정·캔들·V5 Snapshot·V7 사건 본문은 변경하지 않는다. 본문은 2MiB 한도·SHA256·실제 평가/발행 시각·규칙/설정 버전을 갖고 원본 봉/사건 사본을 동결한다.

상세 컬럼·중복 방지·원자성·조회/보관 계약은 [공용 발행 기록](../30-features/market-analysis/analysis-publications.md)을 따른다. 개인 열람/알림이나 모든 실시간 API 응답 기록은 아니다. V8을 추가했다고 과거 자료 공개시각·전수 정정 이력이 복원되지 않는다.

## Flyway V9 — 사용자별 변화 확인 기준

[V9](../../backend/src/main/resources/db/migration/V9__create_market_update_checkpoint.sql)는 `market_update_checkpoint`와 시장·종류·평가/발행 시각·ID의 발행 조회 인덱스를 추가한다. 테이블은 `(user_id, market)` 기본키, `users`와 V8 발행의 외래키, `last_publication_id`, `acknowledged_at`을 갖는다. 사용자별 현재 확인 기준만 보존하며 전체 접속/열람 행동 또는 외부 알림 전달 기록은 아니다.

계정 행 잠금으로 명시 확인의 최초 INSERT·동시 갱신을 직렬화하되 계정 필드를 변경하지 않는다. GET은 확인 위치를 쓰지 않고 늦은 POST는 위치/확인 시각을 후퇴시키지 않는다. V8 원문·V5/V7 데이터는 유지하며 삭제/초기화 마이그레이션은 없다. [비교·확인 계약](../30-features/market-analysis/market-updates.md).

[데이터 목차](index.md)

## Flyway V10 — 캔들 중단 구간 복구

[V10](../../backend/src/main/resources/db/migration/V10__create_candle_history_recovery.sql)은 `candle_history_recovery`(거래소·종목·주기별 초기 범위/검사 위치/목표/실패·재시도), `candle_history_recovery_gap`(미확보 창/누락 수/재시도), `candle_rest_cooldown`(거래소별 차단 종료)을 추가한다. 기존 테이블·계정·발행 본문을 삭제하거나 초기화하지 않는다. 캔들은 기존 유일키로 먼저 저장하고 커서는 그 뒤에 갱신하며, 중간 장애 시 같은 페이지를 반복한다. 완전 복구 의미와 상태 필드는 [캔들 복구 계약](../30-features/market-analysis/candle-downtime-recovery.md)을 따른다.
