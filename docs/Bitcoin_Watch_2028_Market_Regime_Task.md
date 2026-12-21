---
title: 시장 국면·현물 파생 수급·고래 진단 사용자 과제
type: requirement
status: draft
owner: project
tags: [regime, source-requirement, research]
related: [market-regime-tracking]
updated: 2026-09-23
---

> 사용자 첨부 원문 v0.1을 보존한 요구사항입니다. 아래 시장 수치는 당시 제안의 예시이며 운영 관측값으로 등록하지 않았습니다. 현재 구현 범위·후속 단계는 [시장 국면·수급 추적](30-features/market-analysis/market-regime-tracking.md)을 확인하세요. 원문의 미구현 상태 설명과 현재 배포 상태는 구분합니다.

# Bitcoin Watch 2028 — 시장 국면·현물/파생 수급·고래 진단 과제

- 과제 ID: BW28-MARKET-REGIME-001
- 문서 버전: 제안 v0.1 / 2026-09-23
- 우선순위: P0 (제안)
- 대상 프로젝트: Bitcoin_Watch_2028
- 권장 저장 위치: `C:\use_pjt\Bitcoin_Watch_2028\docs\Bitcoin_Watch_2028_Market_Regime_Task.md`
- 기존 기술 방향: Windows 11, Java/Spring Boot, PostgreSQL, Vue 반응형 웹, Android WebView, FCM
- 상태: 요구사항·설계 문서. 실제 프로젝트 소스, DB, 서버, 알림 설정을 변경하지 않았다.

## 1. 과제 목적

가격이 움직였다는 사실뿐 아니라, 그 움직임의 수급 배경과 취약성을 설명한다.

1. 현물 수요를 동반한 상승과 선물 레버리지 확대를 구분한다.
2. 신규 매수와 숏커버링의 동시 존재를 표현한다.
3. 건강한 조정 후보, 레버리지 청산, 분배 위험, 판단 유보를 구분한다.
4. 주문 크기 기반 대형 체결, 온체인 지갑, 공시된 기관 보유를 구별한다.
5. 데이터가 부족하면 부족하다고 표시한다. 모르는 값을 중립이나 안전으로 바꾸지 않는다.
6. 2026~2027년 분할 축적과 2028년 이후 보유 전략의 판단 자료로 사용한다. v1은 자동 주문을 하지 않는다.

이 문서의 규칙은 검증 전의 설계 가설이다. 점수는 상승 확률이 아니고, 가격 하락이나 이익 실현은 그 자체로 고점 분배의 증명이 아니다.

## 2. 이번 시장 검토 스냅샷

검토 기준: 2026-09-23 한국시간 01:15~01:21 무렵. 제공업체별 관측시각은 다르다. 다음 자료는 동시 체결 수준의 정밀한 단일시점 데이터셋이 아니다.

