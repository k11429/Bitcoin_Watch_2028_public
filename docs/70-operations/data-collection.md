---
title: 수집·검증 운영
type: operation
status: active
owner: project
tags: [documentation, operation]
related: [indicator-dynamics]
updated: 2026-09-21
---

# 수집·검증 운영

2026-09-21: [가상자산 공포·탐욕](../30-features/market-analysis/crypto-sentiment.md)의 `CRYPTO_SENTIMENT_ENABLED=true`를 추가했다. 별도 API 키 없이 시작/6시간마다 최근 최대366개 일별 자료 수집, 실패15분 재시도. 기존 market-data/environment 비활성화도 존중하며 Regime 점수에 포함하지 않는다.

| 환경변수 | 기본값 | 설명 |
| --- | --- | --- |
| `MARKET_DATA_ENABLED` | `true` | Binance·Upbit 수집기 활성화 |
| `HISTORY_RECOVERY_ENABLED` | `true` | 환경·파생 중단 구간 자동 보충, 공급자 활성화 설정도 따름 |
| `MARKET_DATA_STALE_AFTER` | `15s` | 오래된 데이터 판정 기준 |
| `MARKET_DATA_HEARTBEAT_INTERVAL` | `30s` | WebSocket Ping 주기 |
| `MARKET_DATA_CONNECT_TIMEOUT` | `10s` | 연결 제한 시간 |
| `MARKET_DATA_INITIAL_RETRY_DELAY` | `1s` | 최초 재연결 대기 시간 |
| `MARKET_DATA_MAX_RETRY_DELAY` | `1m` | 재연결 대기 상한 |
| `CANDLE_DATA_ENABLED` | `true` | Candle Backfill·실시간 갱신 활성화 |
| `CANDLE_BACKFILL_LIMIT` | `250` | 거래소별·타임프레임별 최근 수집 수량(Upbit는 요청당 200개씩 페이지 조회) |
| `CANDLE_RECONCILIATION_INTERVAL` | `15m` | REST 재조정 주기 |
| `CANDLE_HISTORY_RECOVERY_ENABLED` | `true` | 영속 위치부터 캔들 공백 보충. market/candle 활성화도 필요하며 V6 환경·파생 설정과는 별도 |
| `UPBIT_CANDLE_CLOSE_VERIFICATION_ENABLED` | `true` | 마감 시각 경과 업비트 캔들의 별도 REST 재확인. market/candle 활성화도 필요 |
| `DERIVATIVES_ENABLED` | `true` | 파생 공개 API 수집 활성화, `MARKET_DATA_ENABLED`도 켜져 있어야 함 |
| `DERIVATIVES_BINANCE_ENABLED` | `true` | Binance Futures 파생 수집 |
| `DERIVATIVES_BYBIT_ENABLED` | `true` | Bybit 파생 수집 |
| `ENVIRONMENT_ENABLED` | `true` | 환경 분석 수집, `MARKET_DATA_ENABLED`도 필요 |
| `ENVIRONMENT_FRED_ENABLED` | `true` | 거시 전체 수집: Cboe VIX·재무부 미국 10년물 + FRED 보조 (설정명 호환 유지) |
| `ENVIRONMENT_COINGECKO_ENABLED` | `true` | CoinGecko 시장 자료 수집 |
| `ENVIRONMENT_COINMETRICS_ENABLED` | `true` | Coin Metrics Community 온체인 수집 |
| `COINGECKO_DEMO_API_KEY` | 없음 | 선택적 무료 Demo 키, 서버 환경변수로만 설정 |

키가 없는 CoinGecko는 시작 시 1회·사용자 수동 요청만 조회합니다. 무료 Demo 키가 있으면 30분마다 수집합니다. 거시·온체인은 6시간 주기입니다. 화면에서 거시경제·BTC·ETH 도미넌스·온체인 요약을 누르면 실제 사용한 출처·기준 날짜·계산식이 있는 상세 팝업을 열 수 있습니다. Cboe·재무부가 실패하거나 최신 유효 자료가 없으면 FRED로 전환하고 경고를 표시합니다. FRED 자체의 실연결 성공은 아직 미확인입니다. 환경 관측 버전과 마지막 성공 Snapshot은 PostgreSQL에 저장하고 재시작 시 복구합니다. 수집 시작 전의 실제 공개·정정 이력을 알 수 없으므로 과거 시점 가용성 재현을 보장하지 않습니다.

파생 데이터는 API 키 없이 60초 간격으로 수집합니다. 화면의 `BTC 파생환경` 요약을 누르면 지표 의미·계산식·거래소별 시각을 팝업으로 확인할 수 있습니다. Funding은 최근 확정 정산치이지 다음 회차 예상치가 아닙니다. 파생 관측과 마지막 성공 Snapshot은 PostgreSQL에 저장하며 메모리 캐시는 재시작 시 복구합니다. 장기 이력은 수집을 통해 누적하며 Long/Short Ratio는 아직 없습니다. 종합 Regime 첫 버전에는 기존 파생 위험 규칙이 반영되어 있고 신규 변화 설명은 등급에 반영하지 않습니다.

