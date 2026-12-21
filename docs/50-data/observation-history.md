---
title: 관측 이력 저장 설계
type: data
status: active
owner: database
tags: [documentation, data]
related: [indicator-dynamics]
updated: 2026-09-10
---

# 관측 이력 저장 설계

9B 첫 버전은 Flyway V5와 함께 구현했다. 현재 PostgreSQL과 기존 계정·캔들을 유지한다. 이 문서는 저장 원칙이며 실제 범위·한계는 [구현 기록](../30-features/market-analysis/history-and-dynamics-v1.md)을 따른다. 보관 기간·용량 정책과 장기 운영 검증은 남아 있다.

## 실제 테이블

market_collection_state, market_collection_run, market_observation_version, market_collection_observation, market_regime_snapshot, market_regime_collection. [V5 마이그레이션](../../backend/src/main/resources/db/migration/V5__create_market_observation_history.sql)이 컬럼과 제약의 기준이다.

## 논리 모델

1. 관측 식별: 공급자·지표 정의/버전·시장·단위·집계 기준·관측 시작/종료 시각.
2. 관측 버전: 원본 정밀 값·출처·실제 공개 시각(확인 가능할 때만)·최초 수신 시각·수정 버전/해시·원천 상태.
3. 수집 실행: 시도/완료 시각·성공/실패·오류·마지막 확인 시각. 재수집 성공이 원래 관측을 새 값으로 만들지 않는다.
4. Regime Snapshot: 평가 시각·시장·규칙 버전·사용한 관측/버전 ID·입력 Context·결과·제외 사유.

## 저장 규칙

- 동일 관측/동일 값 재수신은 멱등 처리하며 최초 수신 시각을 덮어쓰지 않는다.
- 동일 관측의 값이 바뀌면 기존 버전을 보존하고 새 수정 버전을 추가한다.
- 현재 timestamp가 들어간 전체 응답 해시만으로 원천 중복을 판정하지 않는다.
- 소수 반올림은 UI에서만 수행한다. 원본 데이터 정밀도·단위를 보존한다.
- 관측 저장이 먼저 성공한 뒤 해당 버전을 참조한다. 미저장 값을 재현 가능한 근거로 표시하지 않는다.
- 수집 실패를 0 값 관측으로 저장하지 않는다. 상태·오류 이력으로 남긴다.
- 원천 정의/공급자/집계 범위가 바뀌면 시계열을 분리한다.

## 시점 가용성

- 관측 기간 종료, 실제 공개 시각, 최초 수신 시각은 서로 다르다.
- 오늘 역수집한 과거 값의 최초 수신 시각은 오늘이다. 과거 날짜로 소급하지 않는다.
- 정정값은 해당 정정을 받은 이후의 평가에만 사용한다.
- 공개 시각을 모르더라도 실제 수신 후의 향후 평가에는 사용할 수 있으나, 수신 전 역사 시점에 알고 있었다고 주장하지 않는다.
- 기존 historicalReplayEligible=false는 저장만 추가했다고 true로 바꾸지 않는다. 보유 기간·수정 가용성별 검증과 계약 변경이 필요하다.

## Funding 주기 근거 보존 (IR-03)

