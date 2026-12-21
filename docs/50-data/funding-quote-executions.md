---
title: 정산 전 Funding 수집 실행 기록
type: data
status: active
owner: backend
tags: [funding, collection, execution-history, V13]
related: [derivatives-multi-window, indicator-collection-quality]
updated: 2026-09-10
---

# 정산 전 Funding 실행 이력

수집 품질 화면 후속 개발로 Binance·Bybit의 정산 전 Funding 예상치 실행을 누적한다. 요율 자체의 이력은 기존 V12, 수집 실행 결과는 V13이다. [ADR-009](../80-decisions/ADR-009-funding-quote-execution-history.md)에 분리 이유와 한계를 둔다. 실제 적용/검증 시각은 [현재 현황](../00-overview/current-status.md)을 따른다.

## 저장 계약

[V13](../../backend/src/main/resources/db/migration/V13__create_funding_quote_run.sql)의 `funding_quote_run`만 추가한다. 기존 관측·상태·계정·공용 발행은 마이그레이션에서 수정하지 않는다.

| 컬럼 | 의미·제약 |
| --- | --- |
| id | 시도 시작에 생성한 UUID 문자열 PK. 성공과 실패 처리에서 같은 실행 ID 사용 |
| provider | BINANCE_FUTURES/BYBIT, V12 수집 상태의 공급자 FK |
| attempted_at | 실제 시도 시작 시각. 시간대 포함 |
| completed_at | 저장 트랜잭션 안에서 결과 기록 시 읽은 서버 시각. 시작보다 앞설 수 없으며 커밋 응답/외부 공급자 시각과 같지 않음 |
| status | SUCCESS / SOURCE_ERROR / STORAGE_ERROR |

시도 시각·공급자 인덱스로 최근 범위를 조회한다. 실패의 원문 예외·키·응답 본문은 보관하지 않는다. 실행 한 번은 HTTP 요청 한 번이나 새 예상치 한 개, 실제 Funding 정산 한 번을 뜻하지 않는다.

성공 시 예상치 저장·마지막 상태·성공 실행을 한 트랜잭션으로 기록한다. 같은 원천 시각/값을 다시 받으면 예상치와 최초 수신 시각은 유지하면서 별도 성공 시도를 기록한다. 충돌 관측은 덮어쓰지 않고 성공 기록도 커밋하지 않는다.

실패 시 별도 트랜잭션에서 마지막 실패 상태와 실행 결과를 함께 기록한다. 성공 커밋 결과가 불확실해도 같은 실행 ID의 실패를 추가할 수 없어 성공/실패 이중 집계를 막는다. 저장소가 전부 실패하면 실행 자체를 남길 수 없으므로 현재 프로세스의 미해결 저장 오류만 별도로 표시한다. 이후 저장 성공 시 해당 오류를 해제한다. 중간 원천 실패가 이전 저장 오류를 성공으로 지우지는 않는다.

## 시작 경계·재시작·조회

- 적용 이후 완료된 실행부터 기록한다. 기존 V12 관측 수나 마지막 상태를 과거 성공/실패 횟수로 역산하지 않는다. 이력 없음은 정상 운영 0회가 아니라 미기록이다.
- 저장된 실행은 서버 재시작 후에도 유지한다. DB/서버 중단 동안 남기지 못한 시도·완료 전 강제 종료는 복원하지 않는다. 미저장 오류의 메모리 표시는 재시작 전체 이력이 아니다.
- 기존 약60초 수집 설정·원천 URL·키·Funding 비교/위험 규칙은 변경하지 않는다. 새 공급자나 반복 작업을 추가하지 않는다.
- [수집 품질 API](../70-operations/indicator-collection-quality.md)의 v2에서 `BINANCE_FUNDING_QUOTE`·`BYBIT_FUNDING_QUOTE` 두 행으로 집계한다. 기존 정산 Funding·OI 2행과 섞지 않는다.
- 최근24시간·시작/완료 경계·전체20,000행 상한·읽기 제한·인증·명시적 수동 조회를 유지한다. 과거 예정 횟수 대비 가동률, 정산 주기 검증, 실제 API 제한 횟수를 계산하지 않는다.
- 자동 삭제·보존 기간·백업 복원 자동화는 이번 범위 밖이다.

## 코드·검증 범위

[저장](../../backend/src/main/java/com/bitcoinwatch/market/derivatives/FundingQuoteStore.java), [수집 수명](../../backend/src/main/java/com/bitcoinwatch/market/derivatives/FundingQuoteService.java), [읽기 집계](../../backend/src/main/java/com/bitcoinwatch/market/history/CollectionQualityService.java)를 수정했다. 테스트는 실제 원천 호출 없이 별도 H2/가상 응답을 사용한다.

수용 기준은 V12 값/상태 보존 및 과거 실행 생성0건, 중복 관측과 실행 횟수 분리, 충돌/장부 실패 시 원자적 롤백, 불확실한 성공의 이중 집계 차단, 역전 시각 거부, 실패/재성공의 현재 오류 처리, 두 저장소 합산 상한, 인증·조회 불변성, 화면 v1/v2 구분이다. 자동 테스트와 실제 PostgreSQL 적용·로그인 브라우저·장기 운영 검증은 현재 현황에서 구분한다.

2026-09-10 검증 결과: 추가 서버10개·화면3개를 포함한 전체563/229개 테스트 및 양쪽 빌드 통과. 백업 후02:29 KST 실제 PostgreSQL V13을 적용했고 두 공급자에 각각 첫 SUCCESS 실행1개를 확인했다. 이전 요율 표본 각30개와 기존 발행 표본의 해시가 유지됐다. 같은 범위 집계 SQL2,945행·2.432ms/새 인덱스 사용을 확인했지만 단일 관측이며 실제 인증 브라우저나 장기 성능 보장이 아니다. 실행 파일·백업·로그·후속 기록은 현재 현황에 둔다.

02:32 KST 후속에서 두 거래소 모두 성공 실행4개로 누적됐고 최대 실제 시도 간격은 각각 약60.53초·60.47초였다. 약3분 관측이며24시간 정상 운영이나7일 비교 이력 확보를 뜻하지 않는다.

[데이터 목차](index.md) · [예상치 비교 계산](../30-features/market-analysis/derivatives-multi-window.md)
