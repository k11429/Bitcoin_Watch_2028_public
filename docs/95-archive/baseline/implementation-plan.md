---
title: implementation-plan 문서 재정리 전 원문
type: overview
status: archived
owner: project
tags: [archive]
related: []
updated: 2026-09-09
---

# BTC Watch 2028 구현 단계 계획

- 기준 문서: `BTC 관제 2028 – 무료 V1 AI 대화형 암호화폐 관제 시스템 요구사항.md`
- 작성일: 2026-09-07
- 개정일: 2026-09-08 — 추세 상태와 종합 Regime 분리, 환경 분석을 Signal보다 선행
- 목표: 한 번에 한 단계씩 구현하고, 완료 기준을 통과한 뒤 다음 단계로 이동한다.

## 진행 원칙

1. 각 단계는 코드, 자동 테스트, 실행 문서가 모두 준비되어야 완료로 처리한다.
2. 보안과 데이터 격리, 오류 처리, 관측 가능성은 마지막 단계로 미루지 않고 매 단계에 적용한다.
3. 외부 Provider 장애가 전체 시스템 장애로 번지지 않도록 인터페이스와 상태 모델을 먼저 정의한다.
4. 실시간 분석과 백테스트는 동일한 지표 및 Signal 계산 코드를 사용한다.
5. 시장 데이터는 공용으로 저장하고, 포트폴리오·관심종목·알림·대화는 사용자별로 격리한다.
6. 무료 V1은 실제 주문을 실행하지 않는다.
7. 초기 수직 기능은 BTC와 핵심 타임프레임으로 검증한 후 종목과 데이터 범위를 확장한다.

## 분석 구조와 개정 방향

```text
추세 분석 ──────────────┐
                       ├─ 종합 BTC Regime ─ 종목별 Signal
여러 환경 분석 ────────┘                    ↑
(파생·거시·시장·온체인)              종목별 조건·ALT/BTC 상대강도
```

구현 순서는 **추세 분석 → 여러 환경 분석 → 종합 Regime → Signal**이다.
추세와 환경은 독립적인 분석 축이며, 환경 분석이 추세 점수를 입력받아 중복 계산하는 직렬 구조는 아니다.

- **추세 상태(Trend State):** 가격·MA·고저점 구조·거래량·ATR로 방향과 추세 강도를 설명한다.
- **환경 분석(Context):** 파생시장 쏠림, 거시 위험환경, 시장 점유율·시장 구조, 중장기 온체인 사이클을 각각 설명한다.
- **종합 BTC Regime:** 추세와 환경을 종합하되 방향·위험·중장기 사이클과 상충 근거를 분리해 표시한다.
- **Signal:** 종합 Regime을 시장 환경 조건으로 사용하고, 종목별 조건으로 진입 관심·관망·위험 경고를 평가한다. 실제 주문은 실행하지 않는다.
- 예: `상승 추세 · 위험 증가`와 함께 추세·파생·거시·시장·온체인별 상태를 표시한다. 이 예는 현재 시장 판단이나 확정된 분류 규칙이 아니다.
- 같은 원천 근거를 Regime과 Signal에서 두 번 가산하지 않는다. Regime의 환경 보정/제한 역할과 종목별 점수 기여를 구분하고 근거 ID로 추적한다.
- 서로 다른 분석 주기를 단일 점수에 무조건 합산하지 않는다. 단기 파생시장과 중장기 온체인 근거의 평가 기간을 명시한다.
- 각 근거에 출처·기준시각·실제 공개/수신시각·신선도·가용성을 보존한다. 누락·지연은 중립이 아니며, 필수 근거 부족 시 판단 보류, 선택 근거 부족 시 부분 분석과 Coverage/Confidence 저하를 표시한다.
- 배점·임계값·필수 근거 및 신선도 기준은 구현 단계에서 명시하고 버전 관리한다. 검증 전 규칙 점수나 Confidence를 성공 확률로 표현하지 않는다.

현재 1~7단계는 완료되어 있다. 6단계 추세 보완에 이어 2026-09-08 파생환경 공개 API·계산 엔진·요약/상세 팝업을 구현하고 재검증했다.
화면은 `BTC 추세 상태`와 독립적인 `BTC 파생환경`이다. `trendState`가 새 추세 필드이고 이전 `regime`은 Deprecated 호환 매핑이며 종합 Regime은 미구현이다. 다음은 8단계 거시·시장·온체인 환경 분석이다.

