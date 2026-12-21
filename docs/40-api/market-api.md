---
title: 시장 API
type: api
status: active
owner: project
tags: [documentation, api]
related: [indicator-dynamics]
updated: 2026-09-10
---

# 시장 API

시장 API는 로그인 필요. 사용자 상태 변경에는 CSRF를 적용한다. 관측 조회는 현재 저장/캐시 자료를 읽으며 외부 수집을 직접 실행하지 않는다. `structure`는 저장된 마감 캔들로 사건을 평가하여 공용 Zone 장부를 갱신할 수 있다.

| Method | 경로 | 권한 | 설명 |
| --- | --- | --- | --- |
| `GET` | `/api/v1/market/overview` | 로그인 | 최신 Ticker와 Provider 상태를 함께 조회 |
| `GET` | `/api/v1/market/tickers` | 로그인 | 수신된 최신 Ticker 목록 조회 |
| `GET` | `/api/v1/market/providers` | 로그인 | 연결·신선도·재연결 상태 조회 |
| `GET` | `/api/v1/market/candles` | 로그인 | OHLCV 시계열과 누락 구간 조회 |
| `GET` | `/api/v1/market/candles/recovery` | 로그인 | 캔들 복구의 `generatedAt`, `enabled`, `running`, `storageUnavailable`, `tickerStaleAfterMillis`, `configuredSeries`, 영속 `states`·`gaps` 조회. DB 실패는 명시하며 GET은 복구를 실행하지 않음. [응답 계약](../30-features/market-analysis/candle-downtime-recovery.md) · [상태 화면](../60-ui/candle-collection-status.md) |
| `GET` | `/api/v1/market/indicators` | 로그인 | 최신 Candle 기준 기술지표 조회 |
| `GET` | `/api/v1/market/structure` | 로그인 | 마감된 캔들 기준의 가까운 Zone 후보·별도 이탈/돌파 사건·`trendState` 조회 |
| `GET` | `/api/v1/market/derivatives` | 로그인 | BTCUSDT 가격·OI 패턴·독립 위험 경고·Funding 환산/보류·개별 품질 조회 |
| `GET` | `/api/v1/market/derivatives/funding-history` | 로그인 | Funding 자동 보충·정산값 개수·최근 정산·주기 관측 상태 읽기 |
| `GET` | `/api/v1/market/derivatives/windows` | 로그인 | OI·정산 전 요율의 6개 구간 변화와 실제 정산 이력. 현재 판단/과거 발행과 별도인 [응답 계약](../30-features/market-analysis/derivatives-multi-window.md#api저장-계약) |
| `GET` | `/api/v1/market/environment` | 로그인 | 거시·시장·온체인 9개 지표와 독립 Context |
| `POST` | `/api/v1/market/environment/refresh-market` | 로그인+CSRF | CoinGecko 수동 갱신, 전체 공통 15분 제한 |
| GET | `/api/v1/market/regime` | 로그인 | 종합 판단·영역별 근거·입력 Snapshot |
| GET | `/api/v1/market/environment/extensions` | 로그인 | 미연결 확장 상태 |
| WS | `/ws/v1/market` | 로그인·Origin 검사 | 시세·Provider 스트림 |

상세 계약은 [현재 계산 규칙](../30-features/market-analysis/index.md)을 참고한다. [관측 이력·변화 API](history-api.md) 첫 버전도 제공한다.

`funding-history`는 `BINANCE_FUTURES`·`BYBIT`의 보충 상태 배열을 읽는다. 조회가 외부 수집을 실행하지 않으며, 원값 조회 완료와 기존 정책의 환산 가능 상태를 구분한다. 필드·시각·제한은 [Funding 보충 계약](../30-features/market-analysis/funding-history-recovery.md), 배포 여부는 [현재 현황](../00-overview/current-status.md)을 따른다.

## 2026-09-09 응답 보완

- `structure`: 기존 `zones.supports/resistances`를 유지하고 `eventRuleVersion/eventQuality/recentEvents/eventWarnings`를 추가했다. 사건은 차트 limit과 독립적인 최대251개 저장 봉에서 재구성한다. [필드·시각·품질·범위 계약](../30-features/market-analysis/zone-events.md).
- `derivatives-v1.1`: Provider의 기존 `state`와 함께 `priceOiState/priceOiQuality/fundingQuality/riskSignals`를 반환한다. 주기 미확인 시 Funding 원값은 유지하고 환산은 null이다. 개별 경고의 코드·위험도·관측시각·근거 ID를 제공한다.
- `composite-regime-v1.1`: 유효 경고의 최대 위험을 유지한다. 경고 미관측과 위험 자료 일부 미확인을 `NO_ELEVATED_FLAG` / `PARTIAL_UNKNOWN`으로 구분한다.
- 구 Snapshot의 새 품질 필드 누락은 `LEGACY_UNVERIFIED`, 경고 목록은 빈 목록으로 읽으며 정상 인증으로 간주하지 않는다. [버전·호환·보류 계약](../30-features/market-analysis/risk-corrections-v11.md).

## IR-04 추세 설명 응답 보완

- `trend-v2.1`: `structure` 응답의 `trendState.timeframes[].movement`를 추가한다. 기존 `trendState`와 호환 `regime`의 점수·상태 코드·배점·가중치·분류 경계를 바꾸지 않는다.
- `movement` 필드는 `status`, `lookbackBars`, `from`, `to`, `closeChangePercent`, `ma120ChangePercent`, `ma120SlopeAtrPerBar`, `atr14`, `explanation`이다. `from/to`는 10개 간격 양 끝에 있는 캔들의 마감 시각이다.
- 변화 값은 `(현재 / 10봉 전 − 1) × 100`인 종가·MA120 변화율과 `(현재 MA120 − 10봉 전 MA120) / (10 × 현재 Wilder ATR14)`인 ATR/봉 기울기다. 설명 전용이고 점수·위험·Signal에 반영하지 않는다. 주기에 따라 비교 기간이 다르므로 합산하지 않는다.
- `movement.status=READY`는 모든 변화 수치 사용 가능, `PARTIAL`은 일부 계산만 불가다. ATR14가 0이면 ATR 정규화값만 null로 두고 유효한 가격/MA 변화율과 ATR 0을 유지한다. 구조 근거 부족으로 주기 상태가 `PARTIAL`이어도 movement는 `READY`일 수 있다.
- 필수 봉 부족·지연·누락의 `INSUFFICIENT_DATA / STALE / GAPPED`에는 movement 숫자 메트릭을 모두 null로 반환한다. 이전 JSON에 movement가 없으면 `LEGACY_UNVERIFIED`로 읽고 0·정상 상태를 추정하지 않는다.
- `composite-regime-v1.2`: ‘상승 조건 우세(높음)’ 등의 방향 문구를 사용하고 같은 종합 입력의 `inputs.trend.timeframes[].movement`를 제공한다. 위 v1.1의 독립 경고·최대 위험·`PARTIAL_UNKNOWN` 계약은 그대로 유지한다.
- 추가 DB 마이그레이션은 없다. 새 버전·입력으로 새 Snapshot ID는 달라질 수 있지만 과거 Snapshot의 버전·ID·점수·문구는 재계산하거나 덮어쓰지 않는다.

필드 계산·표시·구 버전 호환은 [IR-04 상세 계약](../30-features/market-analysis/trend-explanation-v21.md)을, 최종 통합 검증·실서버 적용은 [현재 현황](../00-overview/current-status.md)을 따른다.

- [확장 초안](indicator-dynamics-api.md)
- [API 목차](index.md)
