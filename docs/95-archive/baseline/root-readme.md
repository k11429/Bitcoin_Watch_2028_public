---
title: 루트 README 정리 전 원문
type: overview
status: archived
owner: project
tags: [archive]
related: [documentation]
updated: 2026-09-09
---

# BTC Watch 2028

무료 공개 데이터를 기반으로 글로벌·국내 암호화폐 시장을 관제하고, 로그인한 사용자의 투자 정보를 안전하게 결합하는 AI 분석 시스템입니다.

1~8단계 기본 범위와 **9단계 종합 BTC Regime 첫 버전**이 구현되어 있습니다. 추세·파생·거시·시장 구조·온체인을 결합하되 방향·위험·가치 구간을 분리하고, 부족·지연 데이터와 상충 근거를 표시합니다. Signal은 아직 미구현입니다. [구현 단계 계획](doc/구현%20단계%20계획.md), [현재 구현 현황](doc/현재%20구현%20현황.md), [추세 상태 계산 규칙](doc/추세%20상태%20계산%20규칙.md), [파생환경 계산 규칙](doc/파생환경%20계산%20규칙.md), [종합 Regime 계산 규칙](doc/종합%20Regime%20계산%20규칙.md)을 참고하세요.

## 프로젝트 구조

8단계 환경 지표 9개와 선택 확장 틀을 구현했습니다. VIX는 Cboe, 미국 10년물은 재무부에서 직접 수집하며 FRED가 보조 경로입니다. Google Trends·ETF·실제 청산은 인터페이스만 준비되어 미수집·판단 미포함입니다. [환경 분석 계산 규칙](doc/환경%20분석%20계산%20규칙.md)에 수집·계산·남은 범위를 기록했습니다.

```text
backend/      Spring Boot 4, Java 21, Maven Wrapper
frontend/     Vue 3, TypeScript, Vite
doc/          요구사항과 구현 단계 계획
compose.yaml  PostgreSQL 18.6 로컬 실행 정의
```

## 빠른 실행 — DB 설치 없이

백엔드는 기본적으로 `local` 프로필을 사용하며 메모리 H2 DB와 Flyway를 실행합니다.

```powershell
cd backend
$env:BOOTSTRAP_ADMIN_USERNAME = 'admin'
$env:BOOTSTRAP_ADMIN_PASSWORD = '로컬에서 사용할 강력한 초기 비밀번호'
.\mvnw.cmd spring-boot:run
```

초기 관리자는 사용자 테이블이 비어 있을 때만 만들어지며 최초 로그인 후 비밀번호 변경이 필요합니다. 초기 비밀번호는 12자 이상이며 영문·숫자·특수문자를 모두 포함해야 합니다. 실제 비밀번호는 소스나 예제 설정 파일에 저장하지 마세요. H2 메모리 DB는 백엔드를 종료하면 초기화됩니다.

다른 터미널에서 프런트엔드를 실행합니다.

```powershell
cd frontend
npm install
npm run dev
```

- Frontend: `http://localhost:5173`
- Backend API: `http://localhost:8080/api/v1/system/status`
- Health: `http://localhost:8080/actuator/health`

## PostgreSQL로 실행

Docker Desktop 또는 로컬 PostgreSQL이 필요합니다. Docker를 사용할 경우 `.env.example`을 `.env`로 복사한 뒤 로컬 전용 비밀번호로 변경합니다.

```powershell
Copy-Item .env.example .env
docker compose up -d postgres
cd backend
$env:SPRING_PROFILES_ACTIVE = 'postgres'
.\mvnw.cmd spring-boot:run
```

애플리케이션은 `DB_URL`, `DB_USERNAME`, `DB_PASSWORD` 환경변수를 사용합니다. 외부 HTTPS 환경에서는 `SESSION_COOKIE_SECURE=true`를 추가하세요. 비밀번호와 API Key를 Git에 추가하지 마세요. 3단계의 Binance·Upbit 공개 시세 수집에는 API Key가 필요하지 않습니다.

주의: Docker Compose의 `.env`와 Java 프로세스의 환경변수는 별개입니다. 위 실행 전에 `.env`의 DB 설정을 실행 터미널 환경변수로 주입해야 합니다. 현재 개발 서버는 `postgres` 프로필을 사용하며, H2 빠른 실행은 일회성 확인용입니다.

