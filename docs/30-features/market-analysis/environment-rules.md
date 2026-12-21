---
title: 거시·시장·온체인 환경 분석
type: feature
status: active
owner: backend
tags: [analysis, current-rules]
related: [indicator-dynamics]
updated: 2026-09-09
---

# 거시·시장·온체인 환경 분석

- 구현일: 2026-09-08
- 규칙 버전: `environment-v1.0`
- 범위: 8단계 핵심 Context·API·화면 구현, Cboe·미국 재무부 직접 수집과 FRED 보조 전환
- 위치: `backend/src/main/java/com/bitcoinwatch/market/environment/`, `frontend/src/components/EnvironmentPanel.vue`

## 분석 역할

추세와 파생환경에 독립적인 거시경제·시장 구조·중장기 온체인 근거다. 별도의 종합 BTC Regime 엔진이 이 Context를 위험·구조·가치 구간으로 결합하며 Signal은 아직 계산하지 않는다. 원천 지표를 중복 가산하는 점수나 검증되지 않은 상승 확률을 만들지 않는다.

## 지표와 초기 표시 규칙

| 영역 | 지표 | 의미·계산 | 표시 기준 |
| --- | --- | --- | --- |
| 거시 | Cboe VIX (보조 FRED VIXCLS) | 미국 주식 옵션 기반 기대 변동성의 일별 종가, BTC 변동성이 아님 | 20 미만 / 20 이상 주의 / 30 이상 높은 변동성 |
| 거시 | 미국 재무부 BC_10YEAR (보조 FRED DGS10) | 미국 명목 국채 10년 고정만기 수익률, 연율 %, 연준 기준금리가 아님 | 4.5% 이상 높은 금리 수준 |
| 시장 | BTC·ETH 도미넌스 | 해당 자산 시가총액 ÷ CoinGecko 집계 전체 시가총액 × 100 | 실제 비중만 표시, 증감·자금 이동 추정 안 함 |
| 시장 | 전체 시가총액 | CoinGecko 집계 USD 시가총액 합계 | 현재 관측값 |
| 시장 | 전체 24시간 거래대금 | CoinGecko 집계 USD 거래대금 | 순매수·순유입액이 아님 |
| 온체인 | BTC MVRV | Coin Metrics `CapMVRVCur` = 시장 시가총액 ÷ 실현 시가총액 | 1 미만 / 1 이상 3 미만 / 3 이상 |
| 온체인 | BTC 활성 주소 | `AdrActCnt`, 일별 전송 참여 고유 주소 수 | 최근 7일 평균이 직전 7일보다 ±10% 이상 변하면 활동 증가/감소 |
| 온체인 | BTC 거래 건수 | `TxCnt`, 일별 온체인 거래 건수 | 활성 주소와 같은 7일 비교 |

표의 임계값은 프로그램의 초기 표시 규칙이며 투자 성과로 검증된 경계가 아니다. MVRV 1 미만이 바닥이나 매수 시점을 보장하지 않으며 실현 시가총액은 실제 투자자의 매입원가 총합과 동일하지 않다. 주소 수는 사람 수가 아니고 온체인 거래 건수는 거래소 체결 건수가 아니다.

활동 변화율 = `(최근 7일 합계 ÷ 직전 7일 합계 − 1) × 100`. 두 구간 길이가 같아서 평균의 비와 같다. 정확히 연속된 14일과 양수인 이전 구간 합계가 있어야 계산한다. 부족할 때 최신 일별 관측값만 표시하고 비교 부족을 경고한다. 가격 방향·단기 진입 신호와 분리한다.

## 출처·가용성