| 자료 | 확인 값 | 시점·한계 | 출처 |
|---|---|---|---|
| BTC 가격 | 약 USD 86,132, 당일 고가 87,291 / 저가 85,111 | 01:20 무렵 가격 조회. 가격 피드의 개별 거래소 기준은 확인되지 않음 | 전용 시세 조회 도구 |
| CoinGlass BTC OI | 약 USD 61.78B | 웹페이지 조회값. 원관측시각 미표시 | S1 |
| CoinGlass 24h 거래대금 | 현물 USD 6.24B / 선물 USD 83.55B | 해당 제공업체의 관측 시장 범위. 약 13.4배라는 비율은 자금 유입 비중이 아님 | S1 |
| Coinalyze BTC OI | 전체 USD 31.0B, 24h +0.47%; 무기한 USD 29.7B, +0.03% | CoinGlass와 별도 모집단. 차액을 자금 이탈로 해석 금지 | S2 |
| Coinalyze 24h 청산 | 롱 USD 27.5M / 숏 USD 65.9M | 해당 집계 표본. 과거 기사에서 본 다른 24h 창과 합산 금지 | S3 |
| Bybit BTCUSDT 펀딩 | 다음 정산 예상값 +0.003256% / 8h | 2026-09-22 16:06:45 UTC 응답. 확정 지급값이 아님 | S4 |
| OKX BTC-USDT-SWAP 펀딩 | 직전 정산 +0.00544099%; 현재 기간 예상 +0.00517153% | 응답시각 16:06:15 UTC, 직전 정산 16:00 UTC, 다음 00:00 UTC | S5 |
| ETF 순유입 | 9/21 USD +999.0M; 최근 3거래일 +1,591.5M; 최근 5거래일 +845.2M | 미국 거래일. 최신 집계값이며 이후 수정 가능 | S6 |
| ETF 9/22 | 미집계 | 종목별 '-'와 합계 0.0은 확정 0이 아님 | S6 |
| Strategy BTC 매입 | 9/14~9/20 950 BTC, 약 USD 75.7M | 9/21 공시로 확인. 해당 기간의 매입이지 현재 호가창의 주문은 아님 | S7 |
| ForeDex 대형 체결 CVD | Binance·Bybit 하락, Bitfinex USD/USDT 정체 | 사용자 제공 9/22 화면의 주장. 1개월 표시창이며 원시자료/방법론 미검증 | 사용자 첨부 |

### 2.1 해석

현재 설명 가능한 기본 가설은 **ETF 수요가 뒷받침하고 숏커버링이 가세한 상승 이후의 고점 부근 소화**다. 고점 분배가 확인된 상태도, 현물만으로 오른 순수 현물 장세도 아니다. 공개 OI·펀딩 스냅샷만으로는 광범위한 신규 롱 과열을 강하게 뒷받침하지 못한다.

그러나 거래소별 연속 현물 CVD, 같은 계약의 수량 기준 OI 이력, 최신 엔티티 보정 고래 잔고를 확보하지 못했으므로 판정 확신은 제한된다. 위 판단은 사람이 증거를 종합한 해석이며, 아래 규칙엔진을 실제 실행한 결과가 아니다.

### 2.2 정정·주의점

- Bitfinex CVD 정체는 장기 고래의 미매도 또는 축적 증거가 아니다.
- CVD 감소는 해당 구간의 공격적 매도 체결이 공격적 매수 체결을 웃돌았다는 뜻이다. 단순 거래량 감소와 구별한다.
- 가격이 유지되는 동안 CVD가 감소하면 매도 흡수 가능성도 있지만, 흡수 주체와 의도를 식별한 것은 아니다.
- 72K는 사용자 첨부 시점의 단기보유자 실현가격 주장이다. 최신 확정 지표나 고정 지지선으로 하드코딩하지 않는다.
- 평균 온체인 원가는 개인들의 실제 매수가나 수익인 사람의 비율을 직접 측정하지 않는다.

## 3. 판정은 서로 다른 축으로 분리

| 축 | 출력 예시 | 목적 |
|---|---|---|
| 가격 구조 | 상승 / 횡보 / 하락 / 판단 불가 | 추세·지지·돌파 유지 |
| 수급 동력 | 현물 동반 / 레버리지 확대 / 숏커버링 후보 / 혼합 / 판단 불가 | 움직임의 배경 |
| 공급 압력 | 낮음 / 높아짐 / 분배 위험 후보 / 판단 불가 | 매도 압력과 수요 흡수 |
| 데이터 품질 | 충분 / 제한 / 부족 | 무엇을 실제 확인했는가 |

종합 국면은 `SPOT_SUPPORTED_RALLY`, `POST_BREAKOUT_CONSOLIDATION`, `HEALTHY_PULLBACK_CANDIDATE`, `LEVERAGE_BUILDUP_RISK`, `LEVERAGE_FLUSH`, `DISTRIBUTION_RISK`, `AMBIGUOUS`, `INSUFFICIENT_DATA` 등으로 제안한다.