로컬 브라우저 실시간 연결은 `.env`의 `MARKET_WEBSOCKET_ALLOWED_ORIGINS=http://127.0.0.1:5173,http://localhost:5173`도 Java 프로세스에 주입해야 합니다. Vite 프록시를 통과하면 서버가 보는 주소(8080)와 브라우저 Origin(5173)이 달라지므로 명시적으로 허용합니다. 미설정 시 동일 출처만 허용하며, 운영에서는 실제 화면의 정확한 Origin만 지정하세요. WebSocket 로그인 인증은 계속 적용됩니다.

## 인증 API

- `GET /api/v1/auth/csrf`: CSRF Token 발급
- `POST /api/v1/auth/login`: Session 로그인
- `GET /api/v1/auth/me`: 현재 사용자
- `POST /api/v1/auth/change-password`: 최초/일반 비밀번호 변경
- `POST /api/v1/auth/logout`: Session 무효화
- `/api/v1/admin/**`: ADMIN 전용 사용자 관리

## 시장 데이터 API

다음 API는 로그인한 사용자만 호출할 수 있습니다.

- `GET /api/v1/market/overview`: 최신 시세와 Provider 상태를 한 번에 조회
- `GET /api/v1/market/tickers`: Binance `BTCUSDT`, Upbit `KRW-BTC` 최신 시세 조회
- `GET /api/v1/market/providers`: 연결 상태, 마지막 수신 시각, 지연·재연결 상태 조회
- `GET /api/v1/market/candles?provider=BINANCE_SPOT&symbol=BTCUSDT&timeframe=1m`: 저장된 OHLCV와 누락 구간 조회
- `GET /api/v1/market/indicators?provider=BINANCE_SPOT&symbol=BTCUSDT&timeframe=1m`: MA·EMA·RSI·MACD·ATR·Bollinger·Volume 지표 조회
- `GET /api/v1/market/structure?provider=BINANCE_SPOT&symbol=BTCUSDT&timeframe=4h`: 확정봉 기반 Zone과 4H·Daily·Weekly 추세 상태 `trendState` 조회 (기존 `regime`은 추세의 호환 매핑)
- `GET /api/v1/market/regime`: 글로벌 BTC 종합 Regime·영역별 기여·상충·입력 출처/시간 조회
- `GET /api/v1/market/environment/extensions`: Google Trends·ETF·청산의 미연결 상태 조회 (로그인 필요)
- `GET /api/v1/market/derivatives`: Binance Futures·Bybit BTCUSDT 무기한 선물의 파생환경, 단위·시각·계산 근거·품질 조회
- `GET /api/v1/market/environment`: 거시·시장·온체인 지표, 품질·독립 Context·계산식·관측/수신시각
- `POST /api/v1/market/environment/refresh-market`: CSRF 보호 CoinGecko 수동 갱신, 사용자 공통 15분 제한(접수 202, 제한/비활성 429)
- `WS /ws/v1/market`: 로그인 Session 기반 브라우저 실시간 시세·Provider 상태 스트림

프런트엔드는 로그인 후 Backend WebSocket으로 시세와 Provider 상태를 실시간 수신하며 단절 시 지수 Backoff로 자동 재연결합니다. 연결 중에는 REST Overview가 예비 경로로 동작합니다. Dashboard에서 Binance·Upbit 시장과 `1m`, `5m`, `15m`, `1h`, `4h`, `1d`, `1w`, `1M`을 선택해 OHLCV Chart, 최대 3개의 선택형 MA20·60·120·200 Overlay, 전체 기술지표, 캔들 누락과 최신 수신 상태를 확인할 수 있습니다. 수집기는 시작 시 REST로 초기값을 확보한 뒤 거래소 WebSocket으로 갱신하고, Candle은 시작 시 최근 데이터를 Backfill한 뒤 15분마다 REST로 누락 가능 구간을 재조정합니다.