- 기존 V5 관측 장부에 원시 `FUNDING_RATE`와 별도로 `FUNDING_INTERVAL_MINUTES`를 기록한다. 주기 전용 새 마이그레이션은 없다. 값은 분 단위이고 정의 버전은 `funding-interval-metadata-v1`이다.
- 현재 원천 주기는 거래소·BTCUSDT·출처·실제 수신시각·`observedFrom`을 가진다. 동일 출처/주기의 정상 수신 간격이 3분 이내일 때만 관측 구간을 확장한다. 주기 변경·수집/저장 실패·지연 후에는 기존 구간을 남기고 새 구간을 시작한다.
- 현재 주기 API에 역사 적용시각이 없으므로 Snapshot의 `effectiveFrom/effectiveUntil`은 비워 둔다. 자료형은 명시적인 적용구간을 표현할 수 있지만 현재 수집기가 이를 추정해 채우지 않는다. Binance 조정 목록에 BTCUSDT가 없을 때도 8h 관측을 만들어 저장하지 않는다.
- 관측 장부의 source·start/end·firstReceivedAt은 실제 확인 범위를 보존한다. 구간 확장으로 생성한 새 관측을 과거 시점부터 알고 있던 것으로 처리하지 않는다. Snapshot JSON은 주기 구간 목록과 `fundingMetadataStatus`를 함께 보존해 재시작 시 복원한다.
- 현재 계산용 Snapshot 목록은 마지막 수신이 최근 8일인 구간을 최대512개 보유한다. 이는 DB 원천 관측을 지우는 정책이 아니며 오래된 메타데이터의 자동 삭제를 추가하지 않는다. 목록에서 빠진 구간의 환산을 추정으로 복구하지 않는다.
- 예전 7개 필드 DerivativesSnapshot 또는 주기 필드 없는 JSON은 빈 메타데이터·UNAVAILABLE로 읽는다. 현재 주기를 과거 Funding에 소급하거나 과거 종합 Snapshot을 새로운 v1.1 결과로 덮어쓰지 않는다.
- Funding 변화/path는 현재 경고에 사용한 Snapshot의 정밀 원값·수신시각에 맞는 DB 버전으로 계산한다. 이후 보충된 정정값은 그 Snapshot과 섞지 않으며 입력 Snapshot의 동일성을 확보하지 못하면 보류한다. 새 정정이 들어왔다고 예전 결과를 자동 재작성하지 않는다.

환산·신선도·누락 판별의 기준은 [Funding 공통 정책](../30-features/market-analysis/derivatives-rules.md), 현재 조회 계약은 [이력 API](../40-api/history-api.md)를 따른다. 주기 근거 보존을 구현한 것과 실제 운영 환경에서 충분한 구간을 확보한 것은 다르며, 실서버 적용·축적 확인은 [현재 현황](../00-overview/current-status.md)에 따로 기록한다.

## 조회와 운영

2026-09-10 [OI 비교용 과거 보충](../30-features/market-analysis/oi-comparison-backfill.md)은 최근8일의 현재 원천·수량 정의에 맞는 OI를 내부 격자로 점검하고 V6 미확보 장부에 빈 범위를 등록한다. 새 테이블·마이그레이션 없이 V5 수정 버전/최초 수신 시각과 최신 복구 커서를 유지한다. 내부8일 점검은 공개 조회의500개 제한과 구분하며, 원천/정의가 다른 과거 값이나 미래 수신 값을 확보로 인정하지 않는다.

IR-05/08 [24시간·7일 수집 실행 집계](../70-operations/indicator-collection-quality.md)는 V5 기존6개와 [V13 예상치 실행 장부](funding-quote-executions.md)의 별도2개 항목을 읽는다. v4는 기본24시간과 명시적7일을 같은 실제 장부에서 제한 조회한다. 조회는 관측/발행 본문·계정·확인 기준을 쓰지 않는다. 발행 성공은 별도 테이블에 있으므로 COMPOSITE_REGIME 실패 실행을 일반 수집 성공률 분모에 섞지 않는다. V12 예상치나 마지막 상태만으로 과거 실행을 복원하지 않으며 V13 적용 이후 실제 기록만 집계한다.

v3 [실패 상세](../70-operations/collection-failure-details.md)는 같은 조회의 실제 실행 ID·시도/완료 시각으로 최근 실패와 후속 성공을 연결한다. 새 테이블·원문 수정·장애 사건 합치기 없이 읽기 응답만 확장하며, 완료 뒤 새 시도가 아닌 성공이나 같은 시각의 충돌 결과는 후속 성공으로 보지 않는다.