상승 추세와 분배 위험은 동시에 존재할 수 있다. 공급 압력이 높아도 새 수요가 흡수하면 가격은 오를 수 있다. 하나의 상승/하락 점수로 상충 신호를 숨기지 않는다.

## 4. MVP 데이터 범위 및 수집 설계

| 데이터 | v1 수집 방법 | 주기 제안 | 중요 제한 |
|---|---|---|---|
| BTC 가격·봉·거래량 | 거래소 공개 REST/WS, 기존 Upbit 수집 유지 | WS + 1분 봉, 4h/일/주 집계 | 달러·USDT·원화 시장을 구분 |
| 해외 현물/선물 체결 | Binance, Bybit 우선 | WS → 1분 집계 | 체결 방향·중복·재연결 복구 |
| OI | 거래소 REST, Coinalyze 보조 | 1~5분 | 계약 단위·단면/양면·집계범위 통일 |
| 펀딩 | 확정 history + 예상 ticker 분리 | 예상 1~5분, 정산 이벤트 별도 | 간격 1/4/8h 혼동 방지 |
| 청산 | Bybit allLiquidation 등 공식 스트림 | 이벤트 → 1분 집계 | 방향 필드 의미·수집 누락 표시 |
| ETF | Farside 등 공개 자료, 초기 수동 입력/CSV 허용 | 미국 장 종료 뒤 갱신·재확인 | 공식 무료 API가 있다고 가정하지 않음 |
| 온체인 지표 | 선택한 분석업체의 허가된 API/수동 입력 | 일간 | 유료범위·라벨오차·수정 가능성 |
| 고래/기관 공시 | 공시와 원문 링크를 가진 이벤트 | 발생 시 | 거래시점과 공시시점 분리 |
| 김치프리미엄 | Upbit + 해외 BTC 기준 + USD/KRW | 1~5분 | 환율 관측시각, USDT/USD 괴리 |

Coinalyze API는 문서 확인 시 무료 API 키 방식이며 분당 40호출 제한이다. 심볼별 호출 차감과 과거 데이터 보관 제한을 설계에 반영한다. 장중 데이터는 약 1,500~2,000개 관측치만 보관하므로 당일부터 자체 저장을 시작해야 한다. 일봉 데이터는 별도 정책이다. [S8]

CoinGlass의 현물 CVD API는 문서상 특정 유료 플랜부터 지원한다. 웹에서 차트를 볼 수 있다는 이유로 자동화 API까지 무료라고 가정하지 않는다. 따라서 v1은 공개 체결의 자체 집계와 허용된 무료 API를 우선한다. [S9]

### 수집 범위 운영 원칙

해외거래소 API의 서비스 지역·이용조건을 지키고 차단 우회를 설계하지 않는다. 연결이 불가능하면 다른 허용 소스를 사용하고 범위 감소를 표시한다. API 키는 서버의 환경변수/비밀저장소에 보관하고 브라우저나 FCM 본문에 포함하지 않는다. 주문 권한은 필요 없다.

## 5. 지표 정의

### 5.1 가격 구조

기존 MA20/60/120/200, ATR, 거래량, 지지/저항 Zone을 재사용한다. 계산은 마감된 봉만 사용한다. 상승·하락 구조의 기준을 4시간과 일간으로 나누고, 아직 완성되지 않은 봉에는 예비 상태를 표시한다.

지지선은 확인된 피벗, 기존 돌파 구간, 거래량 밀집 구간 등 선정 규칙과 생성시각을 함께 저장한다. 피벗 확인에 미래 봉이 필요하면 그 확인시각 이전의 백테스트에서 사용하지 않는다.

### 5.2 OI — 가격 상승과 계약 증가 분리

USDT 선형 계약의 기본 관계:

```text
notional_quote = position_quantity_btc × mark_price
quantity_change = quantity_now / quantity_before - 1
quantity_change = (1 + notional_change) / (1 + price_change) - 1
```

