---
title: OI·Funding 구간별 변화
type: feature
status: active
owner: project
tags: [derivatives, history, multi-window]
related: [indicator-dynamics, derivatives-rules]
updated: 2026-09-10
---

# OI·Funding 구간별 변화

## 승인 범위와 구현 상태

2026-09-10 사용자 승인으로 코드 구현 및 전체 백엔드530개·프런트211개 테스트와 빌드를 통과했다. 서버 적용 결과는 [현재 현황](../../00-overview/current-status.md)에 별도로 기록한다. 기존 1시간 파생 위험 규칙, 종합 Regime, Signal, 과거 공용 발행 원문은 변경하지 않는다.

## 같은 시간 창, 서로 다른 의미

| 구분 | 현재 값 | 5분·15분·1시간·4시간·24시간·7일 비교 |
| --- | --- | --- |
| 미결제약정(OI) | 거래소별 BTC 수량 및 확보된 경우 USDT 환산 참고액 | `(현재 BTC 수량 / 과거 BTC 수량 - 1) × 100`, 단위 `%` |
| 정산 전 Funding | 거래소가 현재 제공하는 변동 가능한 정산 전 요율·다음 정산 예정 시각 | 요율의 차이, 단위 `%p`; 정산 회차·주기 변경 여부도 표시 |
| 정산 완료 Funding | 실제 정산 요율·정산 시각 | 5분마다 정산한 것처럼 복제하지 않음. 직전 정산과 최근 24시간·7일의 실제 정산 이력으로 분리 |

- Binance Futures와 Bybit의 BTCUSDT 무기한 선물만 대상이다. 전 세계 BTC OI나 두 거래소의 단순 합산값으로 표시하지 않는다.
- OI 증감은 가격 변화가 섞인 달러 환산액이 아니라 BTC 수량으로 계산한다. Bybit 단일 방향/양방향 나누기 2 등 서로 다른 원천 정의를 혼합하지 않는다.
- Funding `0.01% → 0.02%`의 변화는 `+0.01%p`다. 음수·0을 지날 수 있으므로 상대 증가율을 사용하지 않는다.
- 정산 전 요율과 실제 정산 원값은 별도 시계열이다. 현재 메타데이터로 과거 정산 주기를 추정하거나 무조건 8시간이라고 가정하지 않는다.

## 자료와 시간 기준

2026-09-10 후속 [OI 비교 이력 자동 보충](oi-comparison-backfill.md)으로 기존 설치에서도 최근8일의 같은 기준 OI 격자를 점검하고 빈 구간을 추가 수집한다. 초기 수집 시작 후7일을 기다리는 방법과 구분하며, 아래 정산 전 Funding 축적 한계는 그대로 유지한다.

1. OI는 기존 5분 관측·중단 구간 보충 자료를 재사용한다. 현재와 정확히 각 구간 전 시각을 개별 조회하여 최근 500개 제한으로 7일이 잘리지 않는다. 같은 원천 URL·단위·정의 버전·단측 수량 기준만 비교하며 기준값 부재/충돌 시 보류한다.
2. 정산 전 Funding은 독립 수집기로 약60초 간격(기존 파생 설정 공유)에 조회하고 V12에 매 성공 관측을 보존한다. 실제 원천 시각·수신 시각·다음 정산 시각·응답에서 확인한 주기를 저장한다. 실제 관측한 시점부터 축적하고, 서버 중단 시간이나 수집 시작 전 예상치를 실제 정산값으로 메우지 않는다.
3. 각 창은 실제 기준 시각·비교 시각·단위를 제공한다. 미래 자료, 기준점 부재, 원천 정의 변경, 수집 실패·지연은 숫자 0 대신 보류 사유로 표시한다.
4. 예상치 기준값은 `현재 원천 시각 − 비교 기간` 이전 120초 이내 값이다. 같은 다음 정산 시각이면 주기 미확인을 붙인 원값 차이도 표시하지만 8시간 환산하지 않는다. 다른 회차는 양끝 주기가 모두 확인되고 같을 때만 ‘다른 정산 회차 비교’로 표시한다. 주기 불명/상이면 보류한다. 이는 양끝 비교이지 중간 경로의 추세·주기 불변·연속 수집을 검증한 결과가 아니다.
5. 현재 표시는 과거 공용 발행과 별도 API/응답이다. 7일치 관측 배열을 기존 발행에 추가하지 않아 원문 불변성과 용량 제한을 유지한다.

## 화면

파생 상세창에 거래소별 작은 표를 두고 6개 구간을 함께 비교한다. 정산 전/정산 완료, `%`/`%p`, 기준 시각과 결측 사유를 명시한다. 세부 정산 이력과 계산 설명은 접어서 공간을 절약한다. 색상만으로 상승·하락이나 매수·매도 신호를 전달하지 않는다.

구현은 거래소 선택 버튼과 6행 표를 사용한다. 계산 기준은 값의 호버·초점·클릭 도움말로 제공한다. 정산 이력은24시간/7일 선택과6행 페이지로 표시하고 기존1시간 위험 근거는 접힌 상세로 유지한다. 세션 만료는 기존 로그인 처리에 연결하고 창을 닫으면 요청·타이머를 해제한다. 60초 갱신, 조회 실패 시 이전 정상값 제거, 화면 응답90초 초과 시 이전 조회 경고를 적용한다.