2026-09-10 [시장 이력 비교 보완](../30-features/market-analysis/market-structure-history.md): V5 원본 관측을 재사용하고 새 마이그레이션은 없다. 최근 500개 조회 외에 시간별/장기 기준점의 제한된 창을 개별 조회한다. 목표 이후 값·다른 출처/단위/집계 기준을 섞지 않으며 과거 도미넌스를 생성·소급 저장하지 않는다. 현재 CoinGecko Demo 키 모드의 약 30분 수집 정책과 기존 발행 원문은 유지한다.

지표/공급자/기간으로 범위를 제한하고 최신 조회 및 버전 조회 인덱스를 설계한다. 거래일과 달력일을 구분한다. 외부 API 키·비밀번호·개인정보는 저장하지 않는다.

초기에는 허용된 공개 이력 범위를 조사한다. 없는 이력은 누적하며 추측해 채우지 않는다. CoinGecko 키 없는 수동 수집만으로 일정한 일별 이력을 보장하지 않는다. 보관 기간·용량·백업 정책은 9B에서 측정/확정하며 자동 삭제는 별도 정책 없이 추가하지 않는다.

## 9B 완료 기준

- PostgreSQL 마이그레이션 및 기존 계정/캔들 보존.
- 저장→재시작→조회 일치, 멱등성·수정 버전·트랜잭션 실패·조회 한도 검증.
- 평가 시각 이후 수신/정정/미확정 관측 제외, 동일 입력 재현 테스트.
- 수집 장애/DB 저장 장애 시 품질 구분.
- 스키마/API/실행·복구 안내와 현재 상태 문서 갱신.

## 후속 발행 기록 계약 (IR-06)

2026-09-09 사용자 요청으로 [V8 공용 발행 기록](../30-features/market-analysis/analysis-publications.md)을 추가했다. 5분 정기 평가의 Regime·변화/path·근거를 동결하며 아래의 전체 목표 중 공용 발행 범위를 먼저 구현한다. 개인 열람·알림, 모든 실시간 화면 응답, 자동 변경 사유/비교는 후속이다. 검증·서버 적용 상태는 현재 현황을 따른다.

V5의 주기적 종합 Regime Snapshot과 IR-01에서 구현한 [V7 Zone 사건 장부](../30-features/market-analysis/zone-events.md)는 모든 실제 발행 path·화면 상태 또는 사용자 열람 이력이 아니다. V7은 인증된 구조 조회 시 저장된 마감 캔들을 재구성하고 사건 경계·발생/근거 수신/서버 최초 기록 시각과 현재 추적 상태를 보존한다. 당시 실시간 발행 기록으로 소급하지 않으며 IR-06 전체 완료로 처리하지 않는다. 계산 구간이 이동한 뒤 다시 해석한 전환을 과거에 발행했던 판단으로 간주하지 않는다.

- 발행 ID·평가/발행/저장 시각·규칙/설정 버전·입력 관측/캔들/Zone/주기 메타데이터 참조·결과·보류 사유를 고정 보존하는 계약을 먼저 설계한다.
- 동일 사건의 반복 조회·재시작 중복을 억제하고, 새 버전의 재평가 결과는 이전 발행 결과를 덮어쓰지 않는다.
- 공용 발행 기록과 개인별 마지막 확인 위치·알림 수신/읽음 상태는 분리한다. 서버가 발행했다는 사실만으로 사용자가 읽었다고 기록하지 않는다.
- 공용 범위의 스키마·2MiB 본문 한도·5분 슬롯·기본20/최대100건 커서 조회·자동 삭제 없음은 V8 계약에서 정했다. 개인 열람 영역의 스키마·보관/알림 계약은 후속이다.
- [개선 항목](../00-overview/investment-improvement-plan-2026-09-09.md)과 [검증 계획의 최소 기록](../70-operations/investment-validation-plan.md)을 따른다.

## 관련 문서

- [현재 DB](database-schema.md)
- [기능 설계](../30-features/market-analysis/indicator-dynamics.md)
- [API 초안](../40-api/indicator-dynamics-api.md)
- [ADR](../80-decisions/ADR-001-indicator-dynamics-before-signal.md)