마지막 역산식은 같은 선형계약·같은 가격 기준에만 적용한다. 예를 들어 BTC 수량은 10,000으로 그대로이고 가격만 80,000→88,000으로 올랐다면 USD OI는 8억→8.8억이지만 신규 포지션 수량은 증가하지 않았다.

인버스 계약은 계약의 USD 액면·승수를 기준으로 원계약량을 보존한다. 모든 OI를 BTC로 나누면 인버스 계약에서는 가격 변화만으로 수량이 변하는 착시가 생길 수 있다. 옵션 OI는 선물 OI와 합쳐 방향성 노출로 해석하지 않는다.

Bybit의 확인된 문서는 `openInterest`/`openInterestValue`를 양면, `singleOpenInterest`/`singleOpenInterestValue`를 단면으로 구분한다. 현재 응답의 60,141.55 BTC와 30,070.775 BTC는 서로 다른 집계 기준이다. 문서와 버전에 따라 단면값을 선택하고 원래 값은 유지한다. 모든 거래소의 값을 일괄적으로 2로 나누어서는 안 된다. [S10, S11]

### 5.3 Funding — 확정·예상·정산 간격 분리

```text
rate_decimal = 0.0001
rate_percent = 0.01%
funding_equivalent_8h = rate_decimal × 8 / interval_hours
```

8시간 환산은 비교용 단순 비례 환산이며 실제 청구액은 해당 계약의 실제 정산값과 시점을 따른다. 예상값을 확정값으로 저장하지 않는다. 과거 확정값의 합계와 실시간 예상값을 같은 종류의 지표처럼 합산하지 않는다.

지속적인 양수 펀딩은 롱의 보유 비용을 의미하지만 상승·하락을 확정하지 않는다. 고정 임계치와 함께 계약별 최근 90일 백분위, 지속시간, 수량 기준 OI와 현물 매수 동반 여부를 본다.

### 5.4 현물/선물 CVD

```text
delta_btc = sum(taker_buy_quantity) - sum(taker_sell_quantity)
delta_quote = sum(taker_buy_price × quantity) - sum(taker_sell_price × quantity)
cvd = previous_cvd + delta
normalized_delta = (buy_notional - sell_notional) / (buy_notional + sell_notional)
```

분모가 0이면 `NO_TRADES`로 처리한다. API 끊김을 거래 0으로 바꾸지 않는다. CVD는 매수자와 매도자의 수를 비교하는 것이 아니라 누가 호가를 공격했는지 분류한다. 매도 체결의 상대방에는 매수자가 항상 존재한다. [S9]

Binance aggTrade의 `m=true`는 매수자가 maker라는 의미이므로 taker는 매도다. Bybit `publicTrade`의 `S`는 taker 방향이다. 서로 다른 거래소 필드의 의미를 어댑터에서 통일한다. [S12, S13]

CVD는 시작점에 의존하므로 원시 누적 절대값보다는 고정된 1h/4h/24h/3d 창의 변화량과 정상화 비율을 쓴다. 거래소 합산 전 동일한 시간창·통화단위·현물/파생 구분을 맞춘다. 전송 중복을 제거하되 Bybit에서는 같은 `seq`에 여러 메시지가 올 수 있으므로 `seq`만으로 중복 제거하지 않는다. [S13]

### 5.5 대형 체결은 고래 신원 지표가 아니다

v1 이름은 `large_trade_flow`를 권장한다. 예시 구간은 미화 1만~10만, 10만~100만, 100만 이상으로 설정 가능하게 한다. 이는 검증 전 분석용 구간이며 ForeDex의 방법론을 재현했다고 주장하지 않는다.

공개 체결은 분할 주문의 일부일 수 있다. 큰 체결을 특정 지갑 보유자와 연결하거나 작은 주문을 개인 투자자로 단정하지 않는다. 거래소별 원체결과 집계체결의 단위 차이도 기록한다. 장외 대량거래, RPI, 블록 거래가 식별되는 경우 일반 호가시장 흐름과 분리한다.