2026-09-09 개발 서버에는 사용자 제공 CoinGecko Demo 키를 설정했다. 공식 Demo 호스트의 인증 헤더 요청과 재시작 후 첫 실제 수집 SUCCESS, `KEYED_SCHEDULED` 모드를 확인했다. 30분 후 다음 자동 실행·장기 할당량·7/30일 이력은 별도 검증 대상이다. 키는 서버 `.env`에서만 읽어 프로세스 환경으로 전달하며 문서·URL·브라우저·로그에 값을 넣지 않는다. 키 변경 후 실행 프로세스에는 재시작 시 반영된다. [실제 적용 기록](../00-overview/current-status.md).

## 검증 경계

하루·이틀·일주일 중단은 [V10 캔들 이력 복구](../30-features/market-analysis/candle-downtime-recovery.md)가 담당한다. 최근250개 보충과 별개로 저장된 위치부터 페이지 단위로 전진한다. 기간이 길다고 위치를 현재로 건너뛰지 않으며 미해결 창·REST 차단 시각도 DB에 남긴다. 캔들 상태 API와 `scripts/diagnose-operations.sql`에서 확인하고 `CAUGHT_UP`과 최신 target/updatedAt·미해결 개수를 함께 읽는다. 실제 배포·자동 테스트 결과는 현재 현황을 따른다.

업비트 캔들에는 [마감 REST 재확인](../30-features/market-analysis/upbit-candle-close-verification.md)을 추가했다.3초 이상 마감 시각이 지난 관측 행을5초 fixed delay로 점검하며, 주기별200구간 안에서 필요한 실제 REST 응답만 저장한다. 기존15분 보충과 요청 제한을 공유하고 실패 시 재시도한다. 수신값을 시간 경과만으로 최종값으로 바꾸지 않으며 과거 발행 기록은 보존한다. 실제 배포·관측 결과는 현재 현황과 구분한다.

과거 자료 자동 보충은 실시간 수집과 별도로 실행한다. 공급자별 진행 위치와 누락 구간을 DB에 남기고 재시작 후 이어받는다. 자동 조회 한도·주기·불가능한 지표는 [복구 운영 규칙](../30-features/market-analysis/history-recovery.md)을 따른다.

현재 파생 Snapshot용 [Funding 정산 이력 자동 보충](../30-features/market-analysis/funding-history-recovery.md)은 개발 서버 첫 적용을 마쳤다. 별도 작업에서 최근 8일 Funding 전용 조회와 부족·누락·지연 시 15분 재확인, 실패 시 2분~6시간 재시도를 사용한다. 현재 수집을 기다리게 하지 않으며 완료한 원값은 다음 성공 수집에서 병합한다. 가격·OI·주기 메타데이터의 신선도를 보충 완료 시각으로 연장하지 않고 과거 주기를 소급하지 않는다. 보충 상태와 임시 원값 캐시는 메모리에 있으며 재시작 시 첫 실시간 성공 수집 뒤 다시 조회한다. V6의 저장된 중단 구간 커서는 그대로 유지한다.

현재 테스트 수와 완료 상태는 [현황](../00-overview/current-status.md)을 따른다. Provider 실연결/할당량/장기 운용은 모의 테스트 성공과 다르다.

- 기존 테스트: backend에서 Maven verify, frontend에서 npm run build 및 node --test tests/*.test.mjs.
- 문서 검사: 프로젝트 루트에서 node scripts/check-docs.mjs.
- 이력 중복·정정·롤백·저장된 입력 재생 테스트와 실제 PostgreSQL 재시작 보존 확인을 완료했다. 장기 운용·과거 가용성 검증은 후속 작업이다.
- 비밀값은 환경변수로만 전달하고 로그/문서에 출력하지 않는다.
- 공개 데이터 이력 범위·수집 간격은 Provider 허용 조건 확인 후 조정한다.

## V5 적용 시 백업

2026-09-09 적용 전 DB 백업은 `backend/target/before-history-v5-20260909.dump`, 이전 실행 파일은 `backend/target/before-history-v5.jar`에 보관했다. `target`은 빌드 정리 시 삭제될 수 있으므로 장기 보관용 경로는 아니다. 실제 복원 훈련은 아직 수행하지 않았다. 복원은 이후 계정·캔들 변경을 덮어쓸 수 있으므로 자동 실행하지 않는다.

[운영 목차](index.md) · [이력 저장](../50-data/observation-history.md)

V6 적용 전 백업은 빌드 정리에 포함되지 않는 `data/backups/before-history-v6-20260909-0201.dump`와 같은 이름의 `.jar`에 보관했다. DB 복원 훈련·상시 백업 정책 확정은 별도이며 자동 복원하지 않는다.
