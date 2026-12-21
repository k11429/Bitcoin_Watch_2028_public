---
title: Funding 정산 이력 자동 보충과 주기 확인
type: feature
status: active
owner: backend
tags: [funding, history, recovery]
related: [derivatives-rules, observation-history]
updated: 2026-09-21
---

# Funding 정산 이력 자동 보충과 주기 확인

상태: 구현·자동 테스트·개발 서버 첫 적용 완료. Funding 정산 이력 보충과 보류 사유 확인을 보완했다. 최신 실행 검증은 [현재 현황](../../00-overview/current-status.md)에 기록하며, Funding 주기 검증 정상화·장시간 운영·기존 IR-07과 외부 데이터 후보 도입의 완료를 뜻하지 않는다.

## 보충하는 자료와 그대로 유지하는 정책

Binance Futures·Bybit의 BTCUSDT 정산 Funding 원값을 별도로 조회한다. `funding-interval-v1.0`의 주기 검증·환산·경고 규칙은 유지한다. 정산값을 더 받았어도 해당 구간 전체의 주기 적용 근거가 없으면 `UNVERIFIED_INTERVAL`로 보류한다. 현재 관측한 8시간 주기를 과거 정산에 소급하지 않는다. [파생 계산 규칙](derivatives-rules.md).

2026-09-09 15:14 KST까지의 사전 DB 확인에서는 두 거래소에 각각 정산값 31개가 있었고 최신 정산은 당일 09시였다. 현재 주기 메타데이터는 480분·`READY`였지만 주기 관측 시작은 당일 10:36이어서 최신 정산 쌍 전체를 덮지 못했다. 당시 보류의 원인은 원값 개수 부족이 아니라 주기 적용 구간의 근거 부족이었다. 이 진단을 보충 기능 적용 후의 정상화 결과로 해석하지 않는다.

