---
title: 관측 이력과 변화 API
type: api
status: active
owner: backend
tags: [history, api]
related: [indicator-dynamics, observation-history]
updated: 2026-09-11
---

# 관측 이력과 변화 API

아래 이력 경로는 로그인 전용 GET이며 외부 수집이나 이력 저장을 실행하지 않는다. 별도 [마지막 확인 이후 변화 API](../30-features/market-analysis/market-updates.md)는 읽기 GET과 명시 확인 POST를 구분한다.

| 경로 | 파라미터/결과 |
| --- | --- |
| /api/v1/market/history/status | 공급자별 마지막 수집/저장 상태, 메모리 저장 오류, 종합 저장 상태 |
| /api/v1/market/history/collection-quality | v4: 기본24시간, `hours=168`은 7일. 8개 수집 항목 실행·성공·실패·간격 및 최근 실패5개/후속 성공 |
| /api/v1/market/history/observations | metric, provider, market, from, to 필수; asOf 선택, limit 기본100·최대500 |
| /api/v1/market/history/regimes | limit 기본20·최대100, 최근 Snapshot 메타데이터 |
| /api/v1/market/history/regimes/{id} | 저장된 입력/결과 전체; 미존재404, 잘못된 UUID400 |
| /api/v1/market/history/publications | 당시 공용 판단 기록 목록. limit 기본20·최대100, before 선택(이전 페이지의 마지막 발행 UUID) |
| /api/v1/market/history/publications/{id} | 저장한 Regime·변화/path·근거 본문. 현재 규칙으로 재계산하지 않음 |
| /api/v1/market/history/dynamics | 환경9개 및 두 거래소 Funding/OI 변화, ruleVersion, asOf, appliedToRegime=false |
| /api/v1/market/history/recovery | 자동 보충 활성화/실행 여부, 공급자별 커서·재시도·미확보 구간 수, 미확보 구간 최대100개 |
| /api/v1/system/runtime-history | 서버 실행 장부 v1. 기본24시간, `hours=168`은 7일; 세션·관측 공백·현재 기록 오류 |

## 서버 실행 기록 조회

`GET /api/v1/system/runtime-history`는 인증된 사용자가 V14 이후 API 프로세스 기록을 읽는 전용 경로다. 응답 `runtime-history-v1`은 `from/asOf/windowHours/heartbeatSeconds/runtimeStorageError/sessions/gaps/notes`를 제공한다. 세션은 시작 시각 내림차순이며 `STARTING/READY/STOPPED_GRACEFULLY/STARTUP_FAILED/INTERRUPTION_UNCONFIRMED`를 구분한다. 공백은 기록된 정상 종료, 시작 실패, 원인 미확인 중단으로 구분하되 마지막 생존 확인부터 다음 시작까지를 실제 장애 시간으로 확정하지 않는다.

기본 범위는24시간이고 `hours=168`만 추가 허용한다. 중복·추가·지원하지 않는 파라미터는400, 미인증401, 권한403, DB 오류·500세션 상한·5초 제한은503이다. GET은 외부 호출·수집·발행·사용자 확인 쓰기를 만들지 않으며 가동률을 계산하지 않는다. [저장과 해석 계약](../70-operations/runtime-ledger.md)을 따른다.

## 당시 판단 기록

IR-07: `GET /api/v1/market/updates`는 사용자별 확인 기준 이후 최대10개 발행을 비교하며 읽음 저장을 하지 않는다. `POST /api/v1/market/updates/acknowledgement`는 로그인·CSRF를 확인하고 화면에 제시한 `publicationId`를 명시 확인한다. 쿼리/본문의 사용자 ID나 시장 지정은 받지 않는다. 새 비교의 동률 순서는 평가/발행/ID 오름차순으로 기존 목록 정렬과 별도이며 응답의 `through`/`hasMore`를 따른다. 구현·검증 상태와 오류/재설정 계약은 [기능 문서](../30-features/market-analysis/market-updates.md)를 따른다.

2026-09-10 Zone 표시 확장: 변화 응답에 선택적 `zone` 상세를 추가해 당시 가격대·통화·최초 발생·추가 확인·복귀·추적 종료 시각을 전달한다. 기존 `occurredAt`의 상태 전환 의미·변화 ID·확인 POST·발행 원문은 유지하며 현재 장부를 추가 조회하지 않는다. 상세 필드·미기록 처리는 위 IR-07 기능 문서를 따른다.

두 요청의 `X-Market-Updates-Account`는 화면 소유 계정과 인증 계정의 일치 검사 전용 헤더다. 누락400, 계정 변경/불일치409 `MARKET_UPDATES_ACCOUNT_CHANGED`이며 다른 사용자를 선택하는 기능이 아니다. CSRF는 화면과 동일하게 헤더로 전송한다.

