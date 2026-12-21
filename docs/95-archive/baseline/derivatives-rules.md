---
title: derivatives-rules 문서 재정리 전 원문
type: overview
status: archived
owner: project
tags: [archive]
related: []
updated: 2026-09-09
---

# BTC 파생환경 계산 규칙

- 구현일: 2026-09-08
- 규칙 버전: `derivatives-v1.0`
- 계약: 로그인 전용 `GET /api/v1/market/derivatives`
- 위치: `backend/src/main/java/com/bitcoinwatch/market/derivatives/`

## 역할과 범위

추세와 독립적인 파생시장 환경 분석이다. Binance Futures·Bybit BTCUSDT 선형 무기한 선물의 가격·미결제약정(OI)·최근 확정 Funding을 설명한다. 현물 차트의 거래소·시간봉 변경과 무관하다. 추세 점수에 더하지 않으며 종합 Regime 결합은 9단계다. 실제 주문·계정 포지션 조회·API 키는 사용하지 않는다.

## 공개 API와 수집

| 공급자 | API 경로 | 이번 요청 |
| --- | --- | --- |
| Binance Futures | `/fapi/v1/fundingRate` | `symbol=BTCUSDT&limit=2` |
| Binance Futures | `/futures/data/openInterestHist` | `symbol=BTCUSDT&period=5m&limit=15` |
| Binance Futures | `/fapi/v1/klines` | `symbol=BTCUSDT&interval=5m&limit=20` |
| Bybit | `/v5/market/funding/history` | `category=linear&symbol=BTCUSDT&limit=2` |
| Bybit | `/v5/market/open-interest` | `category=linear&symbol=BTCUSDT&intervalTime=5min&limit=15` |
| Bybit | `/v5/market/kline` | `category=linear&symbol=BTCUSDT&interval=5&limit=20` |