공식 REST 문서 확인 범위(2026-09-09): [Binance 시장 데이터](https://developers.binance.com/en/docs/catalog/core-trading-derivatives-trading-usd-s-m-futures/api/rest-api/market-data)의 `fundingRate`는 과거 정산 시각·비율, `fundingInfo`는 조정 계약의 현재 주기를 제공한다. [Bybit Funding 이력](https://bybit-exchange.github.io/docs/v5/market/history-fund-rate)은 과거 정산 시각·비율, [상품 정보](https://bybit-exchange.github.io/docs/v5/market/instrument)는 현재 분 단위 주기를 제공한다. 이 응답에서 각 과거 정산 구간의 주기 적용시각을 확보하지 못했으므로 현재 주기로 대신 채우지 않는다.

후속 검토: 공식 과거 아카이브나 주기 변경 공지에서 실제 적용 구간을 확보할 수 있는지 별도로 검증한다. 아카이브 파일 내용·대상 기간·최신 정산 포함 여부는 이번에 검증하지 않았고 아카이브 수집기도 추가하지 않았다. 당장은 서버가 연속 관측한 주기 범위를 축적하며, 정산 1회나 특정 시각 도달만으로 정상 전환을 보장하지 않는다.

## 자동 조회와 실패 처리

- 거래소별 첫 실시간 수집 성공 후 최근 8일 정산 이력을 조회한다. 브라우저를 열거나 버튼을 누를 필요는 없다.
- 과거 조회는 현재 수집과 별도 작업으로 실행한다. 완료한 Funding 원값만 다음 실시간 수집에서 병합하며, 가격·OI·주기 메타데이터의 수신 시각을 보충 완료 시각으로 갱신하지 않는다. 느린 보충 요청이 현재 자료의 저장·공개를 막지 않아야 한다.
- 이후 정산값이 21개 미만이거나 검증 가능한 구간의 정산이 누락·지연된 경우 15분 간격 제한을 두고 다시 조회한다. `UNVERIFIED_INTERVAL`만으로 과거 원값을 계속 재조회하지 않는다.
- Funding 전용 요청은 최대 8일, 페이지당 200행·최대 16페이지로 제한한다. 불완전·잘못된 응답을 보충 성공으로 표시하지 않는다. 21개는 보충 판단 기준이며 투자 분석이나 주기 검증 충분성을 보장하는 숫자가 아니다.
- 통신·응답 실패는 2분부터 최대 6시간까지 대기 시간을 늘려 재시도한다. 실패해도 이번 실시간 수집에서 받은 가격·OI·정산 원값은 유지한다.
- 이전에 수신한 동일 거래소·동일 출처의 정산값은 최근 8일 범위에서 유지하고 새 응답의 정정값을 반영한다. 현재 주기 메타데이터를 과거 보충 응답에 붙이지 않는다.
- 보충 응답을 받기 전 시점의 실시간 Snapshot에는 그 응답을 넣지 않는다. 이미 완료된 보충 결과와 현재 조회가 겹치면 더 나중에 조회한 현재 정산값이 우선한다.
- 기존 관측 버전·Snapshot 저장 경로를 사용하며 DB 스키마를 추가하지 않는다. 보충 시도 상태는 프로세스 메모리에 있어 재시작 후 첫 성공 수집 때 다시 조회한다. 과거 발행 판단·저장 원문을 덮어쓰지 않는다.

이 기능은 [V6 서버 중단 구간 복구](history-recovery.md)의 별도 커서와 누락 장부를 대체하지 않는다. V6는 Funding·OI·가격 등 과거 관측을 최신 Snapshot과 분리해 저장하고, 이 기능은 현재 파생 Snapshot이 사용하는 Funding 정산 목록을 보충한다.

## 검증 대기 시간과 후속 개선

2026-09-21 확인: `UNVERIFIED_INTERVAL`은 정산 요율을 못 받았다는 뜻과 다르다. 해당 정산 쌍 전체에 적용된 주기를 확인할 기록이 부족하거나 충돌한다는 뜻이다. Signal 상세에서는 **정산 주기 검증 대기** 또는 **정산 주기 기록 확인 필요**로 구분하고, 원천 요율과 아직 계산하지 않은 환산값을 분리한다. 기술 코드·출처·긴 기준은 접힌 세부 기록에 보존하며, 점수·근거 확보율 미반영 사실은 기본 화면에도 남긴다. [상세 표시 계약](../../60-ui/signal-explanations.md).

대기 시간은 매일 고정된 차감 시간이 아니다. 명시된 과거 적용 구간이 없는 현재 정책은 연속 관측 범위가 직전 정산부터 최신 정산까지 모두 포함되어야 한다. 같은 주기가 지속되고 수집·정산 응답이 정상이라면:

- 최초 시작 또는 기존 기록으로 검증할 수 없는 구간 뒤에는 다음 정산까지 남은 시간과 정산 한 주기가 필요하다. 8시간 주기라면 대략 **8~16시간 + 정산 응답 수신 지연**이다. 모든 오류 유형의 복구 시간이나 하루 최대 대기 시간은 아니다.
- 검증 가능한 연속 기록을 확보한 뒤 정상 수집을 계속하면 매일 다시 기다릴 필요가 없다. 이미 검증된 정산값은 최신성 조건 안에서 유효할 수 있으므로 관측 단절이 발생했다고 즉시 과거 유효값까지 무효가 되는 것은 아니다. 이후 단절을 포함한 정산 쌍이 최신이 되면 다시 보류될 수 있다.
- 2026-09-21 22:56 KST 읽기 전용 확인에서는 Binance 현재 주기480분·메타데이터 READY·정산값30개였지만, 주기 연속 관측 시작은 당일22:11:56 KST였다. 최신17시 정산을 포함한 구간을 소급 인증할 수 없다. 같은8시간 주기·정상 연속 수집이 유지된다면 **9월22일01시→09시 정산 구간을 받은 뒤** 첫 검증이 가능하다. 09시는 조건부 예시이지 완료 약속이나 화면의 확정 예정 시각이 아니다.
- 재시작 그 자체가 항상 기록을 지우지는 않는다. DB에서 복원한 관측 범위를 사용하며 새 수신 간격·직전 성공 상태 등 연결 조건을 통과해야 한다. 3분을 넘는 관측 공백, 메타데이터 실패·충돌, 정산 누락 등이 반복되면 하루 대부분 또는 그 이상 보류될 수 있다.

현재 코드의 개선점: [DerivativesClient](../../../backend/src/main/java/com/bitcoinwatch/market/derivatives/DerivativesClient.java)는 정산값·OI·가격·주기 메타데이터를 한 조회 흐름에서 취급한다. OI·가격 조회가 먼저 실패하면 주기 조회까지 진행하지 못한다. [DerivativesService](../../../backend/src/main/java/com/bitcoinwatch/market/derivatives/DerivativesService.java)의 직전 전체 수집 오류도 [FundingIntervalPolicy](../../../backend/src/main/java/com/bitcoinwatch/market/derivatives/FundingIntervalPolicy.java)의 연속 범위 병합을 막을 수 있다. 따라서 Funding 원천 자체와 무관한 오류가 대기를 늘릴 수 있다.

후속 제안이며 아래 수집 구조 변경은 **아직 구현하지 않았다**:

1. **주기 메타데이터 수집·성공 상태·저장을 OI/가격과 분리**한다. OI만 실패하면 OI 품질만 떨어지고, 실제로 성공한 Funding 관측은 이어지도록 한다. Funding 자체 실패·실제 공백은 계속 보류한다. 변경 시 병합·복원·부분 실패·이전 발행 불변 테스트가 필요하다.
2. 상세에 실제 연속 관측 시작·최근 확인·부족 구간을 명확히 보여주고, 조건부 검증 후보 시각을 계산할 수 있는지 검토한다. 과거 고정 Signal 근거에 나중에 수집한 현재 자료를 섞지 않는다.
3. 공식 과거 주기 적용 이력·변경 공지가 검증 가능한 원천인지 조사한다. 충분한 근거를 확보한 경우에만 소급 인증을 검토하고, 정산 간격이나 현재8시간 설정만으로 확정하지 않는다.
4. 장기 운영에서는 화면·분석 서버와 분리된 상시 수집기의 운영 방식을 검토한다. 이번 문구 변경으로 서비스 등록·예약 실행·클라우드 배포를 수행하지 않는다.

검증 기준 완화·누락값을0으로 채우기·현재 주기를 과거에 소급하기는 개선으로 취급하지 않는다. 이번 작업은 표현과 진단 문서만 변경하며 `funding-interval-v1.0`·배점·확보율·DB 계약은 그대로다.

## 읽기 API와 화면

로그인 전용 `GET /api/v1/market/derivatives/funding-history`는 두 거래소의 현재 보충·주기 상태 배열을 반환한다. 이 GET은 외부 수집을 실행하지 않는다.

| 필드 | 의미 |
| --- | --- |
| `provider`, `state`, `message` | 거래소와 `PENDING / FETCHING / FETCHED / RETRY_WAIT / DISABLED` 보충 상태·설명 |
| `lastAttemptAt`, `lastSuccessAt`, `nextRetryAt` | 최근 시도·조회 성공·실패 후 다음 재시도 시각. 예정된 재시도가 없으면 null |
| `from`, `to`, `fetchedCount` | 최근 보충 요청 범위와 응답 정산값 개수. 신규 DB 행 수가 아님 |
| `availableSettlements`, `previousSettlementAt`, `latestSettlementAt` | 현재 Snapshot에서 확인하는 정산값 개수와 최근 두 정산 시각 |
| `observedFrom`, `observedThrough`, `intervalMinutes` | 현재 주기 관측 시작·최근 확인·분 단위 주기. 과거 적용 시작을 추정한 값이 아님 |
| `fundingQuality`, `fundingReason` | 기존 공통 정책의 환산 가능 여부와 보류 사유 |

파생 상세의 거래소별 접힌 ‘Funding 이력·주기 확인’에서 개수·시각·진행 상태를 KST로 표시한다. 기존 15초 화면 갱신과 병행하며 조회 실패를 정산값 0개로 표시하지 않는다. 상태 요청 실패는 유효한 파생 응답을 지우지 않고, 로그아웃·인증 만료·늦은 응답을 구분한다. `FETCHED`는 원값 조회 완료이며 `fundingQuality=READY`와 다르다. 종합 Regime의 과거 발행 화면에는 현재 진단 결과를 섞지 않는다. [화면 계약](../../60-ui/dashboard.md).

구현: [FundingHistoryRecovery](../../../backend/src/main/java/com/bitcoinwatch/market/derivatives/FundingHistoryRecovery.java), [DerivativesClient](../../../backend/src/main/java/com/bitcoinwatch/market/derivatives/DerivativesClient.java), [FundingHistoryDetails](../../../frontend/src/components/FundingHistoryDetails.vue). 자동 테스트와 실제 거래소·DB 적용 결과는 [현재 현황](../../00-overview/current-status.md)을 따른다.
