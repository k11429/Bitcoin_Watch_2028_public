---
title: BTC 파생환경 계산 규칙
type: feature
status: active
owner: backend
tags: [analysis, current-rules]
related: [indicator-dynamics]
updated: 2026-09-10
---

# BTC 파생환경 계산 규칙

2026-09-10 [OI·정산 전 Funding 구간별 비교](derivatives-multi-window.md)를 별도 수집·표시 기능으로 추가했다. 아래 위험 판단 규칙과 실제 정산 원값 정책은 유지하며, 새 예상치나6개 변화 창을 위험 점수에 합산하지 않는다.

- 구현일: 2026-09-08
- 현재 규칙 버전: `derivatives-v1.1` (2026-09-09 IR-02/03 보완)
- 계약: 로그인 전용 `GET /api/v1/market/derivatives`
- 위치: `backend/src/main/java/com/bitcoinwatch/market/derivatives/`

## 역할과 범위

추세와 독립적인 파생시장 환경 분석이다. Binance Futures·Bybit BTCUSDT 선형 무기한 선물의 가격·미결제약정(OI)·최근 확정 Funding을 설명한다. 현물 차트의 거래소·시간봉 변경과 무관하다. 추세 점수에 더하지 않으며 종합 Regime 첫 버전에서 위험 축에 사용한다. 실제 주문·계정 포지션 조회·API 키는 사용하지 않는다.

## 공개 API와 수집

| 공급자 | API 경로 | 이번 요청 |
| --- | --- | --- |
| Binance Futures | `/fapi/v1/fundingRate` | `symbol=BTCUSDT&limit=30` |
| Binance Futures | `/futures/data/openInterestHist` | `symbol=BTCUSDT&period=5m&limit=60` |
| Binance Futures | `/fapi/v1/klines` | `symbol=BTCUSDT&interval=5m&limit=20` |
| Binance Futures | `/fapi/v1/fundingInfo` | 조정 계약 목록에서 BTCUSDT의 `fundingIntervalHours` 확인 |
| Bybit | `/v5/market/funding/history` | `category=linear&symbol=BTCUSDT&limit=30` |
| Bybit | `/v5/market/open-interest` | `category=linear&symbol=BTCUSDT&intervalTime=5min&limit=60` |
| Bybit | `/v5/market/kline` | `category=linear&symbol=BTCUSDT&interval=5&limit=20` |
| Bybit | `/v5/market/instruments-info` | `category=linear&symbol=BTCUSDT`, `fundingInterval` 분 단위 |