기존 단계 번호와의 대응: 6→6(보완), 10→7, 11→8, 종합 Regime→9(신설), 7→10, 8→11, 9→12, 12~17→13~18.
이 문서의 개정 번호를 앞으로의 실행 순서로 사용하며, 과거 검증 기록은 당시 범위의 기록으로 보존한다. 기간은 추정이며 보완·신설 범위에 따라 재산정한다.

## 상태 표시

- `[ ]` 예정
- `[-]` 진행 중
- `[x]` 완료
- `[!]` 외부 조건 또는 사용자 결정 필요

## 전체 단계

### 1단계 — 프로젝트 기반 (0.5~1일)

상태: `[x] 완료 (2026-09-08)`

구현 범위:

- Spring Boot 4 / Java 21 백엔드
- Vue 3 / TypeScript / Vite 프런트엔드
- PostgreSQL 연결 설정 및 로컬 컨테이너 정의
- Flyway DB 마이그레이션
- 로컬 개발용 H2 프로필
- 공통 API 오류 형식
- Health 및 시스템 상태 API
- 환경변수와 비밀값 분리
- Windows 실행 안내

완료 기준:

- Maven Wrapper로 백엔드 테스트와 패키징 성공
- 프런트엔드 의존성 설치와 프로덕션 빌드 성공
- 로컬 프로필에서 Flyway 마이그레이션 성공
- `/actuator/health`와 `/api/v1/system/status` 응답 확인
- 프런트엔드에서 백엔드 연결 상태 확인
- 저장소에 비밀번호나 API Key가 포함되지 않음

완료 기록:

- 백엔드 테스트 3개와 실행 JAR 패키징 성공
- H2 PostgreSQL 호환 모드에서 Flyway V1 마이그레이션 검증
- 시스템 상태 API, Actuator Health, Vite Proxy 모두 HTTP 200 확인
- 프런트엔드 TypeScript 검사와 프로덕션 빌드 성공
- 로컬 PostgreSQL 18.6 서비스와 5432 포트의 정상 수신 확인
- `bitcoin_watch` 전용 사용자·DB 연결 및 DB 소유권 확인
- PostgreSQL에서 Flyway V1·V2 적용, Hibernate Schema 검증, Health·상태 API·Vite Proxy 확인

### 2단계 — 사용자·권한·로그인 (1~2일)

상태: `[x] 완료 (2026-09-08)`

구현 범위:

- USERS, Role, Status, 감사 로그 기본 스키마
- Spring Security Session 인증과 BCrypt
- Vue 로그인·로그아웃, CSRF Token 연동
- 로그인 실패 횟수 및 임시 잠금
- ADMIN/USER 서버 권한 검사
- Secure, HttpOnly, SameSite Cookie 운영 설정

완료 기준:

- ADMIN과 USER 로그인 성공
- 잘못된 비밀번호·잠금·비활성 계정 거부
- 권한 없는 ADMIN API 접근 거부
- CSRF 없는 상태 변경 요청 거부
- 로그아웃 후 Session 무효화

완료 기록:

- USERS와 감사 로그용 Flyway V2 마이그레이션 및 JPA 모델 구현
- BCrypt 비밀번호 저장, 12자 이상 비밀번호 정책, 로그인 5회 실패 시 15분 잠금 구현
- ADMIN/USER 서버 권한 분리와 관리자 사용자 생성·상태 변경·잠금 해제 API 구현
- Session 로그인·로그아웃, Session ID 교체, 동시 Session 제한, JSON 401/403 응답 구현
- CSRF Token 기반 Vue 로그인 화면과 최초 비밀번호 변경 흐름 구현
- 인증·인가·잠금·비밀번호 변경·Session 폐기를 포함한 백엔드 테스트 10개 통과
- Vite Proxy를 통한 실제 로그인, 사용자 조회, 로그아웃 후 401 응답 확인
- PostgreSQL에서 초기 ADMIN 생성, BCrypt Hash와 감사 로그 저장 확인
- PostgreSQL 기반 로그인·Session 발급·현재 사용자 조회·로그아웃 후 401 응답 확인
- 프런트엔드 TypeScript 검사 및 프로덕션 빌드 성공

### 3단계 — Binance·Upbit 시장 수집 (1~2일)

상태: `[x] 완료 (2026-09-08)`

구현 범위:

- MarketDataProvider 인터페이스
- Binance Spot 및 Upbit REST/WebSocket
- 연결 재시도, Heartbeat, 지수 Backoff
- BTC 글로벌 가격과 원화 가격
- Provider 상태와 마지막 수신 시각

완료 기준:

- 두 거래소 BTC 가격 실시간 수신
- 연결 단절 후 자동 복구
- 오래된 데이터와 정상 데이터를 구분
- Provider 장애가 애플리케이션을 중단시키지 않음

완료 기록:

- 공통 `MarketDataProvider` 경계와 Binance Spot·Upbit 구현체 완성
- REST 초기 시세와 WebSocket 실시간 시세를 동일한 `MarketTicker` 모델로 정규화
- 30초 Ping Heartbeat, 1초~1분 지수 Backoff 자동 재연결, 15초 Stale 판정 구현
- Provider별 장애 격리와 연결·수신·오류 상태 API 구현
- 로그인 사용자용 시장 Overview·Ticker·Provider API와 Vue 실시간 시세 카드 구현
- 실제 Binance `BTCUSDT`, Upbit `KRW-BTC` WebSocket 동시 연결 및 3분 이상 안정 수신 확인
- 백엔드 18개 테스트 통과, 실행 JAR 패키징 및 프런트엔드 프로덕션 빌드 성공

### 4단계 — Candle·기술지표 (1~2일)

상태: `[x] 완료 (2026-09-08)`

구현 범위:

- Candle 스키마와 중복 방지 키
- REST Backfill과 WebSocket 갱신 결합
- 누락 Candle 탐지
- MA20/60/120/200, EMA20/50
- RSI14, MACD, ATR14, Bollinger Band
- Volume 및 Volume MA20

완료 기준:

- 동일 Candle 재수신 시 중복 저장 없음
- 지원 타임프레임 데이터 저장 및 조회
- 알려진 Fixture에 대한 지표 Golden Test 통과
- 실시간·백테스트에서 같은 계산 모듈 사용

완료 기록:

- Flyway V3 `market_candles` 스키마와 `(provider, symbol, timeframe, open_time)` 중복 방지 키 구현
- Binance·Upbit의 `1m`, `5m`, `15m`, `1h`, `4h`, `1d` REST Backfill 및 15분 재조정 구현
- 기존 거래소 WebSocket 연결에 지원 Candle Stream을 결합하고 동일 Candle을 최신 이벤트로 업서트
- 시간 오름차순 Candle 조회, 누락 구간·개수 탐지, 로그인 전용 Candle API 구현
- 저장소와 분리된 순수 Java 지표 엔진으로 MA20/60/120/200, EMA20/50, RSI14, MACD(12/26/9), ATR14, Bollinger(20, 2σ), Volume MA20 구현
- 선형 고정 Fixture Golden Test, 중복 업서트, 누락 탐지, 거래소 Payload, API 인증을 포함한 백엔드 26개 테스트 통과
- PostgreSQL 18.6 Flyway V3 적용, 두 거래소 전 타임프레임 Backfill, WebSocket 갱신, 중복 0건과 실제 로그인 API 조회 확인

### 5단계 — Vue 실시간 대시보드 (2~3일)

상태: `[x] 완료`

구현 범위:

- 반응형 Dashboard 레이아웃
- Watchlist, 가격, 차트, 지표 패널
- Backend WebSocket 연동
- 종목·타임프레임 변경
- 연결 및 데이터 품질 표시
- 주봉·월봉을 포함한 8개 타임프레임과 최대 3개의 선택형 MA Chart Overlay

완료 기준:

- PC와 모바일 폭에서 핵심 정보 사용 가능
- 실시간 가격 갱신과 재연결 동작
- 키보드 접근성과 로딩·오류·빈 상태 제공

완료 결과:

- Binance·Upbit 주봉·월봉 REST Backfill 및 월 단위 Calendar Gap 계산 구현
- PostgreSQL Flyway V4 적용 후 주봉 250/200개, 월봉 110/109개와 누락 0개 확인
- 백엔드 31개 테스트와 프런트엔드 프로덕션 빌드 통과

### 6단계 — 지지·저항 Zone과 추세 상태 보완

상태: `[x] 완료 (2026-09-08 개정 범위 구현·재검증)`

이미 구현된 범위:

- Pivot 확정 시각을 보존하는 Zone 생성과 Touch·거래량·반응·최근성·MA 밀집 기반 점수
- WATCH/APPROACH/TOUCH/BOUNCE/BREAK/CONFIRMED 상태
- 4시간·일·주봉의 MA 기반 분류와 차트 Overlay·요약·근거 팝업
- 당시 백엔드 36개 테스트와 프런트엔드 빌드 통과 기록 (종합 Regime 검증을 의미하지 않음)

보완 완료 범위:

- 기존 BTC Regime을 추세 상태(Trend State)로 구분하고 화면·API·AI Tool 계약의 명칭과 호환/전환 방침 정리
- MA120·MA200·MA 기울기 및 4H/Daily/Weekly 추세에 고점·저점 구조, 거래량, ATR 반영
- 기존 25/45/30 가중치와 MA 배점은 미검증 초기 규칙으로 명시하고 변경 시 버전 관리
- 미완성 봉의 잠정 분석과 확정 봉 분석을 구분하고 Pivot은 확인 가능한 시점 이후에만 사용
- 데이터 부족·지연·봉 누락과 실제 중립 상태 구분, 주기별 근거·기여도·기준시각 표시

완료 기준:

- 동일 Snapshot에서 동일 결과 생성, 미래 봉/Pivot 확정 전 정보 사용 방지 테스트
- MA 외 고저점·거래량·ATR의 기여와 상충 근거를 API·팝업에서 설명 가능
- 미완성 봉, MA 최소 봉 수 부족, 오래된 데이터, 횡보·추세 전환 경계 테스트
- 추세 분류가 종합 시장 국면 또는 상승 확률로 오인되지 않도록 표시

완료 결과:

- `TrendStateEngine` / `trend-v2.0`: MA·확정 고저점 구조·거래량·ATR 기여 분리 및 확정봉 전용 분석
- `trendState` API와 BTC 추세 상태 요약·항목별 계산 근거 팝업, 구 `regime` 응답의 과도기 호환 매핑
- 필수 200개 확정봉, 지연·누락 시 null 점수/판단 보류, 보조 근거 부족 시 부분 근거 및 Coverage 표시
- Zone Pivot 확정 시각을 오른쪽 두 번째 봉의 마감 시각으로 보정하고 미완성 봉/확인 구간 누락 배제
- 업비트 페이지 조회로 기본 250개 확보, 200개 설정에도 최소 201개 요청하여 진행 중인 봉 여유 확보
- 백엔드 63개 테스트 통과, 실행 JAR 패키징 및 프런트엔드 빌드 성공
- PostgreSQL 실로그인 API: 양 거래소 새 규칙 응답, 차트 주기/limit 독립성, 업비트 일·주 확정봉 249개 확인
- 상세 계산식·호환 정책·한계: [추세 상태 계산 규칙](추세%20상태%20계산%20규칙.md)
- 남은 위험: 초기 규칙의 투자 성능 미검증(13~14단계), 변경 후 브라우저 시각 검증은 별도 수행하지 않음

### 7단계 — 파생시장 환경 분석 Funding·OI (1~2일)

상태: `[x] 완료 (2026-09-08, Funding·OI 핵심 범위)`

구현 범위:

- Binance Futures와 Bybit Provider
- Funding Rate, Open Interest, 가능한 Long/Short Ratio
- Price/OI/Funding 조합 해석
- Provider별 시간과 단위 정규화
- 추세 점수와 독립적인 파생환경 결과: 쏠림·과열·레버리지 축소 근거, 평가 기간, 출처, 기준/수신시각, 신선도
- 가용 API·무료 범위·역사 데이터 범위를 구현 전에 확인하고 불가 지표는 지원하지 않음으로 표시

완료 기준:

- 공급자 간 Symbol·단위가 표준 모델로 변환됨
- 과열 및 Deleveraging 사례 Fixture 테스트
- 한 Provider 장애 시 부분 분석 유지, 필수 근거 부족 시 판단 보류
- 종합 Regime에서 소비할 표준 Context 계약과 결정적 Fixture 테스트

완료 결과:

- Binance Futures·Bybit BTCUSDT 선형 무기한 공개 API, 60초 수집과 Provider별 장애 격리
- 확정 Funding 비율·실측 정산 간격·8시간 환산, BTC 단측 OI와 동일 시각의 1시간 가격/OI 변화
- `derivatives-v1.0` 독립 Context, 쏠림 가능성·포지션 축소·상충 상태와 근거 ID
- 누락·지연·오류는 중립으로 채우지 않으며, 정상 거래소만 부분 분석에 사용
- 압축형 파생환경 요약과 계산식·단위·출처 시각·경고 상세 팝업
- 백엔드 86개 테스트, 프런트엔드 빌드·JAR 패키징 통과; PostgreSQL 서버 실로그인 API에서 두 Provider `READY`, Coverage 100% 확인
- 상세 정책과 공식 API 출처: [파생환경 계산 규칙](파생환경%20계산%20규칙.md)
- 범위 제한: 선택 Long/Short Ratio는 미수집으로 명시. 현재 Snapshot은 메모리 캐시이며 장기 이력 저장은 후속 작업. 종합 Regime 반영은 9단계, 투자 성능 검증은 13~14단계. 브라우저 시각 검증은 별도 수행하지 않음.

### 8단계 — Macro·Crypto Context·On-chain (2~3일)

상태: `[x] 기본 구현 범위 완료` (선택 키의 실운용·미연결 확장의 실제 수집은 후속)

구현 범위:

- Cboe VIX·미국 재무부 10년물 금리 직접 수집, FRED 보조 경로
- CoinGecko 시가총액·BTC/ETH Dominance·거래량
- Coin Metrics Community 가용 지표
- 선택적 Google Trends Provider 골격
- ETF/Liquidation 확장 인터페이스
- 거시환경·시장 점유율/구조·온체인 사이클을 독립 Context로 제공
- 각 지표의 실제 무료 가용성·업데이트 주기·과거 공개시각·수정 데이터 정책 확인
- 온체인 지표가 제공되지 않으면 추정값을 실제 관측값으로 대체하지 않음

완료 기준:

- 서로 다른 갱신주기의 데이터 기준시각 표시
- Optional Provider 미사용 시 부분 환경 분석 유지 및 Coverage/Confidence 저하 표시
- On-chain을 단기 진입 신호와 분리
- 신선도 기준을 영역별로 적용하고 누락·상충·오래된 데이터 Fixture 검증

진행 기록 (2026-09-08):

- `environment-v1.0` 거시·시장·온체인 9개 지표, 로그인 API, 신선도·부분 분석·근거 팝업 구현
- 초기 FRED 시간 초과(7개 READY) 후 Cboe·재무부 직접 수집으로 전환: 22:51 KST 9개 모두 READY·Coverage 100%, 실제 출처·기준 날짜 표시
- 원천 실패·오래된/잘못된 자료는 FRED 보조 전환, 연초 전년도 조회·XML 보안·미래 구간 제외 검증. FRED 실연결 성공은 미확인
- 키 없는 CoinGecko는 최초/수동 조회만 허용, Demo 키가 있으면 30분 정기 수집; 수동 조회 CSRF·공통 15분 제한
- 백엔드 123개 테스트·모멘텀 테스트 4개·프런트엔드 빌드·JAR 패키징 및 PostgreSQL 실행 확인
- Google Trends 골격·ETF/청산 관측 인터페이스와 로그인 전용 확장 상태 API 완료. 미연결 항목은 NOT_INTEGRATED로 표시하며 관측값을 만들지 않음
- Demo 키가 있을 때 30분 일정 등록·중복 시작 방지·종료 테스트 완료. 실제 Demo 키 인증·할당량·장기 운용은 키 미설정으로 미검증이며 선택 후속 항목
- 원천 공개시각·수정 이력·장기 Snapshot 보존은 미구현. 최신 데이터로 과거 가용성을 주장하지 않음
- 규칙·공식 출처·한계: [환경 분석 계산 규칙](환경%20분석%20계산%20규칙.md)

### 9단계 — 종합 BTC Regime (기간 산정 예정)

상태: `[-] 첫 버전 구현·실서버 검증 완료, 지속 운용/이력 보존 보완 예정`

선행조건: 6단계 추세 상태와 7~8단계 환경 Context 계약 및 데이터 품질 정책.

구현 범위:

- 추세·파생·거시·Crypto Market·온체인 결과를 종합하는 별도 엔진
- 방향(상승/횡보/하락)과 위험 수준을 분리하고 중장기 사이클을 보조 축으로 표시
- 단일 BULL/BEAR 라벨로 상충 근거를 숨기지 않고 요약·영역별 상태·기여·경고 제공
- 초기 결합 규칙과 위험 보정/판단 보류 조건, 필수/선택 영역, Coverage/Confidence 정의 및 버전 관리
- 기준 Snapshot과 각 근거의 평가 기간·출처·공개/수신시각·신선도 보존
- 압축형 종합 요약과 근거 상세 팝업; 추세 상태와 종합 Regime을 명확히 구분
- 이후 Signal/AI/Backtest에서 동일 결과 계약을 재사용

