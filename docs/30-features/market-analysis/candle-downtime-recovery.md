---
title: 장시간 서버 중단 후 캔들 이력 복구
type: feature
status: active
owner: project
tags: [candles, recovery, downtime, V10]
related: [history-recovery, upbit-candle-close-verification]
updated: 2026-09-09
---

# 장시간 서버 중단 후 캔들 이력 복구

사용자는 서버가 하루·이틀·일주일씩 중단될 수 있다고 명시했다. 최근250개 보충만으로는1분·5분 공백을 모두 채우지 못하므로, Binance Spot/Upbit 캔들 전용 영속 복구 작업을 추가한다. 개발 서버 적용·검증 결과는 [현재 현황](../../00-overview/current-status.md)을 기준으로 구분한다.

## 복구 범위와 진행 방식

1. 거래소·종목·주기별 `cursor_at`을 V10에 저장한다. WebSocket이나 최근 보충이 최신 캔들을 저장해도 이 위치를 건너뛰지 않는다.
2. 최초 도입 시 해당 시계열의 **가장 오래된 DB 캔들부터** 검사하여 이미 최근250개 뒤에 숨은 내부 공백도 보충한다. 기존 행이 전혀 없을 때만 마감 경계부터 `CANDLE_BACKFILL_LIMIT`개 이전을 초기 범위로 사용한다. 새 DB가 거래소의 전체 역사를 자동 수집한다는 뜻은 아니다.
3. 이후에는 저장된 위치부터 최신 마감 경계까지 전진한다. 마감 후3초 여유를 두며 진행 중인 캔들은 포함하지 않는다.1주일을 넘어섰다고 커서를 현재로 잘라내는 기간 제한은 없다. 실제 제공 가능 이력은 거래소에 달려 있다.
4. 전용 스레드가 시작5초 후·매 회차 종료5초 후에 실행된다. 활성화된 두 시장×주기별로 회차당 최대200개 시간 구간을 조회한다. 월은 달력의1일, 주는 UTC 월요일을 기준으로 한다.
5. Binance는 `startTime`과 배타적 종료에서1ms를 뺀 `endTime`, Upbit는 배타적 `to`와 최대200개를 사용한다. Upbit의 오래된 반환 행은 범위 밖이면 저장하지 않는다.
6. 범위·종목·주기·출처·마감 여부·중복·시각을 검증한 뒤 실제 캔들을 저장한다. 모든 저장이 성공한 다음에만 페이지 커서를 갱신한다. 중간 종료/DB 오류로 일부만 저장돼도 같은 페이지를 재실행하며 기존 유일키와 늦은 입력 방어를 적용한다.

최근250개 보충과 [업비트 마감 재확인](upbit-candle-close-verification.md)은 계속 동작한다. 과거 복구를 끝내야 실시간 수집을 시작하는 구조가 아니다. 다만 DB 쓰기 자원과 거래소별 candle REST 요청 제한은 공유한다.

## 공백·오류·요청 제한

- 저장된 마감 캔들이 없는 시간 구간은 `candle_history_recovery_gap`에 창 단위로 보존한다. 업비트의 마감된 WebSocket 행만으로는 REST 확인을 대체하지 않는다.
- 일부 응답·빈 응답·무거래로 캔들이 생성되지 않은 구간을 임의 OHLCV/0 거래량 캔들로 만들지 않는다. 거래소 미제공과 무거래를 응답만으로 확정 구별할 수 없어 `SOURCE_ABSENT_OR_UNCONFIRMED`로 남기고6시간 뒤 재조회한다.
- 누락 창은 별도 장부에 남기고 전진 스캔은 계속해 한 구간 때문에 전체 복구가 영구 정지하지 않게 한다. 재조회는 전진 커서를 바꾸지 않는다. `cursor_at`은 **검사한 위치**이지 모든 구간 완전성의 증거가 아니다.
- 네트워크/형식/DB 실패 시 커서는 유지하며10초부터 지수 대기한다. 현재 계산상 연속 실패 대기는 최대2,560초다. 한 시계열 실패가 다른 시계열의 처리를 취소하지 않는다.
- 거래소별 최근/과거 candle 요청 시작 간 최소150ms 간격을 공유한다.429는 최소60초,418은 최소600초, 더 긴 `Retry-After`를 우선한다. 차단 시각은 `candle_rest_cooldown`에 저장하며 재시작 후 최근 보충/마감 확인/다른 주기의 호출도 이를 읽는다.
- 같은 IP를 사용하는 다른 프로그램/다른 종류 API의 할당량까지 제어하지는 않는다. 실제 할당량과 복구 소요 시간의 보장은 아니다.