### 5.6 ETF

미국 거래일별 1일·3거래일·5거래일·20거래일 순유입을 계산한다. AUM 변화에는 가격 상승 효과가 있으므로 현금 흐름 대신 사용하지 않는다. ETF 자금의 일부는 선물 헤지를 동반할 수 있으므로 전부 방향성 강세 베팅이라고 부르지 않는다.

`PENDING`, `PARTIAL`, `REPORTED`, `REVISED`, `NON_TRADING_DAY`를 구분한다. 미집계 상품이 남은 합계는 확정 일계가 아니다. 값이 '-'인데 표 합계가 0.0인 사례는 `value=null, status=PENDING`으로 저장한다. [S6]

### 5.7 고래 온체인·실현손익

선택적 추가지표는 엔티티 보정 1,000~10,000 BTC 집단 잔고, 거래소 유입/유출, 장기보유자 거래소 송금, 실현이익, STH-SOPR, STH 실현가격 등이다. 업체별 고래/장기·단기 정의와 라벨 버전을 저장한다.

거래소 유입은 매도 가능한 물량 증가와 관련된 관찰값이지 매도 완료 증거가 아니다. 내부 지갑 이동, 담보 이전, 수탁 재배치 등을 분리할 수 없으면 불확실성을 유지한다. 최신 엔티티 보정 데이터를 확보하지 못하면 `whale_accumulation=UNKNOWN`이다.

## 6. 초기 규칙엔진 — 검증 전 제안

모든 규칙은 시간창·출처·품질 조건이 충족된 자료로만 계산한다. 아래의 90백분위, 2회 확인 등은 초기값이며 백테스트로 조정한다. 결측 필수 입력을 false로 처리하지 말고 규칙 결과 자체를 UNKNOWN으로 처리한다.

| 국면 | 핵심 조건의 조합 | 함께 확인할 반증 |
|---|---|---|
| 현물 동반 상승 | 가격 구조 상승 + 복수 현물시장 CVD 양호 + 수요 자료 개선 | 가격만 상승하고 현물 방향 악화 |
| 건강한 조정 후보 | 조정 중 4h 지지 유지 + 수량 OI 정체/감소 + 펀딩 정상화 + 현물 매도 완화 + 중기 수요 유지 | 지지 이탈, ETF 지속 유출, 현물 매도 확산 |
| 레버리지 확대 위험 | 수량 OI 변화율과 펀딩이 최근 분포 상단 + 현물 수요 부진 | 지속적 현물 매수와 과열 해소 |
| 숏커버링 후보 | 가격 상승 + 비정상적으로 큰 숏 청산 + OI/펀딩이 신규 롱 급증을 뒷받침하지 않음 | 청산 감소 뒤에도 현물 유입·상승 지속 |
| 레버리지 청산 | 가격 하락 + 원계약/수량 OI 급감 + 롱 청산 급증 | 현물도 지속 유출이면 단순 건강한 청산으로 분류 금지 |
| 분배 위험 | 가격 돌파 실패/구조 훼손 + 복수 현물시장 지속 매도 + ETF 유출 또는 검증된 공급 압력 증가 | 현물 수요 회복 및 지지 재탈환 |
| 판단 유보 | 핵심자료 결측, 출처 불일치, 관찰창 부족, 상충 신호 | 추가 자료 확보 후 재평가 |

### 판정 순서

1. 자료 품질과 범위를 검증한다.
2. 추세·수급·공급압력 축을 각각 계산한다.
3. 강한 반증을 함께 출력한다.
4. 국면 후보가 복수이면 혼합/모호 상태를 유지한다.
5. 4시간봉 마감 시 평가 이력을 확정하고 1시간 단위로 예비 상태를 갱신한다.

분배 판단에 펀딩 과열을 필수로 요구하지 않는다. 실제 현물 매도 중심의 약세에서는 OI와 펀딩이 낮아질 수 있다. 반대로 ETF 유입 하나로 다른 위험을 무효화하지 않는다.