| 환경변수 | 기본값 | 설명 |
| --- | --- | --- |
| `MARKET_DATA_ENABLED` | `true` | Binance·Upbit 수집기 활성화 |
| `MARKET_DATA_STALE_AFTER` | `15s` | 오래된 데이터 판정 기준 |
| `MARKET_DATA_HEARTBEAT_INTERVAL` | `30s` | WebSocket Ping 주기 |
| `MARKET_DATA_CONNECT_TIMEOUT` | `10s` | 연결 제한 시간 |
| `MARKET_DATA_INITIAL_RETRY_DELAY` | `1s` | 최초 재연결 대기 시간 |
| `MARKET_DATA_MAX_RETRY_DELAY` | `1m` | 재연결 대기 상한 |
| `CANDLE_DATA_ENABLED` | `true` | Candle Backfill·실시간 갱신 활성화 |
| `CANDLE_BACKFILL_LIMIT` | `250` | 거래소별·타임프레임별 최근 수집 수량(Upbit는 요청당 200개씩 페이지 조회) |
| `CANDLE_RECONCILIATION_INTERVAL` | `15m` | REST 재조정 주기 |
| `DERIVATIVES_ENABLED` | `true` | 파생 공개 API 수집 활성화, `MARKET_DATA_ENABLED`도 켜져 있어야 함 |
| `DERIVATIVES_BINANCE_ENABLED` | `true` | Binance Futures 파생 수집 |
| `DERIVATIVES_BYBIT_ENABLED` | `true` | Bybit 파생 수집 |
| `ENVIRONMENT_ENABLED` | `true` | 환경 분석 수집, `MARKET_DATA_ENABLED`도 필요 |
| `ENVIRONMENT_FRED_ENABLED` | `true` | 거시 전체 수집: Cboe VIX·재무부 미국 10년물 + FRED 보조 (설정명 호환 유지) |
| `ENVIRONMENT_COINGECKO_ENABLED` | `true` | CoinGecko 시장 자료 수집 |
| `ENVIRONMENT_COINMETRICS_ENABLED` | `true` | Coin Metrics Community 온체인 수집 |
| `COINGECKO_DEMO_API_KEY` | 없음 | 선택적 무료 Demo 키, 서버 환경변수로만 설정 |

키가 없는 CoinGecko는 시작 시 1회·사용자 수동 요청만 조회합니다. 무료 Demo 키가 있으면 30분마다 수집합니다. 거시·온체인은 6시간 주기입니다. 화면에서 거시경제·BTC·ETH 도미넌스·온체인 요약을 누르면 실제 사용한 출처·기준 날짜·계산식이 있는 상세 팝업을 열 수 있습니다. Cboe·재무부가 실패하거나 최신 유효 자료가 없으면 FRED로 전환하고 경고를 표시합니다. FRED 자체의 실연결 성공은 아직 미확인입니다. 현재 환경 Snapshot은 메모리 캐시이며 과거 시점 재현용 저장은 아직 없습니다.

파생 데이터는 API 키 없이 60초 간격으로 수집합니다. 화면의 `BTC 파생환경` 요약을 누르면 지표 의미·계산식·거래소별 시각을 팝업으로 확인할 수 있습니다. Funding은 최근 확정 정산치이지 다음 회차 예상치가 아닙니다. 파생 Snapshot은 현재 메모리 캐시만 사용하며, 장기 이력 저장·Long/Short Ratio·종합 Regime 반영은 아직 없습니다.

## 검증

2026-09-08 22:51 KST: 백엔드 123개 테스트, 모멘텀 테스트 4개, 실행 JAR 패키징, 프런트엔드 TypeScript 검사·빌드 통과. PostgreSQL 18.6 실행 서버에서 환경 지표 9/9개 `READY`·Coverage 100%, 파생환경 `READY`, Health `UP` 응답을 확인했습니다. Cboe VIX 15.30(9월 7일), 재무부 10년물 4.78%(9월 4일)는 해당 검증 시점의 관측값입니다. 이번 변경의 브라우저 시각 검증은 별도 수행하지 않았습니다.

최신 검증(2026-09-08 23:29 KST): 백엔드 153개·프런트엔드 19개 테스트와 빌드 통과. 종합 Regime은 횡보·방향 혼재 / 관측 위험 주의 / MVRV 1~3, 5개 영역 READY·확보율 100%로 확인했습니다. PostgreSQL과 계정을 유지했습니다. 초기 규칙의 투자 성능·장기 Snapshot/공개시각 이력·실브라우저 시각 검증은 아직 별도이며 Signal은 미구현입니다.

```powershell
cd backend
.\mvnw.cmd verify

cd ..\frontend
npm run build
```