## 상태 API와 저장 구조

로그인한 사용자의 `GET /api/v1/market/candles/recovery`는 `generatedAt`, `states`, `gaps`를 읽는다. GET은 수집·재시도·사용자 확인 처리를 실행하지 않는다. 최초 영속 복구 구현 당시 UI는 제외했으며, 이후 사용자 승인으로 [수집·복구 상태 화면](../../60-ui/candle-collection-status.md)을 추가했다.

화면 후속에서 `enabled`(실제 복구 설정), `running`(작업 실행 여부), `storageUnavailable`(DB 읽기 실패), `tickerStaleAfterMillis`(시세 신선도 기준), `configuredSeries`(서버 설정의 거래소·종목·주기 목록)를 추가했다. 이전 저장 행만으로 활성/정상을 추정하지 않는다. DB 읽기 실패는 `storageUnavailable=true`와 빈 `states/gaps`로 응답하며 내부 오류 문자열은 숨긴다. 인증·읽기 전용 정책과 V10 스키마는 유지한다.

| 상태 | 의미 |
| --- | --- |
| `RECOVERING` | 검사 위치가 현재 목표에 도달하지 않음. 미해결 창도 함께 확인 |
| `RETRY_WAIT` | 오류/요청 제한 대기. `nextAttempt`, `lastError` 확인 |
| `PARTIAL` | 목표까지 스캔했으나 미해결 창이 남음 |
| `CAUGHT_UP` | 기록된 `from`~`target` 범위 스캔 완료·미해결 창0개 |

`states`에는 `key.provider/symbol/timeframe`, `from`, `cursor`, `target`, `nextAttempt`, `updatedAt`, `status`, `failures`, `savedPages`, `lastError`, `unresolvedWindows`가 있다. `savedPages`는 재시도를 포함한 저장 페이지 수이며 신규 캔들 개수나 완전성 비율이 아니다. `gaps`는 재시도 순서의 최대100개 창이며 전체 개수는 시계열별 `unresolvedWindows`로 확인한다. `updatedAt/target`이 오래되면 이전 `CAUGHT_UP`을 현재 상태로 간주하지 않는다. 비활성화 시 이전 행을 삭제하지 않는다.

[V10](../../../backend/src/main/resources/db/migration/V10__create_candle_history_recovery.sql)은 위 진행·공백·REST 차단의 세 테이블만 추가한다. 기존 계정·캔들·사용자 확인 기준과 V5/V8 판단/발행 원문은 삭제하지 않는다. 복구 응답의 `received_at`은 지금 받은 시각으로 저장하고 과거에 알고 있었던 것처럼 소급하지 않는다. 중단 당시의 판단·발행·알림을 자동 재생하지 않는다.

## 운영 전제와 한계

- PostgreSQL 데이터가 유지되어야 이어받을 수 있다. 디스크 손상/DB 삭제는 이 기능이 아닌 백업 복원 문제다.
- 서버 프로그램을 다시 실행하면 작업이 시작된다. Windows 부팅 시 자동 실행/상시 가동 설정은 별도다.
- 이번 구현은 **단일 애플리케이션 인스턴스**를 기준으로 한다. 다중 서버 분산 조정·동시 최초 상태 생성·분산 요청 제한까지 검증하지 않았다.
- 기존 검사 범위보다 과거 데이터를 수동 추가하거나 이미 검사한 캔들을 수동 삭제하는 작업은 자동 감지 대상이 아니다. 운영 중 임의 삭제로 장애 시험하지 않는다.
- Funding·OI·환경은 [별도 V6 복구](history-recovery.md), 현재 Funding 정산 이력은 [Funding 보충](funding-history-recovery.md)을 따른다. CoinGecko의 누락 시점 스냅샷과 Funding 정산 주기의 미관측 근거는 이 캔들 기능으로 복원되지 않는다.

## 검증

자동 테스트는 공급자 응답과 시계를 제어하여1일/2일/7일의1분 공백, 복구 중 새 마감 발생, 재시작 이어받기, 일부 저장 후 실패, 내부 공백, 빈/일부/중복/범위 이상 응답, 요청 제한과 달력 주/월 경계를 확인한다. 실제 PostgreSQL 전용 인스턴스에서도 같은 저장 시나리오를 실행한다. 실제 거래소를1주일 끊어 둔 장기 시험·멀티 서버·브라우저 E2E와는 구별한다. 최종 성공/실패 및 배포 결과는 현재 현황에 기록한다.