[IR-06 발행 계약](../30-features/market-analysis/analysis-publications.md)을 따른다. 기존 `/regimes`는 V5 기록이며 이전 ID/본문을 새 발행으로 소급 포장하지 않는다. 새 기록의 `schemaVersion=analysis-publication-v1`, `kind=SCHEDULED_CAPTURE`다.

목록 원소: `id/evaluatedAt/publishedAt/summary/quality/ruleVersion/market/schemaVersion/payloadBytes/payloadSha256`. 정렬은 평가시각 내림차순·발행시각 내림차순·ID 오름차순이고 before는 같은 정렬을 따르는 keyset 커서다. 본문은 목록에 포함하지 않는다.

상세: 발행 ID·평가/발행 시각·시장·V5 snapshotId·configurationVersion·ruleVersions·regime·dynamics·inputs·settings·notes. `inputs`에는 동결 candles, zoneEvents, collectionRunIds, observationVersionIds 및 해당 관측 버전 원본, derivativesSnapshots를 제공한다. 수집 원천 전체는 V5 수집 관계로 참조하고 본문에는 실제 계산·조회 근거를 동결한다. 숫자 정밀도를 보존하고 최신 DTO 기본값/새 설명을 넣지 않는다. 본문 해시/바이트 무결성을 확인한다.

환경 지표의 `source`는 설명·참고 링크일 수 있어 관측 버전의 실제 수집 주소와 반드시 같지 않다. 입력은 같은 수집 실행·공급자·지표·기간·값으로 연결한다. 해당 실행 안의 출처·단위·정의·집계 기준이 충돌하면 저장을 거부하며 관측 원본의 출처는 변경하지 않는다.

`/status`에는 기존 필드와 별도로 `publicationCapture`를 추가한다: enabled, status(WAITING/SUCCESS/STORAGE_ERROR/DISABLED), attemptedAt, succeededAt, lastPublicationId, intervalSeconds(300). 이는 현재 프로세스의 작업 상태다. 재시작 전 마지막 기록은 목록에서 확인한다. 실패해도 과거 정상 기록이 삭제되지는 않는다.

미로그인401, 잘못된 UUID/limit/커서 형식400, 없는 상세/커서404, 저장소 연결 또는 본문 무결성 실패503. SQL·비밀값은 노출하지 않는다. GET은 수집·발행·개인 읽음을 만들지 않는다. 세부 저장 한도/보관 정책은 발행 계약을 따른다.

## 관측 조회

[수집 실행 이력 집계](../70-operations/indicator-collection-quality.md)는 관측 값/현재 수집 품질과 별도다. 기본24시간 또는 `hours=168`의7일 동안 완료된 저장 실행만 조회하고 원천 API·수집·확인 쓰기를 실행하지 않는다. `collection-quality-v4`의 고정8개 항목, 두 장부 합산 상한24시간20,000행·7일100,000행,5초 제한을 적용한다. 지원하지 않는 기간·중복/추가 필터는400, 읽기 실패/상한 초과는503이다. 정산 전 예상치2개 기록은 V13 적용 이후부터다. 각 row의 `failureDetails`에 선택 범위의 최근5개 실패와 같은 범위의 후속 성공을 연결하며 [필드·정렬·선택 기준](../70-operations/collection-failure-details.md)을 따른다. 실제 장애 해소·가동률이나 예정 횟수 대비 성공률은 제공하지 않는다.

자동 보충 상태와 범위는 [복구 규칙](../30-features/market-analysis/history-recovery.md)을 따른다. `SCANNED`는 구간 조회 완료이며 데이터 완전성 보장이 아니다. 이 API 조회는 복구 작업을 실행하지 않는다.

기간은 ISO 8601 Instant, 최대366일. to ≤ asOf ≤ 현재시각. 공급자/지표/시장은 허용 목록만 받는다. 과거 asOf는 그때까지 실제 수신한 관측 버전만 고르는 조회 조건이며 과거 투자판단 API가 아니다. 같은 관측의 해당 시각 최신 수정 버전만 반환한다.

반환: 관측 ID·revision·provider·metric·market·unit·definitionVersion·basis·source·start/end·정밀 value·firstReceivedAt·publishedAt(NULL 가능).

Funding 주기 메타데이터는 `metric=FUNDING_INTERVAL_MINUTES`, `provider=BYBIT` 또는 `BINANCE_FUTURES`, `market=BTCUSDT`로 조회할 수 있다. 단위는 `minutes`, 정의 버전은 `funding-interval-metadata-v1`이다. 현재 API의 `basis=continuously-observed-current`는 해당 주기를 직접 관측한 구간이며 거래소가 발표한 역사 적용구간과 같지 않다. `start/end`와 최초 수신시각을 함께 확인한다. 이 조회나 과거 Funding 원값 조회만으로 환산 가능·과거 판단 재현 가능이라고 판정하지 않는다.

