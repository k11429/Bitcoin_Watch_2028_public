---
title: current-status 문서 재정리 전 원문
type: overview
status: archived
owner: project
tags: [archive]
related: []
updated: 2026-09-09
---

# BTC Watch 2028 현재 구현 현황

- 기준일: 2026-09-09
- 구현 범위: 1~8단계 기본 범위 완료, 9단계 종합 Regime 첫 버전·API·팝업·실서버 검증
- 다음 작업: 종합 Regime 운용/이력 보존 보완 및 10단계 Signal 설계
- 이후 순서: 종합 Regime → Signal → 개인 포트폴리오
- 관련 문서: [요구사항](BTC%20관제%202028%20–%20무료%20V1%20AI%20대화형%20암호화폐%20관제%20시스템%20요구사항.md), [구현 단계 계획](구현%20단계%20계획.md)

## 1. 현재 상태 요약

- 종합 Regime 판단 근거의 시장 구조 수치(BTC·ETH 도미넌스, 전체 시가총액, 전체 24시간 거래대금)는 소수점 두 자리와 천 단위 쉼표로 표시한다. 표시 문자열만 변경하며 원본 입력·계산 값과 다른 지표의 정밀도는 유지한다.

- 종합 Regime 창의 VIX 도움말은 `영역별 역할과 기여 → 거시경제` 요약의 첫 VIX 한 곳에만 유지한다. 반복되는 근거·결합 규칙·입력 목록의 VIX는 원문을 보존한 일반 글씨로 표시한다. 다른 지표 도움말과 별도 환경 분석 화면은 변경하지 않는다.

- 종합 Regime 상단의 `가격 방향` 제목은 중복 도움말을 제거하고 일반 글씨로 표시한다. 아래 `횡보·방향 혼재` 등 현재 상태의 상세 도움말과 본문 용어 도움말은 유지한다.