완료 기준:

- 상승 추세와 파생 과열, 거시 위험과 온체인 중립 등 상충 시나리오 설명 가능
- 선택 Provider 장애 시 부분 분석임을 표시하고 필수 근거 부족 시 종합 판단 보류
- 같은 Snapshot·규칙 버전에서 동일 결과, 당시 공개되지 않은 환경 데이터 사용 금지
- 결합 규칙·영역별 근거·Coverage/Confidence가 API와 UI에서 일치
- 점수/Confidence가 상승 또는 수익 확률로 표시되지 않음

진행 기록 (2026-09-08):

- `composite-regime-v1.0`, `/api/v1/market/regime`, 한 줄 종합 요약·상충/영역별 기여/출처 팝업 구현
- 글로벌 Binance BTCUSDT 기준. 방향은 기존 추세, 위험은 파생·거시 경고 최대 수준, 시장 구조는 관측 설명, 온체인은 가치 구간 참고로 역할 분리
- 단일 평가 시각, 입력 Context/규칙/관측·수신시각 보존, 동일 입력 식별자와 결과 재현. 실제 공개시각·수정 이력이 없어 과거시점 재현 가능으로 표시하지 않음
- 23:29 KST PostgreSQL 실로그인: 횡보·방향 혼재 / 관측 위험 주의 / MVRV 1~3, 5개 영역 READY·확보율 100%. 금리 4.78%가 위험 주의 근거
- 백엔드 153개·프런트엔드 19개 테스트, 빌드·JAR 패키징·Health UP 확인
- 남은 범위: 지속 운용, 브라우저 실제 상호작용 검증, 장기 Snapshot 저장·원천 공개/수정 이력(백테스트 연결 전 필수). 성능 검증 전 초기 규칙이며 Signal은 아직 미구현
- 규칙: [종합 Regime 계산 규칙](종합%20Regime%20계산%20규칙.md)

### 10단계 — Regime 기반 Signal Engine 0~100 (2~4일, 개정 범위 재산정)

상태: `[ ] 예정`

선행조건: 9단계 종합 Regime과 시장 데이터 품질 계약.

구현 범위:

- 종합 Regime을 시장 환경 조건으로 적용하고 종목별 기술적 조건·Zone·ALT/BTC 상대강도를 평가
- 진입 관심·관망·위험 경고와 0~100 점수, 개별 근거 Breakdown
- Regime은 환경 보정/허용·제한 조건으로 사용하며 동일 원천 데이터를 별도 영역 점수로 다시 가산하지 않음
- 환경 판단과 종목별 근거를 구분하는 근거 ID·기여 경로 및 규칙 버전
- Optional 근거 누락 시 허용된 부분 점수만 정규화하고 Coverage/Confidence 저하 표시
- 필수 데이터 또는 종합 Regime 판단 부족 시 Signal 생성 보류
- 개인 포트폴리오·Risk Profile을 사용하는 별도 개인화 확장 경계 (11단계)

완료 기준:

- 점수 범위·정규화·근거 중복 가산 방지 불변식 테스트
- 동일 Snapshot·규칙 버전에서 동일 Signal 생성
- 종합 Regime의 위험 변화가 Signal 보정/제한에 반영되는 테스트
- Signal Score와 Confidence를 성공 확률로 표현하지 않음

### 11단계 — Portfolio·Watchlist·Trade Plan (1~2일)

상태: `[ ] 예정`

구현 범위:

- 사용자별 Watchlist
- Portfolio Position과 Transaction
- 보유수량·평단·평가손익·실현손익
- Investment Setting과 Risk Profile
- Trade Plan 상태 전이
- 모든 일반 API를 `/api/me/**` 방식으로 제공

완료 기준:

- 두 사용자 간 데이터 노출 방지 통합 테스트
- 거래 추가·수정·삭제 후 계산 결과 일치
- 다른 사용자의 ID를 이용한 조회·수정 거부

### 12단계 — AI Analyst와 Tool Calling (2~4일)

상태: `[ ] 예정`

구현 범위:

- 실제 서버 데이터를 읽는 Tool API (추세 상태·환경 Context·종합 Regime·Signal을 구분)
- `getMyPortfolio` 등 Current User 기반 개인 Tool
- Tool 입력·출력 스키마 검증
- AI 대화 이력과 허용된 UI 제어 명령
- 투자 조언 한계 및 데이터 시각 표시

완료 기준:

- 기억에 의존한 현재 시세 응답 금지
- LLM이 임의 userId를 지정할 수 없음
- Tool 호출 감사 가능성과 민감정보 로그 마스킹
- Provider 장애·오래된 데이터가 답변에 표시됨

### 13단계 — 2022~2026 Backtest Engine (3~5일)

상태: `[ ] 예정`

구현 범위:

- 역사 Candle 적재 및 버전 관리
- 수수료·슬리피지·체결 규칙
- 추세·환경·종합 Regime·Signal의 시점별 재생과 거래 시뮬레이션
- 환경 데이터의 실제 공개시각/수신시각과 수정 이력 관리; 당시 가용하지 않은 지표는 제외
- 역사 환경 데이터가 없는 구간은 전체 모델과 구분한 제한 분석으로 표시
- Win Rate, Profit Factor, Expectancy, MDD, CAGR, Sharpe
- Buy & Hold 기준 비교

완료 기준:

- Look-Ahead Bias 방지 테스트
- 동일 데이터·설정에서 결과 재현
- 데이터 누락·상장 전 기간 처리
- 결과에 데이터/전략 버전 저장

### 14단계 — Walk-forward와 Historical Probability (2~4일)

상태: `[ ] 예정`

구현 범위:

- 연도별 확장 학습·다음 연도 검증
- 유사 조건 정의와 표본 수
- Signal Score와 Historical Probability 분리
- 신뢰구간과 최소 표본 수 정책

완료 기준:

- 2022→2023부터 2022~2025→2026까지 분리 검증
- 표본 부족 시 확률 대신 불충분 상태 표시
- 파라미터 선택과 평가 구간 격리

### 15단계 — Alert와 FCM Push (1~2일)

상태: `[ ] 예정`

구현 범위:

- 가격·Zone·MA·Signal Alert
- 중복 억제, Cooldown, 재무장 정책
- 사용자별 Device와 FCM Token
- Push 발송 결과와 재시도

완료 기준:

- 조건에 맞는 사용자 기기에만 발송
- 동일 이벤트 중복 Push 방지
- 만료 Token 비활성화와 민감정보 마스킹

### 16단계 — Android WebView APK (1~2일)

상태: `[ ] 예정`

구현 범위:

- Java Native Shell과 WebView
- Session Cookie 로그인 유지
- FCM Notification과 Deep Link
- 외부 링크·파일 접근·WebView 보안 설정

완료 기준:

- 로그인·재실행·만료·로그아웃 시나리오 통과
- Push 선택 시 올바른 화면 이동
- Debug/Release APK 빌드 성공

### 17단계 — 2028 Halving 모듈 (0.5~1일)

상태: `[ ] 예정`

구현 범위:

- 현재 Block Height와 평균 Block Time
- 남은 Block, 예상일, D-Day
- 데이터 Source 상태와 마지막 갱신 시각
- 장기 Context 전용 표시

완료 기준:

- 여러 Source 또는 Fallback 정책
- 예상일 계산 경계값 테스트
- 단독 매수 Signal로 사용되지 않음

### 18단계 — 통합·보안·출시 준비 (4~7일)

상태: `[ ] 예정`

구현 범위:

- End-to-End 핵심 사용자 흐름
- 장시간 WebSocket 및 Scheduler 안정성
- Provider 장애·복구·데이터 지연 시험
- 인증·인가·CSRF·IDOR·Session 보안 점검
- 로그·Secret·개인 금융정보 점검
- DB 백업·복구와 마이그레이션 리허설
- 성능 기준과 운영 Runbook

완료 기준:

- 중요도 High 이상의 미해결 결함 없음
- 백업에서 복구 성공
- 외부 접속 HTTPS 환경 검증
- Windows 재부팅 후 서비스 복구 절차 확인
- V1 릴리스 체크리스트 승인

## 단계별 종료 보고 형식

각 단계가 끝날 때 다음 내용을 남긴다.

```text
단계:
완료 기능:
자동 테스트:
수동 확인:
남은 위험:
다음 단계 선행조건:
```