공식 정의: [Binance USDⓈ-M 시장 데이터](https://developers.binance.com/en/docs/catalog/core-trading-derivatives-trading-usd-s-m-futures/api/rest-api/market-data), [Bybit Funding](https://bybit-exchange.github.io/docs/v5/market/history-fund-rate), [Bybit OI](https://bybit-exchange.github.io/docs/v5/market/open-interest), [Bybit Kline](https://bybit-exchange.github.io/docs/v5/market/kline). 2026-09-08 실제 공개 요청과 두 Provider 수집 성공을 확인했다. 거래소 정책·지역·호출 제한에 따라 이후 가용성은 달라질 수 있다.

서버는 Provider별 독립 작업으로 수집 완료 후 60초 간격, 요청당 8초 제한을 사용한다. 브라우저는 15초마다 서버 캐시를 조회한다. 요청 실패를 지역 우회나 사설 API로 대체하지 않는다. 오류는 Provider별로 표시하고 다음 정기 수집에서 재시도한다.

Funding은 최근 30회, OI는 최근 5분 관측 60개를 요청한다. 기존 파생 판단은 1시간 비교를 유지하고 별도 변화 설명은 4시간/24시간 OI를 비교한다. 추가 흐름 분석은 [시범 규칙](indicator-path-v01.md)을 따른다. 수집 주기는 유지하며 IR-03에서 현재 주기 메타데이터 요청을 거래소별 1회 추가했다. 과거 보충 요청에는 현재 메타데이터를 붙이지 않는다. 재시작 전후 원천 관측 버전과 마지막 성공 Snapshot은 DB에 보존한다. 제공된 최근 구간 밖 장기 이력의 완전성을 보장하지 않으며 백테스트에는 당시 가용성 검증이 필요하다. [저장·변화 규칙](history-and-dynamics-v1.md)을 참고한다.

2026-09-09 후속 [Funding 정산 이력 자동 보충](funding-history-recovery.md)은 구현·개발 서버 첫 적용을 마쳤다. 첫 실시간 수집 성공 후 별도 작업으로 최근 8일 Funding만 추가 조회하고, 이후 이력 부족·검증 가능한 구간의 누락·지연에는 15분 제한을 두고 재조회한다. 느린 조회나 실패가 현재 수집을 막지 않으며, 보충 원값은 다음 성공 수집에 병합한다. 같은 출처의 이전 Funding 목록은 최근 8일 범위에서 보존하고 현재 API의 정산값은 그대로 유지한다. 주기 적용 근거를 소급 생성하지 않으며 가격·OI·주기 정보의 신선도를 보충 완료 시각으로 연장하지 않는다. 실제 검증과 한계는 [현재 현황](../../00-overview/current-status.md)을 따른다.

## 단위와 시각

- Funding 원시 비율 × 100 = 정산 Funding(%). 다음 회차 예상 Funding이 아니다.
- 주기는 원천 메타데이터의 분 단위를 시간으로 환산한다. 해당 정산 구간의 적용 근거와 실제 두 정산 시각의 차이를 대조하며 오차는 1초 이내만 허용한다. 시각 차이를 반올림해 주기를 새로 만들지 않는다.
- 8시간 비교 Funding(%) = 정산 Funding(%) × 8 ÷ 검증된 원천 주기(시간). 단순 비교 환산이지 복리 수익률·예측·미래 주기 보장이 아니다. 적용 근거가 없거나 정산 간격이 다르면 원값은 남기고 환산값을 제공하지 않는다.
- Binance OI는 `sumOpenInterest` BTC 수량을 사용하며 `sumOpenInterestValue` 금액을 수량으로 취급하지 않는다.
- Bybit는 `singleOpenInterest` BTC 단측 수량을 우선 사용한다. 해당 필드 없이 양측 `openInterest`만 있으면 2로 나누고 변환 근거를 응답한다. 역선물 USD 단위는 지원하지 않는다.
- 최신 OI 기준시각을 종료 시각으로 삼아 정확히 1시간 전 OI와 비교한다. 가격은 같은 두 5분 경계의 선물 봉 시가다. 진행 중 봉의 변동 종가로 과거 경계 가격을 대체하지 않는다.
- 가격/OI 변화율(%) = (종료 값 ÷ 시작 값 − 1) × 100. 시작 값이 없거나 0 이하이면 판단을 보류한다. 누락 값을 보간하지 않는다.
- OI 명목금액(USDT) = 종료 BTC 수량 × 같은 시각 가격. 참고 추산값이며 분류에는 수량 변화율을 사용한다.
- `asOf`, 평가 구간, Funding 정산 시각, `receivedAt`, `lastAttemptAt`을 구분한다. 정산 관측은 Snapshot 수신시각과 평가시각 이전이어야 하며, 미래 수신 메타데이터도 제외한다. Snapshot `receivedAt`은 수집을 마친 시각이지 거래소 최초 공개시각이 아니다. 메타데이터 자체 수신시각은 별도로 보존한다.

## Funding 주기 품질 — funding-interval-v1.0

[공통 정책](../../../backend/src/main/java/com/bitcoinwatch/market/derivatives/FundingIntervalPolicy.java)을 현재 경고·변화 환산·path의 연속성 검증에 함께 사용한다.

- [Bybit instruments-info](https://bybit-exchange.github.io/docs/v5/market/instrument)는 현재 `fundingInterval`을 분 단위로 제공한다. [Binance fundingInfo](https://developers.binance.com/en/docs/catalog/core-trading-derivatives-trading-usd-s-m-futures/api/rest-api/market-data)는 주기/상한/하한 조정 계약 목록이다. BTCUSDT 항목이 없다는 이유로 8시간을 만들지 않는다.
- 현재 API 정보에는 역사 적용시각이 없으므로 `effectiveFrom/effectiveUntil`은 비워 둔다. `observedFrom`은 최초 실제 확인시각이며 현재 주기를 그 이전 정산에 소급하지 않는다.
- 같은 거래소·종목·출처·주기를 3분 이내 간격으로 정상 수신했을 때만 관측 구간을 이어 붙인다. 메타데이터 실패, 3분 초과 공백, 주기/출처 변경은 구간을 끊는다. 마지막 메타데이터 수신이 평가시각보다 3분 넘게 오래됐으면 현재 Funding 해석을 보류한다.
- 확정 정산 쌍 전체를 덮는 적용 근거가 필요하다. 8시간 주기에서 16/24시간 떨어진 두 정산은 `GAPPED_SETTLEMENTS`이며 +0.04%를 +0.02%/8h 등으로 낮추지 않는다. 겹치는 구간에서 다른 주기가 발견돼도 보류한다.
- 원천이 실제 적용구간을 명시한 경우를 표현하는 계약은 있으나 현재 두 API가 역사 주기 변경 이력을 제공하는 것은 아니다. 관측으로 확인한 주기 변경은 새 구간부터 축적하며, 구간 사이를 임의 보간하지 않는다.
- `METADATA_UNAVAILABLE`, `METADATA_STALE`, `FUTURE_METADATA`, `UNVERIFIED_INTERVAL`, `GAPPED_SETTLEMENTS`, `INVALID_HISTORY`, `INSUFFICIENT_HISTORY`, `STALE_SETTLEMENT`는 정상/중립이 아니라 보류 상태다. 원값·유효 가격/OI와 구분한다.
- 최초 배포/복원 시 예전 Snapshot에 메타데이터가 없으면 빈 목록·미확보로 읽는다. 정상 주기 자료가 축적될 때까지 환산·경고·흐름이 보류될 수 있으며 Binance 항목 미확보 시에는 계속 보류한다. 기존 Snapshot이나 과거 판단을 새 규칙 결과로 덮어쓰지 않는다.

이 정책은 관측한 메타데이터·정산의 일관성을 검사하는 것이며 공급자의 완전한 역사 변경 이력 확보를 뜻하지 않는다. 원천 보충은 별도 복구 작업이고, 재조회 자체를 실제 주기 변경의 증거로 취급하지 않는다.

현재 정산값 개수·최근 두 정산 시각·주기 관측 범위·자동 보충 상태는 별도 읽기 API `/api/v1/market/derivatives/funding-history`에서 확인한다. `FETCHED`와 환산 `READY`는 별개이며, 이 진단 API는 `funding-interval-v1.0`의 보류 기준을 완화하지 않는다.

## 초기 분류 규칙

기존 요약 `state`는 아래 순서를 유지하지만 이것만으로 위험 경고를 결정하지 않는다. `priceOiState`는 가격·OI 패턴을 독립적으로 반환하고, `riskSignals`는 유효한 경고를 모두 보존한다. 가격·OI는 1시간 변화율, Funding은 위 8시간 비교 퍼센트다. 임계값은 검증 전 초기 규칙이며 수익 확률이 아니다.

| 상태 | 조건 | 해석 한계 |
| --- | --- | --- |
| `DELEVERAGING` | OI ≤ −1%, 가격 절댓값 ≥ 0.5% | 포지션 축소 동반, 청산인지 자발적 종료인지 구분 불가 |
| `LONG_CROWDING` | 가격 ≥ +0.5%, OI ≥ +1%, Funding ≥ +0.03% | 롱 쏠림 가능성, 실제 계정 포지션 확인 아님 |
| `SHORT_CROWDING` | 가격 ≤ −0.5%, OI ≥ +1%, Funding ≤ −0.03% | 숏 쏠림 가능성 |
| `BUILDUP_UP` | 가격 ≥ +0.5%, OI ≥ +1% | 상승·OI 증가 동반, 신규 롱 유입 확정 아님 |
| `BUILDUP_DOWN` | 가격 ≤ −0.5%, OI ≥ +1% | 하락·OI 증가 동반, 신규 숏 유입 확정 아님 |
| `POSITIVE_FUNDING_EXTREME` | Funding ≥ +0.03% | 양수 Funding 편향 |
| `NEGATIVE_FUNDING_EXTREME` | Funding ≤ −0.03% | 음수 Funding 편향 |
| `NO_STRONG_PATTERN` | 위 조건 없음 | 뚜렷한 패턴 없음, 위험 없음이 아님 |

`riskSignals`에는 DELEVERAGING·LONG/SHORT_CROWDING의 HIGH와 ±0.03% 경계 포함 Funding 극단 편향의 CAUTION을 각각 담는다. `(가격+0.8%, OI+2%, Funding−0.05%/8h)`에서도 BUILDUP_UP과 음수 Funding 경고가 공존한다. 종합 위험은 유효 경고의 최대 수준을 사용하고 같은 Funding 경고를 반복 더하지 않는다. 경고 때문에 가격 방향을 임의 반전시키지 않는다.

## 품질과 결합

- `priceOiQuality`와 `fundingQuality`를 분리한다. 정확한 1시간 가격/OI 쌍이 없으면 가격/OI만 보류하며 Funding 주기 미확보가 유효 가격/OI를 없애지 않는다.
- Snapshot 수신 후 3분, OI 기준시각 후 15분을 초과하면 해당 자료를 제외한다. Funding은 별도 주기 메타데이터 신선도와 정산 주기+30분을 확인한다. 현재 주기가 짧아졌을 때 예전 긴 주기의 신선도 여유를 그대로 쓰지 않는다.
- 시작 전에는 `WAITING`, 비활성은 `DISABLED`다. 두 근거가 모두 READY면 Provider READY, 하나만 READY면 PARTIAL이다. Funding 메타데이터 요청만 실패한 경우 원시 Funding과 유효 가격/OI는 보존하고 Funding 해석을 보류한다.
- 수집 실패는 `ERROR`다. 이전 성공 값은 시각·경고와 함께 참고로 표시하지만 분류에서는 제외한다. 오류나 미수집을 0 또는 중립으로 채우지 않는다.
- 두 거래소의 가격/OI·Funding 네 근거가 모두 정상이면 전체 READY, 일부만 정상이면 PARTIAL, 유효 근거가 없으면 판단 보류다. 유효 거래소 간 분류가 다르면 MIXED로 상충을 보존한다.
- Coverage = 정상 가격/OI 근거와 Funding 근거 수 ÷ 4 × 100. 데이터 가용 비율이지 Confidence·투자 성공 확률이 아니다.
- 화면은 이 비율을 ‘근거 확보율’로 표시하며 가격·OI/Funding의 상태를 따로 요약한다. 두 거래소의 가격·OI만 정상이고 Funding 주기 검증이 보류되면 ‘가격·OI 정상 · Funding 정산 주기 검증 대기’와50%를 함께 표시한다. ‘정상 거래소50%’나 두 자료 모두 수집 실패로 해석하지 않는다. [화면 계약](../../60-ui/dashboard.md).
- 거래소별 가격/OI/Funding/해석에 고유 근거 ID를 제공한다. 향후 종합 Regime에서 같은 근거를 중복 가산하지 않도록 사용한다.

## 검증과 남은 범위

초기 v1.0 검증 기록(2026-09-08): 신규 테스트 23개는 상태 경계·8시간 환산·시각 정렬·단위 변환·부분 장애·지연·미래 데이터·누락·0 분모·정산 ms 오차·Provider 상충·중복 Payload·인증·비활성 API를 포함했다. 당시 전체 86개 통과, 프런트엔드 빌드와 JAR 패키징 성공. PostgreSQL 서버에서 2026-09-08 21:35 KST 실로그인 조회 시 두 Provider READY와 Coverage 100%를 확인했다. 이는 아래 v1.1의 실서버 적용 결과가 아니다.

선택 지표 Long/Short Ratio는 이번 버전에서 수집하지 않으며 UI에 명시한다. 실제 청산 데이터, 전체 거래소 합산 OI, 예측 Funding, 투자 성능 검증은 미구현이다. 관측/결과 DB 보존(V5)과 제한된 과거 자동 보충(V6)은 이후 구현했으나 원천 이력의 완전성과 당시 가용성을 보장하지 않는다. 종합 Regime 첫 버전의 위험 축에는 결합되어 있다. 초기 UI 변경 당시 컴파일·빌드로 검증했으며 그 시점의 브라우저 시각 검증은 별도 수행하지 않았다.

## 2026-09-09 IR-02/03 보완 상태

리뷰에서 지적한 첫 일치 상태의 경고 누락과 인접 정산 시각 기반 주기 추정은 이번 v1.1에서 코드로 보완했다. 상세 수용 기준은 [IR-02/03](../../00-overview/investment-improvement-plan-2026-09-09.md)을 따른다.

- 회귀 검증 항목: BUILDUP/DELEVERAGING과 독립 Funding 경고, 경계·거래소 상충·부분 품질, 1/4/8h·실제 적용 변경·8h 정산 1/2회 누락·ms 오차·중복/역순·충돌·지연/미래 메타데이터.
- 이전 메타데이터 없는 Snapshot 역직렬화, 주기 관측의 DB 보존/복원과 asOf 제외, 메타데이터 실패 시 유효 가격/OI 보존도 검사한다.
- 이번 변경을 실제 PostgreSQL 서버에 적용하고 새 주기 관측이 충분히 축적되는지 확인하는 운영 검증은 별도다. 최신 실행 결과와 실서버 반영 여부는 [현재 현황](../../00-overview/current-status.md), 전체 [9E 검증](../../70-operations/investment-validation-plan.md)을 따른다.

## 후속 변화 분석과 관련 문서

이 문서는 현재 실행 규칙을 설명한다. [지표 이력·변화 분석 설계](indicator-dynamics.md)는 전체 목표이며, [첫 버전](history-and-dynamics-v1.md)은 설명 전용으로 구현했다. 기존 임계값을 자동으로 대체하지 않는다.

- [시장 분석 목차](index.md)
- [단계별 계획](../../00-overview/implementation-plan.md)