공식 정의: [Binance USDⓈ-M 시장 데이터](https://developers.binance.com/en/docs/catalog/core-trading-derivatives-trading-usd-s-m-futures/api/rest-api/market-data), [Bybit Funding](https://bybit-exchange.github.io/docs/v5/market/history-fund-rate), [Bybit OI](https://bybit-exchange.github.io/docs/v5/market/open-interest), [Bybit Kline](https://bybit-exchange.github.io/docs/v5/market/kline). 2026-09-08 실제 공개 요청과 두 Provider 수집 성공을 확인했다. 거래소 정책·지역·호출 제한에 따라 이후 가용성은 달라질 수 있다.

서버는 Provider별 독립 작업으로 수집 완료 후 60초 간격, 요청당 8초 제한을 사용한다. 브라우저는 15초마다 서버 캐시를 조회한다. 요청 실패를 지역 우회나 사설 API로 대체하지 않는다. 오류는 Provider별로 표시하고 다음 정기 수집에서 재시도한다.

Funding은 최근 2회만 요청한다. Binance OI 역사 API의 제공 범위는 최근 약 1개월이며, 이번 구현은 그중 1시간 비교 구간만 사용한다. Bybit 역시 이번 버전은 최근 구간만 조회하며 장기 이력의 완전성을 보장하지 않는다. 재시작 전후 Snapshot 이력은 DB에 저장하지 않고 메모리의 마지막 성공 수집값만 보존한다. 향후 백테스트에는 별도 이력 저장과 당시 가용성 검증이 필요하다.

## 단위와 시각

- Funding 원시 비율 × 100 = 정산 Funding(%). 다음 회차 예상 Funding이 아니다.
- 최근 두 정산 시각의 간격을 시간으로 환산한다. 1~24 정수 시간과 오차 60초 이내인 경우만 허용하며 기본 8시간으로 추정하지 않는다. 거래소의 수 ms 정산 지연은 허용한다.
- 8시간 비교 Funding(%) = 정산 Funding(%) × 8 ÷ 관측 간격(시간). 단순 비교 환산이지 복리 수익률·예측·미래 정산 주기의 보장이 아니다. 과거 정산 기록 누락 여부를 별도 메타데이터로 완전히 검증하지는 못한다.
- Binance OI는 `sumOpenInterest` BTC 수량을 사용하며 `sumOpenInterestValue` 금액을 수량으로 취급하지 않는다.
- Bybit는 `singleOpenInterest` BTC 단측 수량을 우선 사용한다. 해당 필드 없이 양측 `openInterest`만 있으면 2로 나누고 변환 근거를 응답한다. 역선물 USD 단위는 지원하지 않는다.
- 최신 OI 기준시각을 종료 시각으로 삼아 정확히 1시간 전 OI와 비교한다. 가격은 같은 두 5분 경계의 선물 봉 시가다. 진행 중 봉의 변동 종가로 과거 경계 가격을 대체하지 않는다.
- 가격/OI 변화율(%) = (종료 값 ÷ 시작 값 − 1) × 100. 시작 값이 없거나 0 이하이면 판단을 보류한다. 누락 값을 보간하지 않는다.
- OI 명목금액(USDT) = 종료 BTC 수량 × 같은 시각 가격. 참고 추산값이며 분류에는 수량 변화율을 사용한다.
- `asOf`, 평가 구간, Funding 정산 시각, `receivedAt`, `lastAttemptAt`을 구분한다. 미래 기준시각과 Snapshot 이후 수신 자료는 판단에 사용하지 않는다. `receivedAt`은 세 요청을 모두 마친 시각이지 거래소 최초 공개시각은 아니다.

## 초기 분류 규칙

표의 순서대로 처음 충족한 상태를 사용한다. 가격·OI는 1시간 변화율, Funding은 위 8시간 비교 퍼센트다. 임계값은 검증 전 초기 규칙이며 수익 확률이 아니다.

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

## 품질과 결합

- 수신 후 3분, OI 기준시각 후 15분, Funding 정산 후 관측 간격+30분을 초과하면 `STALE`로 판단에서 제외한다.
- 정확한 1시간 가격/OI 쌍 또는 Funding 간격이 없으면 `INSUFFICIENT_DATA`. 시작 전에는 `WAITING`, 비활성은 `DISABLED`다.
- 수집 실패는 `ERROR`다. 이전 성공 값은 시각·경고와 함께 참고로 표시하지만 분류에서는 제외한다. 오류나 미수집을 0 또는 중립으로 채우지 않는다.
- 정상 Provider 2개는 `READY`, 1개는 `PARTIAL`, 0개는 판단 보류다. 정상 거래소 간 분류가 다르면 `MIXED`로 상충을 보존한다.
- Coverage = 정상 Provider 수 ÷ 2 × 100. 데이터 가용 비율이지 Confidence·투자 성공 확률이 아니다.
- 거래소별 가격/OI/Funding/해석에 고유 근거 ID를 제공한다. 향후 종합 Regime에서 같은 근거를 중복 가산하지 않도록 사용한다.

## 검증과 남은 범위

신규 테스트 23개: 상태 경계·8시간 환산·시각 정렬·단위 변환·부분 장애·지연·미래 데이터·누락·0 분모·정산 ms 오차·Provider 상충·중복 Payload·인증·비활성 API. 전체 86개 통과, 프런트엔드 빌드와 JAR 패키징 성공. PostgreSQL 서버에서 2026-09-08 21:35 KST 실로그인 조회 시 두 Provider `READY`와 Coverage 100%를 확인했다.

선택 지표 Long/Short Ratio는 이번 버전에서 수집하지 않으며 UI에 명시한다. 실제 청산 데이터, 전체 거래소 합산 OI, 예측 Funding, 장기 DB 이력, 종합 Regime 결합, 투자 성능 검증은 미구현이다. 이번 UI 변경은 컴파일·빌드로 검증했으며 브라우저 시각 검증은 별도 수행하지 않았다.