- [Cboe VIX 공식 이력](https://www.cboe.com/tradable_products/vix/vix_historical_data): `https://cdn.cboe.com/api/global/us_indices/daily_prices/VIX_History.csv`의 `DATE,CLOSE`를 사용한다. OPEN·HIGH·LOW나 VIX 선물 결제가격을 대체하지 않는다. 키 없이 직접 수집한다. 공개 배포 전에는 VIX 원천의 이용·재배포 조건을 별도로 확인해야 한다.
- [미국 재무부 공식 XML](https://home.treasury.gov/treasury-daily-interest-rate-xml-feed): `https://home.treasury.gov/resource-center/data-chart-center/interest-rates/pages/xml?data=daily_treasury_yield_curve&field_tdr_date_value={UTC연도}`에서 `NEW_DATE,BC_10YEAR`를 사용한다. 명목 국채 수익률 곡선 자료이며 실질금리·단기국채·정책금리가 아니다. [연준 H.15](https://www.federalreserve.gov/releases/h15/)도 명목 고정만기 수익률의 원천을 미국 재무부로 명시한다. 연간 조회라 월초에도 전월 자료를 포함하고, 1월 1~8일에 신선한 완료 관측이 없으면 전년도도 확인한다.
- [FRED VIXCLS](https://fred.stlouisfed.org/series/VIXCLS), [FRED DGS10](https://fred.stlouisfed.org/series/DGS10): 원천 실패·형식 오류·최신 완료 관측 부족 시 `https://fred.stlouisfed.org/graph/fredgraph.csv?id={series}&cosd={35일 전}`으로 전환한다. 두 경로가 모두 실패하거나 오래됐으면 ERROR로 기존 성공 캐시만 참고 보존한다. 다음 6시간 수집에서는 원천을 다시 우선 조회한다. FRED 전환은 모의 응답 테스트로 검증했으며, 이 실행 환경의 FRED 실연결 시간 초과 자체가 해결된 것은 아니다.
- 내부 수집 ID `FRED_VIX/FRED_YIELD`는 기존 설정·캐시 호환용으로 유지한다. 응답 `provider/source`는 실제 선택된 `CBOE/US_TREASURY/FRED_VIX/FRED_YIELD`와 해당 링크를 표시한다. 보조 경로 사용은 지표 경고에도 명시하며 서로 다른 출처의 시계열을 합치지 않는다.
- [CoinGecko Global](https://docs.coingecko.com/reference/crypto-global): `/api/v3/global`의 USD 값, BTC/ETH 비중, `updated_at`을 사용한다. [키 없는 API 지침](https://docs.coingecko.com/docs/keyless-public-api)은 정기 수집 용도로 적합하지 않다고 안내한다. 따라서 키 없이 시작 시 1회 및 사용자의 수동 요청만 허용하고, 무료 Demo 키가 설정되면 30분 간격 수집한다. 계정 가입·유료 구독은 자동으로 하지 않는다.
- [Coin Metrics Community](https://docs.coinmetrics.io/api): `/v4/timeseries/asset-metrics?assets=btc&metrics=AdrActCnt,TxCnt,CapMVRVCur&frequency=1d&start_time={35일 전}&page_size=100`. 세 지표의 실제 무료 응답을 확인했다. [MVRV 정의](https://github.com/coinmetrics/docs-website/blob/master/asset-metrics/market/capmvrvcur.md), [활성 주소 정의](https://gitbook-docs.coinmetrics.io/network-data/network-data-overview/addresses/active-addresses), [시각 규약](https://gitbook-docs.coinmetrics.io/service-and-support/faqs)을 기준으로 구현했다.

## 시각·품질 정책

- API 응답은 `asOf`, 지표의 `periodStart`·`periodEnd`, 실제 `receivedAt`, 최근 수집 시도 `lastAttemptAt`을 분리한다. 각 지표에 고유 ID, 출처 링크, 수치·단위·계산식·경고가 있다.
- 거시 자료는 관측 날짜를 UTC 날짜 구간으로 표기한다. 실제 거래소 마감 시각이나 원천 공개시각을 뜻하지 않는다. 수신 당시/평가 시각에 끝나지 않은 날짜 구간은 제외한다. CSV의 휴일 빈칸·`.` 및 XML의 null은 누락으로 보존한다.
- Coin Metrics 일별 네트워크 지표는 시작 날짜부터 다음 UTC 00:00까지의 구간으로 처리한다. 수신 당시 아직 끝나지 않았거나 평가 시각 이후 구간은 제외한다.
- CoinGecko 시가총액·점유율은 `updated_at` 시점의 관측, 거래대금은 해당 시점까지의 24시간 구간이다. 날짜·단위가 없는 값을 임의로 채우지 않는다.
- 기준시각 최대 연령: 거시 7일(휴일·발표 지연을 고려한 보수적 초기 기준), 온체인 구간 종료 후 72시간, CoinGecko 1시간. 재수신만으로 오래된 원천값을 신선하게 만들지 않는다.
- 실제 수신의 최대 연령: 거시·온체인 18시간, CoinGecko 1시간. 거시·온체인 수집 주기는 6시간이다. 네트워크 요청별 제한은 20초다. 거시는 보통 최대 2개 요청, 연초 전년도 확인까지 최대 3개 요청을 순차 시도할 수 있다.
- `DISABLED` / `WAITING` / `ERROR` / `STALE` / `INSUFFICIENT_DATA` / `READY`를 구분한다. 수집 실패의 마지막 성공 값은 참고로 보존하지만 해석에서는 제외한다. 오류 본문·헤더·API 키는 반환하지 않는다.
- 도메인별 정상 지표의 비율로 Coverage를 계산한다. 전체는 9개 중 정상 개수의 백분율을 내림한다. 정상 7개는 77%, 정확도·성공 확률이 아니다.
- 일부만 정상이면 `PARTIAL`, 전체 정상은 `READY`, 정상 근거가 없으면 `INSUFFICIENT_DATA`다. 거시 지표 하나만 성공해도 다른 지표의 오류가 그 값을 막지 않는다.
- 값 범위·자산·CSV 헤더·중복 충돌·예상하지 않은 페이지 분할을 검증한다. 잘못된 응답을 정상 자료로 축약하거나 0으로 대체하지 않는다.
- XML은 네임스페이스·자료 제목·필수 항목을 검증하고 DOCTYPE·외부 엔티티·외부 DTD/Schema·XInclude를 차단한다. 누락 금리를 0으로 채우거나 퍼센트 값을 100배 하지 않는다. 금리의 음수는 허용한다.

## API·설정

### 시장 자료가 있어도 근거 목록이 비는 경우

시장 규모·도미넌스의 마지막 성공 값이 DB에 남아 있어도, 관측 종료 또는 실제 수신이 평가 시각보다 1시간 이상 오래되면 정상 근거에서 제외한다. 종합 CRYPTO의 유효 지표가 0개라서 `reasons=[]`가 되는 것은 DB 값 삭제와 다르다. 최근 수집 성공(`SUCCESS`)도 현재 값의 신선함(`READY`)을 보장하지 않는다.

2026-09-09 14:07 KST 읽기 전용 확인에서 마지막 CoinGecko 수신은13:02:50, 관측은13:00:19였다. 네 지표의 원값과 지표별8개 버전은 보존돼 있었고, 최신14:03 정기 판단에서 모두 `STALE`로 제외됐다. 이 상태를 이유로 신선도 제한을 늘리거나 과거 값을 정상 처리하지 않는다.

현재 종합·환경 상세는 ‘시장 자료 상태’에서 마지막 값·상태·관측/수신/시도 시각·원래 경고를 확인할 수 있다. 지연·수집 실패·첫 수집 대기·비활성·입력 미제공을 구별하며, 숫자는 소수 두 자리·천 단위 쉼표로 표시한다. 과거 판단은 당시 저장된 입력만 사용하고 현재 시각으로 재판정하지 않는다.

현재 화면의 수동 갱신 버튼은 해당 근거 옆과 환경 상세 상단에 둔다. 사용자 클릭으로만 기존 인증/CSRF API를 호출하며,202는 요청 접수이지 수집 성공이 아니다. 현재값 갱신과7일·30일 비교 이력 확보를 별개로 설명한다. 키 미설정일 때의 시작/수동 정책·키 설정 시30분 정기 수집·1시간 신선도·15분 수동 제한은 바꾸지 않았다.

| API | 접근 | 기능 |
| --- | --- | --- |
| `GET /api/v1/market/environment` | 로그인 | 세 도메인과 9개 지표의 캐시·해석·품질 조회 |
| `POST /api/v1/market/environment/refresh-market` | 로그인 + CSRF | CoinGecko 수동 갱신 요청, 접수 시 202 |

수동 갱신은 전체 사용자 공통 15분 제한이며 비활성/대기 제한 시 429를 반환한다. 요청자는 임의 URL·종목·키를 지정할 수 없다. 같은 Provider 요청은 직렬화한다. 브라우저의 30초 갱신은 서버 캐시만 읽으며 외부 API 요청을 유발하지 않는다.

환경변수: `ENVIRONMENT_ENABLED`, `ENVIRONMENT_FRED_ENABLED`, `ENVIRONMENT_COINGECKO_ENABLED`, `ENVIRONMENT_COINMETRICS_ENABLED`는 기본 true. 전체 `MARKET_DATA_ENABLED=false`이면 환경 수집도 중단한다. `COINGECKO_DEMO_API_KEY`는 선택이며 서버 환경변수에서만 읽는다. `.env`는 실행 터미널에 별도로 주입해야 하고 파일 자체를 애플리케이션이 자동 로드하지 않는다.

현재 개발 서버에는 2026-09-09 사용자가 제공한 Demo 키를 서버 설정에 적용했다. 기존 키 설정 분기의30분 정기 수집을 활성화한 것이며, 키가 없는 배포의 시작/수동 정책이나 분석 규칙을 변경한 것은 아니다. 비밀값은 문서·발행 기록·브라우저 응답에 기록하지 않는다.

`ENVIRONMENT_FRED_ENABLED`는 호환을 위해 이름을 유지하며 **거시 원천 + FRED 보조 수집 전체**를 제어한다. false이면 Cboe·재무부도 조회하지 않는다. 분류 임계값과 Coverage 산식은 바뀌지 않아 규칙 버전은 `environment-v1.0`을 유지한다.

## 현재 검증 결과와 남은 작업

- 백엔드 총 123개 테스트 통과: 기존 108개 + 직접 거시 수집 15개. 종가/10년물 선택·단위·XML 보안·출처·휴일·월초/연초·형식 오류·빈 응답·오래된/미래 데이터·FRED 전환·양측 실패·인터럽트 검증. 기존 경계값·인증/CSRF·쿨다운·오류 복구 검사도 유지한다.
- 프런트엔드 TypeScript 검사·프로덕션 빌드와 JAR 패키징 통과. PostgreSQL 18.6 계정·Candle DB 유지, Health UP, 기존 파생환경 READY 확인.
- 2026-09-08 22:33 KST 실로그인 API: 시장 4개·온체인 3개 READY, FRED 2개 ERROR, 전체 PARTIAL·Coverage 77%. 실측 숫자는 이후 변경되므로 현재 시장 판단을 고정해 기록하지 않는다.
- 2026-09-08 22:51 KST 직접 수집 적용 후 실로그인 API: **9개 모두 READY·Coverage 100%**. VIX `CBOE` 15.30(9월 7일 관측), 미국 10년물 `US_TREASURY` 4.78%(9월 4일 관측), 실제 수신은 22:49 KST였다. PostgreSQL 18.6·기존 계정 유지, Health UP·파생환경 READY 확인, 검증 세션 로그아웃. 이는 당시 가용성 확인이지 지속 정상 보장이 아니다.
- 화면은 기존 파생 요약 아래 세 개의 작은 환경 요약을 두고, 누르면 계산식·관측/수신시각·경고 팝업을 제공한다. 실제 브라우저 클릭·시각 검증은 별도 수행하지 않았다.
- 사용자 표기는 `READY=데이터 정상`, `Coverage=데이터 확보율`로 정리했다. 상태·확보율 옆 ⓘ는 호버/키보드 초점/클릭/터치 도움말을 제공하며, 분석 정확도·상승 확률·매매 신호가 아니라는 점을 설명한다. 서버 상태 코드와 계산식은 유지한다.
- **8단계 기본 구현 범위는 완료했다.** Google Trends Provider 골격과 ETF/청산 관측 인터페이스 및 `/environment/extensions` 상태 조회를 추가했다. 세 확장은 실제 미수집·판단 미포함이다. 초기 구현 당시 Demo 키30분 일정 등록은 모의 스케줄러로 검증했으며 실제 키 인증/할당량/장기 운용은 미검증이었다. 키 미설정 시 수동 모드는 유지한다. FRED 실연결 성공은 여전히 미확인이므로 원천 장애 시 복구를 보장하지 않는다.
- Demo 키 적용 후속(2026-09-09): 사용자 제공 키를 Demo 인증 헤더로 사용한 `/ping`·`/global` 요청의 HTTP200을 확인했다. 서버 재시작 후 `COINGECKO` 수집이14:37:43 KST `SUCCESS`였으며,14:38:13 KST 공용 판단의 `settings.marketStructureCollection=KEYED_SCHEDULED`, CRYPTO `READY`·확보율100%·근거4개를 확인했다. 키 값은 기록하지 않는다. 기존 분석 규칙·신선도·수집/수동 제한 정책은 변경하지 않았다.
- 위 후속 확인은 인증과 첫 수집 성공까지다.30분 후 두 번째 자동 실행·실제 계정 할당량·장시간 운영은 미검증이며7/30일 비교 이력은 아직 부족하다. 이전14:07 지연 확인 기록과 과거 공용 판단을 새 정상 상태로 덮어쓰지 않는다.
- Snapshot은 DB에서 복원한 뒤 새로 수집하며 수신 시각을 현재로 바꾸지 않는다. 관측 버전과 지금부터의 정정 이력은 저장하지만, 수집 이전 실제 원천 공개/정정 시각은 미확인이다. 현재 내려받은 과거 값은 당시 알려진 값으로 간주할 수 없으며 13단계 백테스트에서 그대로 쓰면 안 된다.
- 종합 Regime 9단계 첫 버전은 별도 구현했으며 [종합 Regime 계산 규칙](composite-regime-rules.md)을 참고한다. Signal 10단계는 미구현이다. 당시 검증은 백엔드 153개·프런트엔드 19개 통과이며, 이후 기록은 [현재 구현 현황](../../00-overview/current-status.md)을 따른다.

## 후속 변화 분석과 관련 문서

이 문서는 현재 실행 규칙을 설명한다. [지표 이력·변화 분석 설계](indicator-dynamics.md)는 전체 목표이며, [첫 버전](history-and-dynamics-v1.md)은 설명 전용으로 구현했다. 기존 임계값을 자동으로 대체하지 않는다.

- [시장 분석 목차](index.md)
- [단계별 계획](../../00-overview/implementation-plan.md)
