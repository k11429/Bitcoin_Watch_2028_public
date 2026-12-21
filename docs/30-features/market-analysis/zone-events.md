---
title: 지지 이탈·저항 돌파 사건 장부
type: feature
status: active
owner: backend
tags: [zone, events, correctness, history]
related: [IR-01, market-structure, observation-history]
updated: 2026-09-09
---

# 지지 이탈·저항 돌파 사건 장부

## 구현 범위

`zone-events-v1`은 가까운 현재 지지·저항 후보와 최근 마감된 캔들의 이탈·돌파 사건을 분리한다. [투자 리뷰 IR-01](../../00-overview/investment-improvement-plan-2026-09-09.md)의 후보 필터로 사건이 사라지는 문제를 보완하는 코드다. 배포·실제 DB 적용·최종 통합 검증 여부는 [현재 현황](../../00-overview/current-status.md)을 따른다.

- 가까운 후보의 중심 가격 필터와 지지·저항 각각 최대 3개 반환은 유지한다. 먼 Zone을 모두 현재 후보로 표시하는 방식이 아니다.
- 사건은 해당 시점에 후보였던 Zone의 경계를 마감된 캔들의 종가가 넘은 관측이다. 후보에서 사라지더라도 사건 장부의 경계·시각·상태를 별도 반환한다.
- 대상은 `BINANCE_SPOT/BTCUSDT`, `UPBIT/KRW-BTC` 두 현물 시장과 `1m/5m/15m/1h/4h/1d/1w/1M`이다. 다른 종목 요청은 기존 후보 분석과 별개로 사건 `UNSUPPORTED`를 반환하며 임의 장부 범위를 생성하지 않는다.
- 서버의 구조 API 조회 시 기존 DB 봉을 평가한다. 외부 API 수집을 시작하지 않으며 자체 상시 감시·Push·자동 주문 기능이 아니다. 아무도 구조 화면을 조회하지 않는 동안에는 이 장부 평가도 실행하지 않는다.
- 차트 `limit`과 별개로 최근 최대 251개 **저장 봉**을 고정 분석창으로 사용한다. 진행 중이거나 마감·수신 시각이 평가 시각보다 미래인 캔들은 사건 근거에서 제외한다. 진행 중인 캔들이 포함돼 조회된 경우 실제 분석에 쓰는 마감된 캔들 수는 줄어든다.

## 사건 생성과 상태

분석창의 마감된 캔들을 순서대로 재구성한다. 교차 봉 직전까지 확정된 Pivot과 그때의 지표로 후보를 계산하고, 이전 종가에서 다음 마감된 캔들의 종가로 경계를 넘었는지 확인한다. 현재 시점의 ATR·경계를 과거 사건에 그대로 소급 적용하지 않는다.

| 상태 | 의미·전환 |
| --- | --- |
| `BREAK` | 지지는 당시 하단 아래, 저항은 당시 상단 위로 마감된 캔들의 종가가 처음 넘어감. 아직 연속 두 봉 확인은 아님 |
| `CONFIRMED` | 첫 교차 봉 바로 다음 캔들의 마감 종가도 같은 고정 경계 밖에 있음. `confirmedAt`에 두 번째 봉 마감 기록 |
| `INVALIDATED` | 이후 마감된 캔들의 종가가 이탈·돌파 경계 안쪽으로 돌아와 이번 사건 추적 종료. Zone 자체가 영구 무효라는 뜻이 아님 |
| `EXPIRED` | 기준 첫 Pivot이 고정 분석창 밖으로 이동해 추적 범위 종료. 시장에서 구간의 효력이 사라졌다는 판단이 아님 |

교차 시작과 연속 두 봉 확인은 시간상 연속된 마감 캔들을 요구한다. 누락을 가로질러 두 번 관측한 가격만으로 확인하지 않는다. 확인 뒤 누락이 생겼다고 기존 `confirmedAt`을 지우지 않고, 이후 추적의 품질을 별도로 알린다. 경계 안쪽 복귀 후 새 교차가 발생해야 재무장하며, 경계 밖에 계속 머무는 매 봉을 새 사건으로 만들지 않는다. 복귀 가격이 지지 하단~중심 또는 저항 중심~상단에 있어 현재 후보 중심 필터에서 빠져도, 기존 사건의 고정 경계를 재무장 대상으로 유지한다.

만료는 임의의 시간·봉 수를 시장 유효기간으로 정한 규칙이 아니다. 현행 저장 분석창에서 계속 추적할 수 있는지의 경계다. 종료 사건의 DB 행은 삭제하지 않으며, 응답은 현재 창의 사건·추적 중인 사건과 최근 기록을 조회한다. 화면은 진행 중인 사건을 우선해 요약 2개·상세 12개까지 표시하고 전체 응답 개수와 표시 개수를 구분한다.