테스트 DB는 `127.0.0.1:55432/candle_recovery_test` 또는 전용 H2 메모리 DB로 한정한다. 픽스처 초기화 전에 실제 연결 URL을 검사하여 운영 `bitcoin_watch`가 테스트 삭제 대상이 되지 않게 한다. 테스트 중 외부 거래소 호출은 모의 응답이다.

### 2026-09-09 최종 검증·개발 서버 적용

- 전체 백엔드460개 실패/오류/건너뜀0, Maven `package` 성공. 프런트엔드163개·TypeScript·Vite 빌드 통과. 프런트 소스 변경이나 브라우저 E2E는 없다.
- 복구 테스트20개를 PostgreSQL18.6 전용 DB에서도 별도로 실행해 모두 통과했다.1일/2일/7일의 양 거래소1분 공백과 복구 도중 새 마감까지 저장 후 누락/중복0을 확인했다. 시계·API는 모의 입력이며 실제1주일을 기다린 시험이 아니다.
- 전용 PostgreSQL을 실제로 정지·재기동해 마지막 픽스처의 캔들1개·커서2개와 커서 집계 해시가 같은 것을 확인했다. 이 검사는 디스크 백업 복원 시험이 아니다. 테스트 인스턴스는 검증 후 정지했으며 운영5432 DB를 정지하지 않았다.
- 첫 테스트 실행에서 모의 응답을 재설정하는 코드와 가상 시간이 흐르는데 목표를 고정한 테스트 기대값을 수정했다. 첫 PostgreSQL 시도는 DB 생성 전 실행되어 실패했으며 준비 순서를 고친 뒤 재실행했다. 최종 통과 결과와 초기 실패를 구분한다.
- 19:03:46 KST 적용 전 사용자1개·확인 기준0개·캔들8,739개·발행73개. `data/backups/before-candle-recovery-20260909.dump`(24,680,550바이트)와 같은 이름의 이전 `.jar`를 보관했다. 덤프 SHA256은 `136353a868f4bc0139636514bc41d68e307a628cf3a63fd52f48452f2662d2c0`. `pg_restore --file=NUL` 전체 읽기 성공이며 운영 DB 복원은 실행하지 않았다.
- 19:04:44~45에 새 JAR `backend/target/bitcoin-watch-api-candle-recovery-20260909.jar`(64,062,694바이트, PID7460)가 기동하고 양 거래소 WebSocket 연결을 확인했다. Flyway V10 적용·Health UP·복구 API 비로그인401 확인. 로그는 `data/api-candle-recovery-20260909.out.log` / `.err.log`.
- 19:06:25 조회: 두 거래소×8주기 총16개 모두 기록된 목표까지 `CAUGHT_UP`, 미해결 창0개. 별도 SQL로1분 전체 검사 범위의 Binance2,261개·Upbit2,211개 예상 마감 시점을 대조해 누락0개를 확인했다. 이 수량은 신규 삽입 수가 아니라 검사한 구간 수다.
- 같은 시점 사용자1개·확인 기준0개 유지, 캔들8,747개·발행74개. 기존 Regime/발행 표본 해시와 발행 SHA256 보존,7개 수집/저장 상태SUCCESS, 프런트HTTP200, 실행 WARN/ERROR0행·stderr0바이트였다. 업비트19:06 마감은19:06:05.135791에 REST 확인됐고19:07 마감 예정 캔들은 계속 진행 중이었다.
- 새 복구 작업이 과거 REST 행을 다시 확인하면서 현재 캔들 테이블의 `received_at`은 갱신될 수 있다. 동결된 과거 판단/발행 본문은 바꾸지 않는다. 처음 알게 된 시각의 전수 정정 버전 보존은 별도 범위다.
- Git 작업·신규 사용자 생성·개인 확인 기준 갱신·시장 주문·자동화 등록은 하지 않았다.

근거: [Binance Spot Kline API](https://developers.binance.com/en/docs/catalog/core-trading-spot-trading/api/rest-api/market), [Upbit 분 캔들](https://docs.upbit.com/kr/reference/list-candles-minutes), [Upbit 기간별 캔들 다운로드](https://docs.upbit.com/kr/docs/how-to-download-candle-data), [Upbit 요청 제한](https://docs.upbit.com/kr/reference/rate-limits).2026-09-09 확인.

[시장 분석 목차](index.md) · [운영](../../70-operations/data-collection.md) · [결정](../../80-decisions/ADR-006-durable-candle-recovery.md)