## 7. 데이터 품질 — 기능의 일부

공통 필드:

```text
source, source_url, instrument, market_type, contract_type,
source_event_time, source_window_start, source_window_end,
published_at, available_at, collected_at,
value_raw, unit_raw, value_normalized, unit_normalized,
status, coverage_id, methodology_version, revision,
normalization_version, parser_version, raw_payload_hash
```

- `available_at`은 시스템이 실제 활용할 수 있었던 시점이다. 알려지지 않았으면 과거 시점으로 추정해 넣지 않는다.
- 가격·OI의 오래된 관측치에는 STALE 표시를 하고 관련 확신을 낮춘다.
- ETF는 미국 영업일 및 게시 지연 기준으로 신선도를 판단한다. 토요일부터 월요일까지 일정 시간이 지났다는 이유만으로 장애라고 표시하지 않는다.
- 출처별 OI 정의가 다르면 같은 시계열에 이어 붙이지 않는다. 교체시 새로운 coverage/methodology 버전으로 시작한다.
- 원화 거래대금과 달러 거래대금, 거래량과 순유입, 총액과 증감액을 혼용하지 않는다.
- 데이터 누락으로 경고가 사라졌을 때 '시장 위험 해소' 알림을 보내지 않는다.

## 8. 구현 구조

```text
공개 API / WS / 검증된 수동입력
  → SourceAdapter
  → 원본 관측치 및 수집로그 저장
  → Normalizer + DataQualityGate
  → FeatureService (1h / 4h / 1d / 3d / 5거래일)
  → DeterministicRegimeEngine
  → EvidenceBuilder
  → Vue Dashboard + FCM
  → 선택적 LLM 해설
```

LLM에는 검증된 수치, 상태, 근거만 전달한다. 계산·누락치 대체·지표 기준 변경을 LLM에 맡기지 않는다. 추정과 확인 사실을 별도 문장으로 출력하도록 한다.

### PostgreSQL 논리 테이블 제안

| 테이블 | 용도 |
|---|---|
| `market_instrument` | 상품·단위·승수·OI집계방식·펀딩간격 |
| `market_observation` | 원관측치·출처·시각·상태·원본 JSONB |
| `market_bar` | 마감 봉, 거래량 및 구조 지표 |
| `trade_flow_bar` | 현물/선물·거래소별 taker 매수/매도, 대형 체결 구간 |
| `derivative_snapshot` | OI 원계약/수량/명목액·예상펀딩 |
| `funding_settlement` | 실제 정산 펀딩 |
| `etf_flow_daily` | 미국 거래일·펀드·공개시각·수정 이력 |
| `onchain_observation` | 엔티티 정의·라벨 버전을 가진 온체인 자료 |
| `market_assessment` | 규칙버전·입력 참조·근거·반증·데이터충분성 |
| `alert_event` | 상태전이·중복키·발송·재시도 |

가격·금액·수량은 NUMERIC 또는 적절한 정밀도 정책을 사용한다. JSONB 원본만 저장하지 말고 조회/집계할 핵심 필드를 분리한다. 원시 체결은 월 파티션 및 보관 정책을 두고 1분 집계를 장기 보관하는 방향을 검토한다. 정확한 보관량은 실제 트래픽 측정 후 확정한다.

### API 제안 — 아직 구현된 엔드포인트가 아님

```text
GET /api/market/btc/assessment
GET /api/market/btc/evidence?assessmentId=...
GET /api/market/btc/flows?window=24h
GET /api/market/btc/data-quality
GET /api/market/btc/assessment-history
```

## 9. 화면과 알림

상단 카드는 '현재 국면 / 현물·파생 동력 / 공급압력 / 데이터충분성' 네 가지로 구성한다. 근거 클릭 시 원수치·단위·시점·기간·출처·변경이력을 볼 수 있게 한다.

알림 예시:

> [BTC 수급 변화 — 예시]
> 분배 위험 후보로 전환. 복수 현물시장의 24h 매도 우위가 지속되고, 4h 지지 구간 이탈 후 회복에 실패했다. 최근 3거래일 ETF 순유입도 음수로 전환했다. 온체인 고래 지표는 미확보이므로 고래 분배는 단정하지 않는다.

기본은 동일 규칙 상태가 마감된 4h 봉 두 번 유지될 때 알림을 검토한다. 가격 구조 붕괴 등 별도 긴급 규칙은 한 번의 마감 확인으로 처리할 수 있도록 구분한다. 동일 국면은 예시 6시간 쿨다운을 적용하되, 심각도 증가와 데이터 복구는 별도 이벤트로 처리한다. 수치가 조금 움직였다는 이유만으로 반복 푸시하지 않는다.

## 10. 테스트·완료 기준

| 테스트 | 기대 결과 |
|---|---|
| 가격만 +10%, 선형 계약 BTC 수량 동일 | 신규 포지션 증가 판정 없음 |
| Bybit 양면·단면 OI 혼재 | 정규화 후 중복 집계 방지, 원본 보존 |
| 펀딩 0.0001 입력 | 화면 0.01%, 100배 오류 없음 |
| 예상 펀딩은 상승, 확정 펀딩은 unchanged | 서로 다른 시계열로 표시 |
| ETF 전 펀드 '-' / 합계 0 | PENDING, 순유입 0 신호 생성 금지 |
| 최근 거래일 ETF 값 수정 | 버전 생성, 과거 실제사용값 보존 |
| Binance m=true 체결 | taker_sell로 집계 |
| Bybit publicTrade S=Buy | taker_buy로 집계 |
| Bybit allLiquidation S=Buy | 롱 포지션 청산으로 집계 |
| 동일 WS 체결 재수신 | 중복 합산하지 않음 |
| Bybit 동일 seq의 서로 다른 체결 | 누락시키지 않음 |
| 10분 WS 단절 | GAP 표시, CVD를 안전/중립으로 보정하지 않음 |
| 가격 유지 + CVD 하락 | 매도 관측, 흡수 가능성 표기; 고래 축적 확정 금지 |
| 고래주소 거래소 입금만 관측 | 매도 완료가 아니라 잠재 공급압력 |
| 파생 거래대금이 현물의 10배 | 이것만으로 파생 주도 확정 금지 |
| Coinglass 61.78B와 Coinalyze 31.0B 입력 | 차액을 OI 급감으로 계산하지 않음 |
| 차트 1개월 CVD와 실시간 1h 펀딩 비교 | 창 차이를 표시하고 단일 인과 결론 억제 |
| API 결측으로 분배 조건 사라짐 | 위험 해소 알림 금지, 데이터 부족으로 전환 |
| 신규 종목/거래소 추가로 합계 OI 증가 | 범위 변경 표시, 기존 동일 표본 증감 별도 |

Bybit 청산 스트림의 `S`는 체결 taker가 아니라 청산된 포지션 방향이며 문서상 `Buy`는 롱 청산을 의미한다. 또한 가격 필드는 bankruptcy price이므로 일반 체결가와 구분해 명목액 산출 방법을 기록한다. [S14]

### 백테스트

2022~2026 가격 백테스트에 모든 지표를 억지로 채워 넣지 않는다. 미국 현물 BTC ETF 이전 시기에는 해당 특징을 미존재로 둔다. 자료별 실제 가용기간과 공개시각에 맞춰 테스트한다. 현재 무료 API의 짧은 보관기간만으로 2022년부터의 분봉 OI/CVD까지 확보했다고 주장하지 않는다.

시간순 학습·검증·테스트, 워크포워드 검증을 적용한다. 미래의 가격/ETF/지갑 라벨/수정된 지표가 과거 입력에 유입되지 않도록 한다. 롤링 백분위는 시점 이전 자료만으로 계산한다.