## 시간·고정 근거 계약

| 필드 | 뜻 |
| --- | --- |
| `id` | 규칙·시장·주기·Zone 식별·첫 교차 봉으로 만드는 안정 ID. 같은 사건 반복 조회/재시작 중복 방지 |
| `zoneId`, `zoneVersion`, `zonePivotTimes` | 시장·주기·종류·첫 Pivot 식별과 첫 기록 당시 경계/확정 Pivot을 포함한 버전·군집 Pivot 목록. 첫 Pivot만 창 밖으로 이동해도 남은 공통 Pivot으로 동일 교차 사건 중복을 막음 |
| `lower`, `upper`, `crossingClose` | 장부에 처음 기록한 당시 Zone 경계와 첫 교차 종가. 이후 가까운 후보 재계산으로 덮어쓰지 않음 |
| `firstPivotTime`, `pivotConfirmedAt` | Zone 근거 Pivot과 그 확정시각. 이탈/돌파 확인 시각과 다름 |
| `crossingCandleOpenTime`, `occurredAt` | 첫 교차가 관측된 마감 캔들의 시작과 마감. 시장 봉 기준 시각 |
| `evidenceAvailableAt` | 현재 재구성에 사용한 근거 봉들의 수신 완료 시각. 원천 최초 공개시각 또는 당시 서버의 최초 인지시각을 보장하지 않음 |
| `firstDetectedAt` | 이 서버가 사건을 장부에 처음 기록한 시각. 재조회·재시작으로 갱신하지 않음 |
| `confirmedAt`, `invalidatedAt`, `expiredAt` | 연속 두 봉 확인, 경계 안쪽 복귀, 추적 범위 종료 시각 |
| `evaluatedThrough` | 사건을 평가한 최근 마감 캔들의 종료 시각 |

현재 사건은 모두 저장 봉 재구성이므로 `historicalReconstruction=true`다. 서버가 꺼져 있던 기간을 보충하여 찾은 사건도 발생일에 실시간으로 포착했다고 표시하지 않는다. 과거 사건들을 새 실시간 알림으로 발송하지 않는다.

현재 캔들 DB는 원천 정정 전체 버전·원천 최초 공개시각을 보존하지 않는다. 첫 기록의 사건 경계·종가는 보존하지만 이것만으로 완전한 역사 시점 재현이나 당시 실제 발행 상태 장부를 완성한 것은 아니다. IR-06의 전체 발행·열람 기록은 별도 과제다.

## 품질과 실패 처리

- 사건의 `quality=READY`는 해당 기록의 봉 근거가 현재 규칙에 맞는다는 뜻이다. 예측 정확도나 성공 확률이 아니다.
- `eventQuality`는 저장 분석창의 사건 처리 품질이며 실시간 수집 신선도 보장이 아니다. 최신 봉의 경과시간 자체를 별도 STALE로 분류하는 기능은 아직 없으므로 사건의 `evaluatedThrough/occurredAt`과 기존 연결·캔들 품질을 함께 확인한다.
- 분석창 자체에 봉 누락·마감 시각 불일치가 있으면 사건이 생성되지 않았더라도 전체 `PARTIAL`로 표시한다. 빈 사건 목록을 정상 자료와 혼동하지 않는다.
- `MISSING_CANDLES`이면 연속성을 확인할 수 없는 구간의 추가 확인을 보류한다. `REVISED_CANDLE`이면 최초 교차 봉의 종가 정정을 확인한 상태로, 기존 기록은 남기고 추가 확인을 보류한다.
- 응답 전체의 `eventQuality`는 `READY/PARTIAL/INSUFFICIENT_DATA/UNSUPPORTED/ERROR` 등을 사용한다. 구형 응답과 미평가 경로는 `NOT_EVALUATED`로 구분한다.
- 저장·조회 실패 시 현재 가까운 후보는 유지하지만 사건 목록을 성공 자료로 반환하지 않는다. `eventQuality=ERROR`와 사용자용 경고를 반환한다. 내부 SQL·비밀값은 응답 경고에 담지 않는다.
- 기록된 사건이 없다는 것은 분석창·품질·지원 범위 안에서 현재 사건 기록이 없다는 뜻이지, 시장의 모든 지지·저항 사건이 없었다는 뜻이 아니다.

## API·화면·저장