- 종합 Regime 창의 Funding·OI/Funding/OI/미결제약정, VIX, MVRV, 가격 방향 및 추세 상태에 용어별 마우스 오버 도움말을 연결했다. 상단 축, 영역별 근거, 상충 근거, 결합 규칙, 입력 목록·주의사항에서 같은 용어 설명을 재사용한다. 원문과 숫자는 보존하고 용어 글씨만 초점/호버/클릭 대상이며 HTML 삽입은 사용하지 않는다. VIX·MVRV 현재 값은 같은 Regime 입력 중 사용 가능한 자료만 설명하고, 가격 방향은 4시간·일·주 확정봉 기준과 40~60 미만 혼재 구간, Funding·OI는 확정 정산·BTC 수량 변화·해석 한계를 설명한다. 본문 12px/5문단 유지. 프론트엔드 빌드 및 31개 테스트 통과, 이번 변경의 실브라우저 시각 검증은 별도 수행하지 않았다. Funding 정의는 [Bybit 공식 설명](https://www.bybit.com/en/help-center/article/Funding-fee-calculation), 앱 환산식·구분 기준은 현행 DerivativesEngine/TrendStateEngine을 확인했다.

- 종합 Regime 상세창의 `중장기 가치 참고` 구간 문구에도 MVRV 설명 팝업을 연결했다. 마우스 오버·키보드 초점·클릭으로 기존 12px/5문단 도움말을 읽을 수 있다. 현재 값은 별도 조회가 아닌 같은 Regime 응답의 입력 스냅샷을 사용하며, 판단 보류·누락·중복 입력은 현재 값 해석을 보류한다. 프론트엔드 빌드·26개 테스트 통과, 이번 변경의 실브라우저 시각 검증은 별도 수행하지 않았다.

| 영역 | 상태 | 내용 |
| --- | --- | --- |
| 백엔드 골격 | 완료 | Spring Boot 4.1.1, Java 21, Maven Wrapper |
| 프런트엔드 골격 | 완료 | Vue 3, TypeScript, Vite |
| DB 마이그레이션 | 완료 | Flyway V1~V4, H2 PostgreSQL 호환 모드 검증 |
| PostgreSQL 설치 확인 | 완료 | PostgreSQL 18.6 서비스 실행 및 5432 포트 응답 확인 |
| PostgreSQL 실DB 검증 | 완료 | 전용 사용자·DB·소유권, Flyway V1~V4, Health와 API 확인 |
| 인증·인가 | 완료 | Session, BCrypt, CSRF, ADMIN/USER 권한 |
| 로그인 UI | 완료 | 로그인, 현재 사용자 조회, 초기 비밀번호 변경, 로그아웃 |
| PostgreSQL 인증 검증 | 완료 | 초기 ADMIN, BCrypt, 감사 로그, Session 로그인·로그아웃 확인 |
| 시장 데이터 수집 | 완료 | Binance `BTCUSDT`, Upbit `KRW-BTC` REST·WebSocket |
| 연결 복구·신선도 | 완료 | Heartbeat, 지수 Backoff, Stale 판정, Provider 장애 격리 |
| 실시간 Dashboard | 완료 | Watchlist, Canvas Candle Chart, 전체 지표, 연결·데이터 품질, 반응형 UI |
| 브라우저 WebSocket | 완료 | Session 인증, 1초 Snapshot, 지수 Backoff 재연결, REST Fallback |
| Candle 저장 | 완료 | 8개 타임프레임 Backfill·WebSocket 업서트·중복 방지·누락 탐지 |
| 기술지표 | 완료 | MA·EMA·RSI·MACD·ATR·Bollinger·Volume 순수 Java 계산 엔진 |
| 지지·저항 Zone | 완료 | 확정봉 기반 Pivot Zone, 6개 상태, 100점 점수; 오른쪽 두 봉 마감 시점 확정 |
| 추세 상태 | 완료 | 4H·Daily·Weekly MA·고저점·거래량·ATR, 기여/품질/시각, 판단 보류 정책 |
| 파생환경 | 완료 | Binance Futures·Bybit 확정 Funding·OI·가격 변화, 독립 Context와 근거 팝업 |
| 거시·시장·온체인 환경 | 기본 범위 완료 | 9개 지표·선택 확장 틀 완료. 확장 실제 수집/Demo 키 실운용은 미검증 |
| 종합 BTC Regime | 첫 버전 구현 | 방향·위험·가치 축 분리, 상충·시점·출처 팝업 및 실서버 확인. 장기 이력은 미구현 |
| Signal | 미구현 | 종합 Regime 기반 종목별 판단, 10단계 예정 |
| 자동 검증 | 완료 | 백엔드 153개·프런트엔드 19개 테스트, 실행 JAR 및 프런트엔드 프로덕션 빌드 |

### 2026-09-08 추세 상태 보완 결과

- 새 `TrendStateEngine`과 `/api/v1/market/structure`의 `trendState` 필드를 사용한다. 기존 `regime` 필드는 새 결과를 매핑하는 Deprecated 호환 필드이며, 옛 `MarketRegimeEngine`은 실제 요청에서 사용하지 않는다.
- `trend-v2.0`: 50점 + MA 항목(최대 ±30) + 확정 고저점 구조(±10) + 거래량(최대 ±5), ATR 급증 시 중립 쪽으로 최대 5점 조정. 4H/일/주에 25/45/30 가중치를 적용한다. 자세한 규칙은 [추세 상태 계산 규칙](추세%20상태%20계산%20규칙.md)을 참고한다.
- 미완성 봉은 제외하고 확정봉 수·제외 개수·사용 데이터 시각을 표시한다. 필수 데이터 부족/지연/누락은 중립이 아니라 null 점수의 판단 보류다.
- 화면의 BTC Regime을 BTC 추세 상태로 구분하고 주기별 기여·측정값·계산식·경고를 팝업으로 제공한다. 변경 후 브라우저 시각 검증은 별도 수행하지 않았다.
- 업비트가 한 번에 200개만 반환하는 제한을 페이지 조회로 처리하여 일봉·주봉도 기본 250개를 수집한다. 실제 종가 확정봉 249개로 추세가 계산됨을 확인했다. 상장 이후 월봉 부족은 그대로 표시한다.
- 백엔드 63개 테스트와 프런트엔드 빌드, PostgreSQL 18.6 Health 및 로그인 세션 API 검증을 통과했다. 두 시장의 새 규칙 응답과 차트 주기/limit에 독립적인 점수를 확인하고 검증용 세션은 로그아웃했다.
- 6단계는 개정 범위 보완 후 완료로 갱신했다. 추세 배점의 투자 성능은 미검증이며 환경 분석·종합 Regime·Signal은 아직 미구현이다.
- `test2.png`에서 발견된 추세 팝업 한글 겹침은 제목 전용 스타일과 세로 단일열 근거 목록으로 수정했다. 글씨 크기를 유지하고 점수 열을 분리했으며 프런트엔드 빌드·스타일 범위·수정본 제공을 확인했다.

### 2026-09-08 파생환경 구현 결과

- `/api/v1/market/derivatives`: 로그인 전용 `derivatives-v1.0` Context. Binance Futures·Bybit의 BTCUSDT 선형 무기한 선물만 대상이며 현물 차트 선택과 독립적이다.
- API 키 없이 최근 확정 Funding 2건·5분 OI 15건·가격 봉 20건을 60초마다 수집한다. 거래소별 오류를 격리하고 마지막 성공 값은 참고용으로만 보존한다.
- Funding 비율을 퍼센트로 변환하고 직전 정산 간격으로 8시간 환산한다. Bybit 단측 OI 우선, 양측만 있으면 2로 나누며 BTC 수량 변화를 평가한다. 가격은 OI와 같은 시각의 봉 시가를 사용한다.
- 추세 점수에 합산하지 않고 쏠림 가능성·가격/OI 동반 변화·포지션 축소를 설명한다. 임계값은 검증 전 초기 규칙이며 청산 여부나 수익 확률을 확정하지 않는다.
- 두 Provider의 정상 비율을 Coverage 0/50/100%로 표시한다. 이것은 정확도나 상승 확률이 아니다. 누락·지연·장애 시 판단을 보류하거나 부분 분석한다.
- 화면에는 한 줄 요약을 추가하고 거래소별 수치·단위·시각·계산식은 팝업으로 제공한다. 한글 줄바꿈과 값 열을 분리했으며 브라우저 시각 검증은 별도 수행하지 않았다.
- 총 86개 테스트 통과(기존 63 + 신규 23), 프런트엔드 빌드·실행 JAR 패키징 성공. 21:35 KST PostgreSQL 서버 실로그인 조회에서 두 Provider `READY`, Coverage 100%, 기존 `trend-v2.0` 및 Health `UP` 확인. 검증 세션은 로그아웃했다.
- Long/Short Ratio는 미수집, 파생 Snapshot은 메모리 캐시다. 계정·Candle은 기존 PostgreSQL을 유지한다. 재시작 시 계정은 보존되지만 로그인 Session과 파생 캐시는 새로 생성된다.
- 규칙·가용 API·한계는 [파생환경 계산 규칙](파생환경%20계산%20규칙.md)을 참고한다. 다음 단계는 거시·시장·온체인이며 종합 Regime과 Signal은 아직 미구현이다.

### 모멘텀 요약 상세 설명 팝업

- 기술지표의 상승/하락 모멘텀·RSI 과열/과매도 표시를 클릭 가능한 설명 버튼으로 변경했다. 기존 요약 위치를 유지해 화면 높이를 늘리지 않았다.
- 선택한 시장·시간봉, 표시 조건, 현재 MACD·신호선·히스토그램·RSI 값, 응답/봉 시작 시각을 제공한다. 월봉은 12개월·26개월 EMA와 9개월 신호선으로 풀어 설명한다.
- RSI 70/30 우선 조건과 MACD 히스토그램 부호 판정을 하나의 함수에서 생성해 버튼과 설명이 일치한다. MACD 누락은 중립이 아닌 데이터 부족으로 수정했다.
- 진행 중 봉의 잠정값, 약세 강화/회복을 구분하지 않는 현재 규칙의 한계, 종합 Regime·매매 신호와의 차이를 표시한다. 갱신 실패 시 마지막 성공 값임을 경고한다.
- 네이티브 모달 대화상자의 키보드 포커스 제한과 복귀, 닫기 버튼·ESC·배경 클릭 닫기를 적용했다. Sites의 기존 화면 유지 지침에 맞춰 Vue 구조와 기존 글꼴을 유지했다.
- 검증: Node 24에서 `node --test tests/momentum.test.mjs` 4개 통과, `npm run build` TypeScript 검사·프로덕션 빌드 성공. 브라우저 클릭·시각 검증은 별도 수행하지 않았다. 백엔드·DB 변경 없음.

### 상단 헤더·시세 영역 높이 압축

- 로그인 후 화면에만 상단 바깥 여백 20→8px, 헤더 최소 높이 60→44px와 로그아웃 버튼의 상하 여백 축소를 적용했다. 로그인/비밀번호 화면의 헤더 배치는 유지한다.
- 시세 영역 상하 여백 20/20→8/10px, 시장명·가격 사이 10→2px, 차트 영역 시작 간격 16→10px로 조정했다. 기존 가격·본문 글꼴 크기는 유지한다.
- 보조 정보의 별도 줄 전환 기준을 1280→1050px로 조정했다. 좁은 화면에서도 거래대금·최근 수신·수신 방식은 압축된 세 열로 보존하고, 최협소 화면은 줄바꿈을 허용한다.
- 검증: TypeScript 검사·프런트엔드 프로덕션 빌드 성공. 브라우저 시각 검증 및 실제 높이 측정은 별도 수행하지 않았다. Sites 지침에 맞춰 기존 화면 구조와 로컬 실행을 유지했으며 백엔드·DB 변경은 없다.

### 8단계 환경 분석 진행 결과

- `environment-v1.0`: 거시(VIX·미국 10년물), 시장(BTC/ETH 점유율·시가총액·거래대금), 온체인(MVRV·활성 주소·거래 건수)의 독립 Context와 상세 팝업을 추가했다.
- 최초 22:33 KST 조회에서는 FRED 시간 초과로 7개 READY·Coverage 77%였다. Cboe·재무부 직접 수집 적용 후 **2026-09-08 22:51 KST PostgreSQL 실로그인 조회에서 9개 모두 READY·Coverage 100%**를 확인했다.
- VIX 종가는 Cboe 15.30(9월 7일), 미국 명목 국채 10년 고정만기 수익률은 재무부 BC_10YEAR 4.78%(9월 4일)였다. 실시간 값이나 연준 기준금리가 아니며 검증 시점의 관측값이다.
- 원천 실패·형식 오류·최신 완료 자료 부족 시 FRED로 전환한다. 실제 출처·링크·보조 사용 경고를 팝업에 표시한다. 연초 휴일에는 전년도 재무부 자료를 확인하고, XML 외부 엔티티 등을 차단한다. FRED 전환은 모의 응답으로 검증했으며 실제 FRED 연결 성공은 아직 미확인이다.
- CoinGecko 키 없는 정기 수집을 피하고 시작 시 1회 및 CSRF 보호 수동 조회(공통 15분 제한)를 구현했다. 무료 Demo 키가 있으면 30분 정기 수집한다. 키는 현재 미설정이다.
- 거시·온체인은 6시간 간격, 브라우저는 30초마다 서버 캐시만 조회한다. 지표별 기준시각·수신시각·신선도·계산식·초기 분류 한계를 제공한다. 기존 `ENVIRONMENT_FRED_ENABLED`는 Cboe·재무부와 FRED 보조를 포함한 거시 전체 수집 스위치다.
- 백엔드 123개 테스트, 모멘텀 테스트 4개, 프런트엔드 빌드, JAR 패키징, PostgreSQL 18.6 Health UP과 파생환경 READY를 확인했다. 기존 계정·DB를 유지한 채 서버 재시작 후 로그인 API로 검증하고 검증 세션은 로그아웃했다. 브라우저 시각 검증은 별도 수행하지 않았다.
- 후속 보완으로 Google Trends 골격·ETF/청산 인터페이스·미연결 상태 API와 Demo 키 30분 일정 등록 테스트를 완료했다. 실제 키의 인증·장기 운용은 미검증이다. 장기 Snapshot 저장·원천 공개/수정 이력은 여전히 후속 범위다.
- 자세한 가용성·규칙·한계: [환경 분석 계산 규칙](환경%20분석%20계산%20규칙.md). 8단계 기본 구현은 완료하고 종합 Regime 첫 버전으로 연결했다.

### 데이터 상태·확보율 도움말

- 사용자 요청으로 `시장 점유율` 요약/팝업 이름을 `BTC·ETH 도미넌스`, 개별 지표를 `BTC 도미넌스`/`ETH 도미넌스`로 통일했다. API 지표 ID·계산식·단위는 유지하고, 전체 시가총액·거래대금은 별도 지표 이름을 유지한다.
- 추세·환경 화면의 `근거 충족`을 `데이터 정상`, `근거 충족률`을 `데이터 확보율`로 바꿨다. 상태와 비율 옆 ⓘ에 마우스를 올리거나 키보드로 초점을 두면 설명을 표시하고, 클릭/터치하면 열어둘 수 있다. 다시 클릭·바깥 클릭·ESC·초점 이동 시 닫힌다.
- 정상은 분석에 사용할 데이터가 있다는 뜻이며 상승 전망·매매 조건 충족이 아님을 설명한다. 환경의 지표 개수 비율과 추세의 계산 가능한 배점 비중을 구분한다. 부족·오류·지연·수집 꺼짐도 상태별로 설명한다.
- 공통 `HelpHint`는 native Popover 최상위 레이어를 사용하고 화면 경계에 맞춰 위치를 조정한다. 도움말 버튼을 상세 팝업 버튼 안에 중첩하지 않았다. Sites 지침에 따라 기존 Vue·글꼴·로컬 실행을 유지했고 서버·DB·계산 규칙은 변경하지 않았다.
- 검증: 프런트엔드 TypeScript·프로덕션 빌드 통과, 설명/위치 계산 신규 5개와 기존 모멘텀 4개 테스트 통과. 실제 브라우저 호버·터치·시각 검증은 별도 수행하지 않았다.

### 가까운 지지·저항 Zone 도움말

- 후속 요청으로 저항 카드의 마우스 도움말 범위를 `가까운 저항 Zone ⓘ` 글씨로 제한했다. 가격·거리·빈 여백에서는 열리지 않으며, 글씨를 벗어나면 닫힘 대기 후 닫힌다(설명 영역으로 이동하면 읽기 유지). 키보드 초점 도움말과 카드 클릭의 상세 팝업은 유지했다. 지지 카드의 기존 동작은 변경하지 않았다.
- 저항 Zone 도움말의 세로 길이를 줄이도록 해당 팝업만 글씨를 한 단계 더 축소했다(본문 14→13px, 제목 15→14px, 소제목 13→12px; 기본 16px 기준). 저항 색상 범례의 동일 도움말에도 적용하며 문단·내용·호버 범위와 다른 도움말 글씨는 유지한다. 작은 화면에서는 내용 접근을 위해 스크롤을 허용한다.
- 추가 요청으로 저항 도움말 본문을 12px, 제목을 13px로 줄이고 줄간격 1.45·문단 간격 6px·안쪽 여백 10×12px·최대 폭 500px로 조정했다. 실제 로컬 브라우저(568×792 CSS px)에서 키보드 초점으로 가까운 저항 Zone 팝업을 열어 7개 문단과 마지막 주의사항이 모두 보임을 확인했다. 내부 clientHeight/scrollHeight 모두 456px, clientWidth/scrollWidth 모두 499px로 가로·세로 넘침이 없었다. 스크롤바를 숨기거나 내용을 잘라낸 것은 아니며 더 좁거나 확대된 화면에서는 접근성을 위해 스크롤을 허용한다.
- 2026-09-09: 가까운 지지 Zone과 지지 색상 범례에도 같은 작은 글씨·문단·여백 스타일을 적용했다. 실제 브라우저(1280×720)에서 지지 팝업 본문 12px, 7개 문단, 내부 높이/내용 높이 각각 456px로 스크롤 없이 마지막 주의사항까지 보임을 확인했다. 지지 카드의 기존 호버 범위와 상세 팝업 클릭 동작은 유지한다.
- 2026-09-09: 브라우저 스트림의 반복 재연결 원인은 Vite 프록시를 통과한 WebSocket Origin 불일치(5173→8080, HTTP 403)였다. `MARKET_WEBSOCKET_ALLOWED_ORIGINS`로 정확한 출처만 허용하며 로컬 `.env`에는 `http://127.0.0.1:5173,http://localhost:5173`를 설정했다. 기본값은 동일 출처만 허용하고 로그인 인증은 유지한다. PostgreSQL 서버 재시작 후 실제 5173 프록시 경유 101 연결·스냅샷 수신, 외부 Origin 403, 미로그인 401을 검증했고 화면의 `브라우저 실시간 연결` 및 품질 `정상`을 확인했다. 백엔드 전체 162개 테스트, 프론트엔드 19개 테스트와 빌드 통과.
- 2026-09-09: 메인 환경 요약과 상세창에 `VIX · 미국 증시 예상 변동성`, `BTC MVRV · 시장가치/실현가치 비율` 이름 도움말을 추가했다. 이름에 마우스 오버·키보드 초점으로 설명을 열고 클릭/탭으로 고정한다. Zone과 같은 12px 본문·짧은 문단 스타일이며 정의·계산·현재 값/관측일·활용·주의사항 5문단을 제공한다. 기존 거시경제/온체인 상세창은 영역 이름 버튼으로 열 수 있다. VIX 30일/연율 및 BTC 하락 확률과의 차이, MVRV 마지막 이동 가격과 실제 원가의 차이, 앱의 초기 경계(20/30, 1/3)를 명시했다. 비정상·누락·지연 값은 현재 구간 해석을 보류한다. API 계산과 서버는 변경하지 않았으며 프론트엔드 빌드·24개 테스트 통과, 이번 설명 추가의 실브라우저 시각 검증은 별도 수행하지 않았다. 정의 참고: Cboe VIX 설명 및 Coin Metrics CapMVRVCur 공식 문서(기존 지표 출처 링크 유지).
- 두 Zone 카드 전체에 호버·키보드 초점 도움말을 추가했다. 초록색은 지지 후보, 붉은색은 저항 후보라는 종류 구분이며 강도·매매 신호가 아님을 설명한다. 카드 클릭/터치는 기존 상세 팝업을 열고, 팝업의 색상 안내 ⓘ에서는 같은 설명을 눌러 볼 수 있다.
- 선택 시간봉·통화·가격 범위·마지막 확정봉 종가와 기준시각, 중심 가격 기준의 가까운 후보 선정, 경계 기준 거리, 확정 Pivot 및 100점 구성을 안내한다. 최신 체결가와의 차이·확률이 아닌 점수·후보 없음·조회 실패도 구분한다.
- 상태 설명은 실제 6개 판정 조건을 따른다. 지지의 상승 반응/이탈과 저항의 하락 반응/돌파를 구분하도록 표시 문구를 보완했다. 계산식·API·DB는 변경하지 않았다.
- Sites의 기존 화면 유지 지침에 따라 공통 HelpHint와 기존 색·배치를 재사용했다. 프런트엔드 빌드 및 테스트 14개(Zone 설명 신규 5개 포함) 통과. 실제 브라우저 호버·터치·시각 검증은 별도 수행하지 않았다.

### 9단계 종합 Regime 첫 버전·도움말 가독성 보완

- `composite-regime-v1.0`과 로그인 API `/api/v1/market/regime` 구현. 고정 Binance BTCUSDT의 가격 방향·파생/거시 위험·온체인 가치 참고·시장 구조를 분리하고, 원천 가격 근거를 중복 가산하지 않는다.
- 한 줄 요약을 누르면 상충 근거·영역별 기여·실제 입력의 출처/시간·사용/제외 내역을 보여준다. 선택 확장 3개는 미연결·미포함으로 명시한다.
- 2026-09-08 23:29 KST 실로그인 검증: `SIDEWAYS / CAUTION / MVRV_1_TO_3`, 영역 5개 READY·확보율 100%. 미국 10년물 4.78%가 주의 근거. PostgreSQL 18.6 계정·DB 유지, Health UP, 검증 세션 로그아웃.
- 백엔드 153개·프런트엔드 19개 테스트, 프런트엔드 빌드·JAR 패키징 통과. 입력은 응답에 보존하지만 DB 장기 저장은 없고 실제 공개/수정 이력도 없어 역사적 재현 가능 플래그는 false다.
- 사용자 제공 `C:\test\test.png`에서 Zone 도움말이 큰 글씨의 긴 문장으로 뭉친 것을 확인했다. 공통 도움말 본문을 16→14px로 줄이고 제목·색상·현재 구간·상태·거리·점수·주의사항을 실제 블록 문단으로 나눴다. 긴 계산 설명을 축약하고 높이를 제한했다. 스크린샷을 참고했으며 수정 후 실브라우저 시각/호버 검증은 별도 수행하지 않았다.
- 규칙·미완료 범위: [종합 Regime 계산 규칙](종합%20Regime%20계산%20규칙.md). Signal은 아직 미구현이며 자동 주문 기능은 추가하지 않았다.

## 2. 프로젝트 구조

```text
Bitcoin_Watch_2028/
├─ backend/                 Spring Boot API
│  ├─ src/main/java/com/bitcoinwatch/
│  │  ├─ security/          Spring Security와 비밀번호 정책
│  │  ├─ user/              사용자 도메인, 서비스, API, Repository
│  │  ├─ market/            Binance·Upbit 수집, 상태, 시장 API
│  │  │  ├─ candle/         OHLCV 저장·Backfill·누락 탐지·조회 API
│  │  │  ├─ derivatives/    Funding·OI 공개 API, 정규화·파생환경 엔진
│  │  │  └─ environment/    거시·시장·온체인 공개 자료와 독립 Context
│  │  ├─ analysis/          재사용 가능한 순수 Java 기술지표 엔진
│  │  ├─ system/            시스템 상태 API
│  │  └─ shared/api/        공통 오류 응답과 예외 처리
│  └─ src/main/resources/
│     ├─ application*.yml   공통·H2·PostgreSQL 설정
│     └─ db/migration/      Flyway V1~V4
├─ frontend/                Vue 인증·실시간 시세 화면
├─ doc/                     요구사항, 단계 계획, 구현 현황
├─ compose.yaml             PostgreSQL 컨테이너 정의
├─ .env.example             필요한 환경변수 예시
└─ README.md                로컬 실행 안내
```

`market` 패키지는 시세·Candle·파생환경 수집을 제공한다. `analysis` 패키지는 저장소와 독립된 기술지표·Zone·추세 계산을 제공하며, `ai` 패키지는 이후 단계를 위한 경계만 마련되어 있다.

## 3. 1단계 — 프로젝트 기반

### 백엔드

- Spring Boot 4.1.1과 Java 21 기반 API 프로젝트
- Maven Wrapper 제공 및 Windows 환경 실행 지원
- Spring MVC, Validation, JPA, Flyway, Actuator 구성
- 기본 프로필은 설치 없이 실행 가능한 메모리 H2 DB 사용
- `postgres` 프로필은 `DB_URL`, `DB_USERNAME`, `DB_PASSWORD`로 PostgreSQL 접속
- Hibernate `ddl-auto=validate`로 스키마 변경을 Flyway에 일원화
- JPA Open Session in View 비활성화
- API 내부 오류 내용과 Stack Trace의 외부 노출 차단
- 공통 JSON 오류 응답 및 예외 처리 기반 구현

### 프런트엔드

- Vue 3 Composition API와 TypeScript 구성
- Vite 개발 서버에서 `/api`, `/actuator` 요청을 Spring Boot `localhost:8080`으로 Proxy
- 반응형 단일 화면 기반과 공통 스타일 구성

### 운영 기반

- `GET /actuator/health`, `GET /actuator/info` 공개
- `GET /api/v1/system/status` 시스템 상태 API 제공
- 소스에 비밀번호를 넣지 않고 환경변수로 주입
- `.env`와 빌드 산출물을 Git 제외 대상으로 설정
- PostgreSQL 18.6 Docker Compose 정의 제공

## 4. 2단계 — 사용자·권한·로그인

### 사용자 모델

- Role: `ADMIN`, `USER`
- Status: `ACTIVE`, `LOCKED`, `DISABLED`
- 사용자명은 정규화한 후 유일하게 관리
- 이메일, 표시 이름, 마지막 로그인 시각, 생성·수정 시각 저장
- 최초 생성된 계정은 비밀번호 변경이 필요한 상태로 시작
- 관리자 작업은 `audit_log`에 작업자, 대상, 결과, 상세 내용과 함께 기록

### 인증과 보안 정책

- 서버 측 HTTP Session 인증
- 로그인 성공 시 Session ID 변경으로 Session Fixation 방어
- 계정당 최대 동시 Session 4개, 새 로그인 시 오래된 Session 만료
- Session 기본 만료 시간 30분
- `JSESSIONID` Cookie에 `HttpOnly`, `SameSite=Lax` 적용
- HTTPS 배포 환경에서 `SESSION_COOKIE_SECURE=true`로 Secure Cookie 활성화
- BCrypt 기본 Cost 12로 비밀번호 단방향 저장
- 비밀번호는 12자 이상, 영문·숫자·특수문자를 모두 포함하고 UTF-8 72바이트 이하
- 로그인 5회 실패 시 15분 임시 잠금, 성공 시 실패 횟수 초기화
- 모든 상태 변경 요청에 CSRF 검증 적용
- 인증 실패는 JSON 401, 권한 부족은 JSON 403으로 응답
- 사용자 객체의 문자열 표현에서 비밀번호 Hash 제외

### 초기 관리자

다음 환경변수가 설정되어 있고 사용자 테이블이 비어 있을 때만 초기 관리자를 생성한다.

```text
BOOTSTRAP_ADMIN_USERNAME
BOOTSTRAP_ADMIN_PASSWORD
BOOTSTRAP_ADMIN_DISPLAY_NAME
```

초기 비밀번호는 설정 파일이나 문서에 저장하지 않으며, 최초 로그인 후 변경하도록 강제한다.

### 화면

- CSRF Token을 먼저 발급받은 뒤 로그인 요청
- 로그인 Session이 있으면 현재 사용자와 Role 표시
- 최초 로그인 사용자의 비밀번호 변경 Form 표시
- 로그아웃 후 인증 화면으로 복귀
- 로딩·통신 오류·인증 실패 메시지 표시
- PC와 모바일 화면 폭 대응

## 5. 3단계 — Binance·Upbit 시장 데이터 수집

### 공통 수집 모델

- `MarketDataProvider` 인터페이스 아래 Binance Spot과 Upbit Provider를 분리
- 거래소별 REST·WebSocket 응답을 공통 `MarketTicker`로 정규화
- Provider ID, 거래쌍, 기준·상대 통화, 현재가, 24시간 변동률, 거래대금, 이벤트·수신 시각, 전송 방식을 제공
- 한 Provider의 예외가 다른 Provider의 정상 시세 조회를 중단시키지 않도록 Registry에서 장애 격리

### 연결과 복구

- 시작 시 REST 24시간 Ticker로 초기값을 수집하고 WebSocket 실시간 Ticker로 계속 갱신
- 30초마다 WebSocket Ping을 보내 유휴 연결 유지
- 연결 실패 시 1초부터 시작해 최대 1분까지 증가하는 지수 Backoff로 자동 재연결
- 마지막 메시지 수신 후 15초가 지나면 `STALE` 상태로 판정
- `DISABLED`, `STOPPED`, `CONNECTING`, `LIVE`, `DEGRADED`, `STALE` 상태와 마지막 연결·수신·오류를 Provider별로 관리
- 종료 시 Heartbeat·재연결 작업과 WebSocket을 함께 정리

### 화면

- 인증된 화면에서 Binance `BTCUSDT`와 Upbit `KRW-BTC` 현재가·24시간 변동률 표시
- Provider 연결 상태와 마지막 수신 시각 표시
- Overview API를 3초마다 Polling하고 로그아웃·화면 해제 시 Timer 정리
- Provider 하나가 누락되어도 나머지 시세 카드는 정상 표시

## 6. 4단계 — Candle·기술지표

### Candle 저장과 수집

- `market_candles`에 Provider, 종목, 타임프레임, UTC 시작·종료 시각, OHLCV, 완료 여부, 출처와 수신 시각 저장
- `(provider, symbol, timeframe, open_time)` Unique Constraint로 같은 Candle의 중복 행 생성 방지
- 같은 Candle을 다시 받으면 더 최신 이벤트의 가격·거래량으로 갱신하고, 한번 완료된 Candle은 완료 상태 유지
- Binance `BTCUSDT`, Upbit `KRW-BTC`의 `1m`, `5m`, `15m`, `1h`, `4h`, `1d`, `1w`, `1M` 지원
- 시작 시 최근 250개를 REST Backfill하고 15분마다 재조정한다. Upbit는 요청당 최대 200개씩 페이지를 조회한다.
- 기존 거래소 WebSocket 연결에 Candle 구독을 결합해 진행 중 Candle을 실시간 갱신
- Upbit는 체결이 없는 구간의 Candle을 생성하지 않는 특성을 보존하고 조회 시 누락 범위와 개수를 명시

### 기술지표

- MA20·60·120·200, EMA20·50
- Wilder 방식 RSI14와 ATR14
- MACD 12·26·9와 Histogram
- Bollinger Band 20, 2 표준편차
- 현재 Volume과 Volume MA20
- 데이터가 부족한 지표는 값을 추정하지 않고 `null`로 반환
- DB나 HTTP에 의존하지 않는 `TechnicalIndicatorEngine`과 `PriceBar`를 사용해 실시간 분석과 향후 Backtest에서 동일 코드 재사용

## 7. 구현된 API

| Method | 경로 | 권한 | 설명 |
| --- | --- | --- | --- |
| `GET` | `/api/v1/system/status` | 공개 | 서비스·단계·시각 조회 |
| `GET` | `/actuator/health` | 공개 | 서버 Health 확인 |
| `GET` | `/actuator/info` | 공개 | 애플리케이션 정보 확인 |
| `GET` | `/api/v1/auth/csrf` | 공개 | CSRF Header·Parameter 이름과 Token 발급 |
| `POST` | `/api/v1/auth/login` | 공개+CSRF | Form 방식 사용자명·비밀번호 로그인 |
| `GET` | `/api/v1/auth/me` | 로그인 | 현재 사용자 정보 조회 |
| `POST` | `/api/v1/auth/change-password` | 로그인+CSRF | 현재 비밀번호 확인 후 새 비밀번호 적용 |
| `POST` | `/api/v1/auth/logout` | 로그인+CSRF | Session과 Cookie 무효화 |
| `GET` | `/api/v1/admin/users` | ADMIN | 전체 사용자 조회 |
| `POST` | `/api/v1/admin/users` | ADMIN+CSRF | ADMIN 또는 USER 생성 |
| `PATCH` | `/api/v1/admin/users/{userId}/status` | ADMIN+CSRF | 계정 상태 변경 |
| `POST` | `/api/v1/admin/users/{userId}/unlock` | ADMIN+CSRF | 잠금과 실패 횟수 초기화 |
| `GET` | `/api/v1/market/overview` | 로그인 | 최신 Ticker와 Provider 상태를 함께 조회 |
| `GET` | `/api/v1/market/tickers` | 로그인 | 수신된 최신 Ticker 목록 조회 |
| `GET` | `/api/v1/market/providers` | 로그인 | 연결·신선도·재연결 상태 조회 |
| `GET` | `/api/v1/market/candles` | 로그인 | OHLCV 시계열과 누락 구간 조회 |
| `GET` | `/api/v1/market/indicators` | 로그인 | 최신 Candle 기준 기술지표 조회 |
| `GET` | `/api/v1/market/structure` | 로그인 | 확정봉 Zone과 `trendState` 조회 |
| `GET` | `/api/v1/market/derivatives` | 로그인 | BTCUSDT 파생환경·정규화 수치·근거·품질 조회 |
| `GET` | `/api/v1/market/environment` | 로그인 | 거시·시장·온체인 9개 지표와 독립 Context |
| `POST` | `/api/v1/market/environment/refresh-market` | 로그인+CSRF | CoinGecko 수동 갱신, 전체 공통 15분 제한 |

## 8. 데이터베이스

### Flyway V1

- `system_metadata`: 시스템 Schema Metadata
- 초기 Schema 표식 `foundation-v1` 저장

### Flyway V2

- `users`: 계정, Role, 상태, BCrypt Hash, 잠금, 최초 비밀번호 변경 여부
- `audit_log`: 관리자 사용자 생성·상태 변경·잠금 해제 이력
- 사용자명 Unique Constraint
- Role과 Status Check Constraint
- 감사 로그 발생 시각과 작업자 Index

### Flyway V3

- `market_candles`: 거래소별·종목별·타임프레임별 OHLCV
- 동일 Candle 중복 방지 Unique Constraint
- Provider·타임프레임·출처·시간·가격 관계 Check Constraint
- 최신 Candle 조회와 갱신 점검을 위한 Index

## 9. 검증 결과

최신 백엔드 테스트는 153개가 통과했다. 아래는 초기 검증 항목이며, 6~9단계 추가 검증 결과는 문서 상단에 기록했다.

- Spring Context와 Flyway V1~V4 적용
- 시스템 상태 API
- 미인증 요청의 JSON 401 응답
- CSRF 없는 로그인 거부
- 로그인 성공, Session ID 변경, 현재 사용자 조회
- 설정 횟수만큼 로그인 실패한 계정 잠금
- 관리자의 사용자 생성과 BCrypt 저장 확인
- USER의 관리자 API 접근 거부
- 최초 비밀번호 변경과 로그아웃 후 Session 무효화
- Binance와 Upbit REST·WebSocket Payload 정규화
- 지수 Backoff 상한과 Provider의 정상·오래된 데이터 상태 판정
- 인증되지 않은 시장 API 접근 거부와 비활성 Provider 응답
- 한 Provider가 예외를 내도 정상 Provider 결과를 반환하는 장애 격리
- Binance·Upbit REST·WebSocket Candle Payload 정규화
- 동일 Candle 재수신 시 행 추가 없이 최신 값으로 갱신
- Candle 시간 오름차순 조회와 누락 구간·개수 탐지
- 대소문자를 구분하는 `1m`·`1M` 해석과 윤년 포함 Calendar Month 경계 계산
- Candle·지표 API 인증 및 데이터 부족 시 정직한 `null` 반환
- 250개 고정 Fixture의 MA·EMA·RSI·MACD·ATR·Bollinger·Volume Golden Test

프런트엔드 `npm run build`로 TypeScript 검사와 Vite 프로덕션 빌드가 성공했다.

실행 환경에서는 Vite Proxy를 거쳐 다음 흐름을 추가 확인했다.

```text
CSRF 발급 → 관리자 로그인 → JSESSIONID 발급 → 현재 사용자 조회
→ 초기 비밀번호 변경 필요 상태 확인 → 로그아웃 → /auth/me 401 확인
```

실제 외부 연결에서도 Binance와 Upbit WebSocket이 동시에 `LIVE`가 되었고, 재연결 횟수 0으로 3분 이상 실시간 가격을 계속 수신했다. 로그인 Session으로 Overview API를 조회해 두 Provider의 WebSocket Ticker가 함께 반환되는 것도 확인했다. 검증 과정에서 확인한 Upbit REST의 `market` 필드 차이는 구현과 Fixture에 반영했다.

4단계 검증에서는 PostgreSQL 18.6에 Flyway V3를 적용한 뒤 두 거래소의 6개 타임프레임을 모두 Backfill했다. Binance는 주기별 250개, Upbit는 API 제한에 맞춰 200개를 저장했고 양쪽 WebSocket Candle 갱신을 확인했다. `(provider, symbol, timeframe, open_time)` 중복 행은 0개였으며, 실제 로그인 Session으로 일봉 250개와 MA200·RSI14·MACD·ATR14 응답을 조회했다. 15분 후 REST 재조정도 정상 완료됐다.

현재 PostgreSQL 백엔드와 Vite 개발 서버를 각각 8080·5173 포트에서 실행 중이다.

## 10. 실행에 필요한 환경변수

| 변수 | 용도 | 기본값 또는 비고 |
| --- | --- | --- |
| `SPRING_PROFILES_ACTIVE` | DB 프로필 | 기본 `local`, PostgreSQL은 `postgres` |
| `DB_URL` | PostgreSQL JDBC URL | `jdbc:postgresql://localhost:5432/bitcoin_watch` |
| `DB_USERNAME` | 애플리케이션 DB 사용자 | 기본 `bitcoin_watch` |
| `DB_PASSWORD` | 애플리케이션 DB 비밀번호 | 필수, 소스 저장 금지 |
| `BOOTSTRAP_ADMIN_USERNAME` | 초기 관리자 ID | 선택, 사용자 테이블이 비었을 때 사용 |
| `BOOTSTRAP_ADMIN_PASSWORD` | 초기 관리자 비밀번호 | 선택, 비밀번호 정책 충족 필요 |
| `BOOTSTRAP_ADMIN_DISPLAY_NAME` | 초기 관리자 표시 이름 | 기본 `Administrator` |
| `SESSION_COOKIE_SECURE` | HTTPS 전용 Cookie | 로컬 `false`, 운영 HTTPS `true` |
| `BCRYPT_STRENGTH` | BCrypt Cost | 기본 `12` |
| `MAX_FAILED_LOGIN_ATTEMPTS` | 잠금 전 실패 횟수 | 기본 `5` |
| `LOGIN_LOCK_DURATION` | 임시 잠금 기간 | 기본 `15m` |
| `MARKET_DATA_ENABLED` | 시장 데이터 수집 활성화 | 기본 `true` |
| `MARKET_DATA_STALE_AFTER` | 오래된 데이터 판정 기준 | 기본 `15s` |
| `MARKET_DATA_HEARTBEAT_INTERVAL` | WebSocket Ping 주기 | 기본 `30s` |
| `MARKET_DATA_CONNECT_TIMEOUT` | REST·WebSocket 연결 제한 시간 | 기본 `10s` |
| `MARKET_DATA_INITIAL_RETRY_DELAY` | 최초 재연결 대기 시간 | 기본 `1s` |
| `MARKET_DATA_MAX_RETRY_DELAY` | 재연결 대기 상한 | 기본 `1m` |
| `CANDLE_DATA_ENABLED` | Candle 수집 활성화 | 기본 `true` |
| `CANDLE_BACKFILL_LIMIT` | 거래소별 Backfill 수량 | 기본 `250`, Upbit 요청당 최대 `200`씩 페이지 조회 |
| `CANDLE_RECONCILIATION_INTERVAL` | REST 재조정 주기 | 기본 `15m` |
| `DERIVATIVES_ENABLED` | 파생환경 수집 | 기본 `true`, 시장 데이터 수집 활성화도 필요 |
| `DERIVATIVES_BINANCE_ENABLED` | Binance Futures 수집 | 기본 `true` |
| `DERIVATIVES_BYBIT_ENABLED` | Bybit 수집 | 기본 `true` |

## 11. 남은 확인과 다음 작업

### PostgreSQL 실DB Smoke Test

PostgreSQL 18.6의 실제 `bitcoin_watch` DB에서 다음 항목을 확인했다.

1. `bitcoin_watch` Role로 접속 성공
2. `bitcoin_watch` DB의 소유자가 동일한 전용 Role임을 확인
3. Flyway V1~V4 적용 성공 및 재실행 시 최신 상태 확인
4. `system_metadata`, `users`, `audit_log`, `market_candles`, `flyway_schema_history` 생성 확인
5. `postgres` 프로필에서 Actuator Health `UP`, 상태 API `ONLINE` 확인
6. 기존 Vite 개발 서버의 `/api` Proxy를 통한 상태 응답 확인

초기 ADMIN 1명 생성, BCrypt Hash 저장, 최초 비밀번호 변경 상태와 감사 로그 기록을 확인했다. Vite Proxy를 거쳐 실제 로그인과 Session Cookie 발급, 현재 사용자 조회, 로그아웃 후 보호 API의 401 응답까지 통과했다.

V3 Candle 실수집과 V4 주봉·월봉 확장은 PostgreSQL 18.6에서 검증했으며 PostgreSQL 서비스와 개발 서버를 실행 상태로 유지했다.

### 5단계 완료 범위

- Binance `BTCUSDT`와 Upbit `KRW-BTC` Watchlist 및 시장 전환
- `1m`, `5m`, `15m`, `1h`, `4h`, `1d`, `1w`, `1M` Canvas Candle Chart
- MA20·60·120·200 중 최대 3개를 색상별로 선택하는 Chart Overlay와 타임프레임별 실제 기간 표기
- MA·EMA·RSI·MACD·ATR·Bollinger·Volume 전체 지표 패널과 의미·계산식·해석 팝업
- Session 인증 Backend WebSocket과 브라우저 자동 재연결, REST Fallback
- 거래소 연결, 최근 수신, 재연결 횟수, Candle 누락·저장 개수 표시
- 큰 글자와 고대비 색상, 화면 높이를 아끼는 압축형 PC 레이아웃, 태블릿·모바일 반응형 UI
- 키보드 조작과 팝업 ESC 닫기, 로딩·오류·빈 상태

PostgreSQL 18.6 개발 DB에 Flyway V4를 적용했다. 주봉은 Binance 250개·Upbit 200개, 월봉은 Binance 110개·Upbit 109개를 저장했으며 네 조합 모두 누락 0개를 확인했다. 1분봉 MA120·MA200과 주봉 MA120·MA200 응답도 확인했고, 월봉 MA120은 거래소 상장 이후 데이터가 120개 미만이므로 데이터 부족 상태로 표시한다. Vite Proxy를 통한 WebSocket에서 Ticker 2개와 Provider 상태 2개를 실제 수신했다.