평가 항목은 경고 이후 7/14/30일 수익률, 최대 역행폭, 최대 순행폭, 오경보 수, 월 알림 횟수, 경고 선행시간, 결측 상황에서의 오판으로 구성한다. '분배 의도'는 직접 관측할 수 없으므로 미래 가격 하락을 고래의 의도가 확인된 정답으로 취급하지 않는다. 현물 장기 보유/DCA 기준과 비교해 상승 참여를 과도하게 놓치는지도 본다.

## 11. 실행 순서

### P0-A: 관측 가능한 것부터
가격, OI, 예상/확정 펀딩, ETF 일별 흐름, 데이터 품질, 국면 이력. Coinalyze 무료 키 및 거래소별 접근 가능성을 먼저 확인한다.

### P0-B: 수급의 핵심
현물·선물 CVD를 거래소별로 분리 수집하고, 대형 체결 구간·롱/숏 청산을 더한다. 두 곳 이상 현물 확인이 없는 경우 광범위한 시장 판정은 제한한다.

### P1: 고래·기관 정밀화
엔티티 보정 온체인 데이터, 공시 이벤트, 선물 베이시스/CME 커버리지, 거래소 프리미엄, 수탁·거래소 내부이전 필터를 확장한다. 데이터 비용과 라벨 한계를 평가한 뒤 진행한다.

### 완료의 의미
대시보드 숫자를 띄우는 데서 끝나지 않고, 왜 그 판정이 나왔는지 재현 가능하며, 결측/단위 오류가 안전 판정으로 바뀌지 않고, 동일 입력과 규칙 버전으로 동일 결과를 재생할 수 있어야 한다.

## 12. 확인한 출처

아래는 시장 스냅샷 또는 API 규약을 확인한 자료다. 웹페이지/API 응답은 이후 변경될 수 있다. 실제 구현에서는 원문 해시와 수집시각을 보존해야 한다.

- S1 CoinGlass BTC market overview: `https://www.coinglass.com/currencies/BTC`
- S2 Coinalyze BTC OI: `https://coinalyze.net/bitcoin/open-interest/`
- S3 Coinalyze BTC liquidations: `https://coinalyze.net/bitcoin/liquidations/`
- S4 Bybit 실시간 BTCUSDT ticker: `https://api.bybit.com/v5/market/tickers?category=linear&symbol=BTCUSDT`
- S5 OKX funding: `https://www.okx.com/api/v5/public/funding-rate?instId=BTC-USDT-SWAP`
- S6 Farside ETF: `https://farside.co.uk/btc/`
- S7 Strategy 8-K, 2026-09-21 공시: `https://www.sec.gov/Archives/edgar/data/1050446/000119312526396093/mstr-20260914.htm`
- S8 Coinalyze API: `https://api.coinalyze.net/v1/doc/`
- S9 CoinGlass spot CVD API: `https://docs.coinglass.com/reference/spot-cvd-history`
- S10 Bybit ticker 정의: `https://bybit-exchange.github.io/docs/v5/market/tickers`
- S11 Bybit OI 정의: `https://bybit-exchange.github.io/docs/v5/market/open-interest`
- S12 Binance Spot WS: `https://developers.binance.com/en/docs/catalog/core-trading-spot-trading/api/ws-streams/~`
- S13 Bybit public trade: `https://bybit-exchange.github.io/docs/v5/websocket/public/trade`
- S14 Bybit all liquidation: `https://bybit-exchange.github.io/docs/v5/websocket/public/all-liquidation`
- 추가 확인: Coinalyze funding, `https://coinalyze.net/bitcoin/funding-rate/`
- 추가 확인: Binance futures market data, `https://developers.binance.com/en/docs/catalog/core-trading-derivatives-trading-usd-s-m-futures/api/rest-api/market-data`

시장 해석은 확정적인 매매 지시나 수익 보장이 아니다. 핵심은 미래 가격을 단정하는 것보다 수급 변화와 판단의 한계를 일관되게 기록하는 데 있다.