인증된 `GET /api/v1/market/structure`의 기존 `zones.supports/resistances`를 유지하고 `zones.eventRuleVersion/eventQuality/recentEvents/eventWarnings`를 추가한다. 별도 외부 수집이나 비인증 장부 경로를 열지 않는다. 현재 Zone 요약 아래와 구조 설명 팝업에서 최근 사건을 표시한다. Zone 도움말의 기존 의미·후보 색상과 사건 경고를 구분한다.

현재 화면 제목은 ‘최근 지지 이탈·저항 돌파’다. 해당 시간 구간이 끝난 캔들은 문서와 화면에서 ‘마감된 캔들(Closed candle)’, 짧은 표시는 ‘마감 캔들’로 표현한다. `BREAK`는 ‘첫 마감 확인’, `CONFIRMED`는 ‘2개 캔들 연속 확인’으로 표시하고, 기존 상태 전환·종가 기준·장부 값은 바꾸지 않는다. 현재 설명의 용어만 표시 단계에서 치환하며 과거 발행 원문은 유지한다. 영역 배경과 글자색은 공통 다크 테마를 사용한다. [화면 기준](../../60-ui/dashboard.md).

[V7 마이그레이션](../../../backend/src/main/resources/db/migration/V7__create_zone_event_ledger.sql)은 다음 두 테이블을 추가한다.

- `market_zone_event_scope`: 허용된 16개 시장·주기 범위, 범위별 행 잠금과 입력 지문 및 최근 평가/봉 마감/수신 기준시각. 같은 입력의 반복 계산·쓰기를 줄인다.
- `market_zone_event`: 안정 ID, 범위, 발생/최초 기록 시각, 현재 사건 상태, 고정 근거와 추적 결과를 포함한 JSON.

범위별 트랜잭션 잠금과 사건 기본키로 동시 브라우저 조회 중 중복 생성을 막는다. 잠금 전에 조회된 오래된 요청이 늦게 들어와도 최신 평가·봉 마감·수신 기준시각보다 과거로 상태·품질·입력 지문을 덮어쓰지 않는다. 해당 요청은 최신 저장 장부를 반환한다. 사건 생성 시 경계·버전·첫 기록시각을 고정하고 현재 추적 상태를 갱신한다. 모든 상태 전환을 별도 불변 행으로 저장하는 전체 발행 장부는 아니다.

V7은 기존 캔들·계정 테이블을 변경하지 않는 추가형 마이그레이션이다. 이전 애플리케이션으로 되돌릴 경우 새 테이블을 남겨도 기존 경로에서 사용하지 않는다. 이전 버전에서는 새 사건 기능이 보이지 않으며 중단 기간의 평가도 하지 않는다. 이미 적용된 V7을 수정·삭제하거나 테이블을 지우는 방식의 복귀는 하지 않는다. 실행 전 백업·실제 DB 적용과 복귀 확인은 별도 운영 검증이다.

## 검증 코드와 남은 범위

- [엔진 회귀 테스트](../../../backend/src/test/java/com/bitcoinwatch/analysis/structure/SupportResistanceEventEngineTests.java): 리뷰의 지지 95.65~96.35에서 종가 94→93, 저항 대칭 사례, 진행 중인 캔들/미래 수신, 누락, 재진입·재무장, 분석창 만료, 최초 기록시각과 재구성 구분, 교차 봉 정정.
- [장부·API 테스트](../../../backend/src/test/java/com/bitcoinwatch/market/candle/MarketStructureEventTests.java): 저장소 객체 재생성, 동시 조회 중복 방지, 인증·후보/사건 분리, 차트 limit 독립성, 지원 범위 제한, 저장 실패 시 후보 보존.
- [기존 구조 API 테스트](../../../backend/src/test/java/com/bitcoinwatch/market/candle/MarketStructureControllerTests.java): 확정 Pivot 시각과 차트·추세 독립성.
- [화면 해석 테스트](../../../frontend/tests/zoneEvents.test.mjs): 지지·저항 상태, 누락/정정/복귀/만료 명칭, 진행 중 사건 우선 정렬.

시험 존재와 최종 통과·배포 완료는 다르다. 전체 실행 결과 및 실서버 확인은 [현재 현황](../../00-overview/current-status.md)에 기록한다. 장시간 운영, 실제 장애 복구, 모든 과거 사건의 완전성 및 투자 효과를 위 테스트로 입증하지 않는다.

[사건 엔진](../../../backend/src/main/java/com/bitcoinwatch/analysis/structure/SupportResistanceEventEngine.java) · [장부](../../../backend/src/main/java/com/bitcoinwatch/market/candle/MarketStructureEventStore.java) · [응답 연동](../../../backend/src/main/java/com/bitcoinwatch/market/candle/MarketStructureEventService.java) · [화면](../../../frontend/src/components/ZoneEvents.vue) · [시장 분석 목차](index.md)