## 변화 응답

현재 응답 버전은 `indicator-dynamics-v1.3`이다. 시장 지표의 `path.policyVersion`은 `market-structure-path-v0.1-experimental`, 나머지는 기존 `indicator-path-v0.2-experimental`이다. 각 지표의 path 필드에 강도·지속성·전환 시범 설명을 제공한다. 기존 changes와 appliedToRegime=false를 유지한다. [규칙과 품질 상태](../30-features/market-analysis/indicator-path-v01.md)를 참고한다.

시장 지표 4개는 1시간·4시간·24시간·7일·30일 전 비교를 제공한다. 각 기준 시각 이전 45분 이내 실제 관측만 사용하며 `from/to`는 실제 관측 시각이다. `history={from,to,loadedObservations,note}`는 이번 조회에 포함된 동일 기준 관측 범위·개수이며 전체 DB 보유량이나 연속 수집 보장이 아니다. 나머지 지표는 history=null이고 예전 발행은 필드가 없을 수 있다. [시장 이력 비교 정책](../30-features/market-analysis/market-structure-history.md)을 따른다.

`path`: status/policyVersion/interval/stepUnit, latestStep/typicalStep/magnitudeRatio/noiseBand, direction/consecutiveSteps/transition/precedingSteps, baselineSamples/baselineFrom/baselineTo/from/to, evidenceIds/explanation. `FLAT_BASELINE`은 실제 기준값0을 유지하되 배수·분류는 null/UNKNOWN이며, 다른 보류 상태는 계산 숫자를 제공하지 않는다.

지표별 changes에 window/status/direction, previous/current, difference/differenceUnit, changePercent, from/to, samples/consecutiveChanges, interpretation/evidenceIds를 제공한다.

- READY: 비교 가능한 관측 증감. 통계적 추세 확정이 아니다.
- INSUFFICIENT_HISTORY: 기준 관측 부족.
- WINDOW_NOT_COVERED: 조회된 동일 기준 관측 범위가 필요한 비교 시각까지 닿지 않음.
- BASELINE_NOT_OBSERVED: 범위 안이지만 해당 기준 시각 이전 45분 이내 관측 없음.
- ANCHOR_UNAVAILABLE: 현재 원값·시각에 맞는 저장 관측 없음.
- DUPLICATE_HISTORY: 동일 시각 관측 중복으로 비교 보류.
- HOURLY_HISTORY_INCOMPLETE: 시장 path의 시간별 대표 관측 22개 중 일부 부재. 확보 개수는 explanation에 제공.
- GAPPED_HISTORY: 누락/중복 또는 허용 간격 초과.
- UNVERIFIED_INTERVAL: 해당 Funding 정산 구간의 주기 적용 근거가 없거나 충돌함.
- GAPPED_SETTLEMENTS: 검증된 Funding 주기와 실제 정산 간격 불일치. 누락을 긴 주기로 재환산하지 않음.
- INVALID_HISTORY: 동일 시각 Funding 값 충돌 등 환산 입력의 무결성 문제.
- CURRENT_UNAVAILABLE: 현재 자료가 정상 분석 근거가 아님.
- STORAGE_ERROR: 이력 저장소 조회 실패.

부족 상태의 숫자는 null, 방향 UNKNOWN이다. REST 오류: 미로그인401, 잘못된 이력 조건400, 이력 저장소 연결 실패503. 세션·API 키·개인정보를 응답에 넣지 않는다.

각 파생 지표의 `currentQuality`는 Funding이면 `fundingQuality`, OI이면 `priceOiQuality`다. Funding의 `METADATA_UNAVAILABLE`, `METADATA_STALE`, `FUTURE_METADATA`, `UNVERIFIED_INTERVAL`, `GAPPED_SETTLEMENTS`, `INVALID_HISTORY`, `INSUFFICIENT_HISTORY`, `STALE_SETTLEMENT` 등을 정상으로 바꾸지 않는다. 현재 품질이 READY가 아니면 changes/path는 CURRENT_UNAVAILABLE로 보류하며, 상세 보류 이유는 파생 응답 경고에서도 확인할 수 있다.

Funding 변화는 현재 파생 경고와 같은 Snapshot 수신시각의 DB 버전·정밀 원값을 기준으로 비교한다. 나중에 보충된 정정값이나 조회 중 교체된 Snapshot을 섞지 않는다. 메타데이터가 없는 예전 Snapshot은 환산 근거가 없는 상태로 읽으며 기존 저장 결과를 새 규칙으로 덮어쓰지 않는다. 신규 주기 조회/품질 코드의 실제 서버 적용 여부는 [현재 현황](../00-overview/current-status.md)을 따른다.

[구현 규칙](../30-features/market-analysis/history-and-dynamics-v1.md) · [API 목차](index.md)