## API·저장 계약

- `GET /api/v1/market/derivatives/windows`: 로그인 필요, 외부 수집·개인 확인 기준 변경 없이 읽기 전용. `version=derivatives-windows-v1`, `asOf`, `appliedToRegime=false`, 고정2개 거래소의 `oi`/`live`/`settled`를 반환한다.
- `oi`: 상태·BTC 수량·동일 시각 가격의 USDT 참고액·원천 정의·6개 변화 창. `live`: 상태·원요율(%)·다음 정산·분 단위 주기·원천 URL·6개 변화 창.
- 창: `window`, `status`, `change`, `unit`, `currentAt`, `baselineAt`. 결측은 `null`이고0이 아니다. OI는`%`, Funding은`%p`.
- 현재 수집 실패·저장 오류·3분 신선도 초과·다음 정산 시각 경과 시 예상치 변화 계산을 중단한다. OI는 수신3분·원천15분 기준을 유지한다. 일부 원천 실패가 다른 원천이나 기존 위험 계산을 실패시키지 않는다.
- `settled`: 최근7일 원값 최대500개(상한 도달을 별도 표시),24시간 내 관측 개수, 현재 정산 주기 품질, 직전 요율 차이. 개수는 누락 없는 전체 정산 수가 아니다. 기존 주기·연속성 정책을 통과하지 못하면 직전 차이도 보류한다.
- [V12](../../../backend/src/main/resources/db/migration/V12__create_funding_quote_history.sql): `funding_quote`와`funding_quote_collection`. 예상치를 기존 정산/발행 테이블에 섞지 않는다. 주기 미확인 값에8시간을 기본값으로 채우지 않는다.
- 후속 [V13 예상치 실행 기록](../../50-data/funding-quote-executions.md)은 적용 이후 수집 성공/실패를 별도 보존한다. 기존 V12 비교 기준점·실제 정산값·수집 주기는 유지한다. 같은 예상치 반복 수신도 별도 실행이지만 새 관측값이나 정산 횟수로 세지 않는다.
- 자동 삭제·보존 기간 정책은 이번 범위에 없다. 예상치 과거자료 복구·장기7일 축적·투자 신호 승격은 미완료다.

## 코드·검증

- 서버: [구간 계산](../../../backend/src/main/java/com/bitcoinwatch/market/derivatives/DerivativesWindowsService.java), [현재 요율 수집](../../../backend/src/main/java/com/bitcoinwatch/market/derivatives/FundingQuoteClient.java), [독립 수집 수명](../../../backend/src/main/java/com/bitcoinwatch/market/derivatives/FundingQuoteService.java), [저장·복원](../../../backend/src/main/java/com/bitcoinwatch/market/derivatives/FundingQuoteStore.java).
- 화면: [컴포넌트](../../../frontend/src/components/DerivativesWindows.vue), [응답 검증·표현·요청 수명](../../../frontend/src/derivativesWindows.ts).
- 추가19개 서버·5개 프런트 테스트:6개 기준점·정의/주기/회차 구분·0/음수·미래 수신 제외·같은 원천 시각 충돌 시 덮어쓰기 차단·저장 실패 상태 복원·1만 개 이상 이후에도7일 예상치 기준값 조회·로그인 필요·Vue 실제 렌더링·세션/요청 정리. 자동 테스트는 별도H2 DB이며 실제 PostgreSQL 적용과 구분한다.

## 수용 기준

- 7일 OI가 500개 한도로 잘리지 않고 동일 원천·동일 기준의 자료로 계산된다.
- Funding 예상치의 저장·재시작 복원·실패 상태와 부족한 이력의 표시를 검증한다.
- 각 구간의 기준점, 누락·정의/주기 변경, 정산 회차, 음수·0·부호 전환을 테스트한다.
- 기존 판단·인증·저장된 발행에 회귀가 없고 프런트 테스트/빌드 및 문서 검사를 통과한다.
- 장시간 실제 축적, 7일 예상치 확보, 투자 효용 검증은 자동 테스트·첫 배포 성공과 구분한다.

## 관련 문서

- [기존 파생 규칙](derivatives-rules.md)
- [정산 이력 보충과 주기 검증](funding-history-recovery.md)
- [현재 현황](../../00-overview/current-status.md)
- [구현 계획](../../00-overview/implementation-plan.md)

## 원천 확인

- [Bybit ticker](https://bybit-exchange.github.io/docs/v5/market/tickers): 현재 Funding 요율·다음 정산 시각·주기 필드.
- [Bybit 정산 이력](https://bybit-exchange.github.io/docs/v5/market/history-fund-rate): 실제 정산 이력과 별도의 정산 주기 확인.
- [Binance 시장 데이터](https://developers.binance.com/docs/derivatives/usds-margined-futures/market-data/rest-api/Mark-Price): Mark Price의 Funding 관련 필드. 정산 완료 이력과 분리한다.
