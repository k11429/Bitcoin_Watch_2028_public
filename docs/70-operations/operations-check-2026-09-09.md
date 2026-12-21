---
title: 2026-09-09 운영 1차 점검
type: operation
status: active
owner: project
tags: [validation, collection, funding, candles, database, backup]
related: [market-updates, observation-history, investment-validation]
updated: 2026-09-09
---

# 운영 1차 점검

사용자 승인에 따라 IR-07 자동 회귀 검증, 실행 중인 서버·수집·DB의 읽기 전용 진단, 기존 백업 파일 읽기 검사를 수행했다. 기준 Snapshot은 **2026-09-09 17:13:10 KST**다. 개별 후속 관측 시각은 따로 적는다. [장기 운영·사용성 검증 계획](investment-validation-plan.md)의 7일 시험이나 실제 브라우저 검증을 완료한 것은 아니다.

후속: 아래 점검 당시 미수정이었던 업비트 마감 반영 지연은 사용자 승인 후17:55에 [별도 REST 재확인](../30-features/market-analysis/upbit-candle-close-verification.md)으로 보완·적용했다. 아래 수치·판정은 원점검 시점의 기록으로 보존한다.

## 결과 요약

| 항목 | 확인 결과 | 판정·남은 범위 |
| --- | --- | --- |
| 서버 | API Health UP, 프런트 HTTP200, PostgreSQL18.6·V9 적용 | 점검 시점 정상. 장기 가동률 시험 아님 |
| IR-07 | 백엔드45개·프런트24개 관련 테스트 재통과 | 실제 로그인 브라우저·모바일 상호작용은 미검증 |
| 파생 수집 | Binance/Bybit 현재 수집 SUCCESS, 17시 정산 원값 확보 | Funding 환산은 양쪽 모두 `UNVERIFIED_INTERVAL` |
| 환경 수집 | CoinGecko17:15 정기 수집 성공, 기타 환경 수집 마지막 SUCCESS | 장기 할당량·7/30일 비교 이력은 미검증 |
| 업비트 캔들 | 마감 시각 경과 후에도 `closed=false`인 최근 캔들 발견 | 우선 보완할 데이터 품질 결함 |
| 발행 저장 | 51건의 본문 길이·SHA-256·검사한 주요 헤더 불일치0건 | 데이터 전체의 의미적 무결성·복원 시험과 구분 |
| DB 용량 | 전체 약159MiB, 수집-관측 연결 테이블 약82.5MiB | 보존 근거를 유지하는 용량 정책 필요 |
| 백업 | 기존 dump의 목록 및 전체 SQL 변환 읽기 성공 | 별도 DB 생성 권한이 없어 실제 복원 미실시 |

## 실행·인증·화면

- 기존 PID56196과 `backend/target/bitcoin-watch-api-market-updates-v9-20260909.jar`를 유지했다. 서버 재시작·배포·환경 변수/비밀번호·계정·스키마 변경은 하지 않았다.
- API Health200, 프런트5173 HTTP200. 비로그인 `GET /api/v1/market/updates`와 `GET /api/v1/market/derivatives/funding-history`는 모두401로 인증을 요구했다. 인증된 실서비스 API의 지연이나 화면 렌더링을 측정한 것이 아니다.
- 실행 로그의 WARN/ERROR 일치0행, 별도 오류 로그0바이트를 확인했다. 과거 프로세스의 오류까지 없었다는 뜻은 아니다.
- 사용자1개, 확인 기준0건을 유지했다. 실제 사용자의 확인 위치를 시험용으로 만들거나 앞으로 넘기지 않았다.
- Computer Use 조회 결과 연결 대상이 `apps=[]`, `browsers=[]`여서 시각 검증을 보류했다. 원격 연결이 원인인지는 확정하지 않았다.
- 백엔드 `PublicationChangeEngineTests` 28개 + `MarketUpdatesTests` 17개 통과. 저장/API 시험은 격리된 H2 `market-updates-tests`와 MockMvc에서 실행했다. 프런트 `marketUpdates.test.mjs` 24개 통과. 이전 전체407/163개 검증과 이번 관련45/24개 재실행을 구분한다.

실제 브라우저에서 남은 항목: 별도 시험 계정/격리 환경의 첫 기준 생성 → 변화 표시 → 읽는 도중 새 발행 → 표시한 범위만 명시 확인 → 다음 묶음 → 재로그인·계정 전환. 모바일 폭·키보드·포커스·긴 목록도 확인해야 한다. 자동 테스트 통과를 이 흐름의 시각 검증으로 대체하지 않는다.

## 수집 성공과 분석 가용성

### Funding

17:13 Snapshot의 두 거래소 모두 정산 원값30개, 현재 주기 메타데이터480분·`READY`다. 최근 정산 쌍은 09시→17시이며 Binance 시각에는 수 ms의 차이가 있다. 17:10:48 공용 발행은 가격·OI를 `READY`, Funding은 `UNVERIFIED_INTERVAL`로 저장했고 환산 주기·8시간 환산값은 비워 두었다.

- Bybit의 현재 주기 관측 범위는 10:36:38부터다. 09시→17시 정산 구간 전체를 덮지 못한다.
- Binance는 10:36:37~15:09:05와 15:11:22 이후의 별도 관측 범위가 저장되어 있다. 범위가 나뉜 사실만으로 당시 원인이나 통신 실패 여부를 추정하지 않는다. 어느 범위도 09시→17시 전체를 덮지 못한다.
- 따라서 이번 보류는 최신 정산값을 못 받아서 생긴 문제가 아니다. 현재8시간 주기를 과거에 소급하거나 수신 건수를 기준으로 정상화하지 않는다.
- 이후 연속 관측과 다음 정산 쌍이 정책을 충족하면 환산 가능성을 다시 평가한다. 특정 시각에 반드시 `READY`가 된다고 보장하지 않는다. 실패 시 재시도·실제 정상 전환은 후속 관측 대상이다.

근거: [Funding 보충 계약](../30-features/market-analysis/funding-history-recovery.md), [공통 주기 정책](../../backend/src/main/java/com/bitcoinwatch/market/derivatives/FundingIntervalPolicy.java).

### 수집 주기·복구

- 17:13 기준 최근6시간의 실제 저장된 수집 실행: Binance358회·Bybit357회 SUCCESS, 최대 시도 간격 각각77.505초·74.310초. 이 집계에서 파생 SOURCE_ERROR/STORAGE_ERROR 행은 없었다. 예정 실행 수를 사전 고정한 무중단/성공률 시험은 아니다.
- CoinGecko는 14:37→15:07→15:37 및 15:48→16:18의 약30분 간격 성공 기록을 확인했다. 16:45 재기동 수집도 성공했다. DB 실행 기록에는 수동·정기·기동 원인이 따로 없으므로 과거 기록만으로 모두 자동 실행이었다고 단정하지 않는다. 코드의 키 설정 시 일정은30분 fixed delay다.
- 후속17:17:26 조회에서 현재 프로세스의17:15:15 정기 수집 SUCCESS·관측4개를 확인했다. 직전16:45:14 수집 성공 후30분이 지난 실행이며, 이번 점검에서 수동 갱신·재시작·추가 외부 호출은 하지 않았다. 첫 기동 성공 외에 후속 정기 실행도 확인한 것으로 기록하되 장기 할당량 검증 완료로 확대하지 않는다.
- FRED_VIX/FRED_YIELD/CoinMetrics의 기본 정기 수집은6시간이다. 마지막 수집 후 약28분 경과 자체는 일정 위반이 아니다. 공급자 이름과 실제 원천은 구별하며, 이 진단이 FRED API 직접 연결 성공을 증명하지 않는다.
- V6 미해소 gap 장부0건, 지원 공급자의 recovery 실패 횟수0을 확인했다. CoinGecko 과거 복구는 `UNSUPPORTED`다. gap0을 모든 원천 역사 자료가 완전하다는 의미로 사용하지 않는다.
- `market_collection_run`에는 12:45~13:00의 과거 종합 발행 STORAGE_ERROR4건이 남아 있다. 종합 발행 성공은 공용 발행/Regime Snapshot에 저장되므로 이 테이블의 성공 행0건으로 현재 실패율100%를 계산하면 안 된다. 현재 상태는 SUCCESS이고 13:03 이후 발행51건이 존재한다.

## 발견한 결함: 업비트 마감 상태 반영 지연

17:13:10에 최근30분 안의 마감 시각을1분 이상 지난 미마감 표시를 집계한 결과, 업비트1분 캔들8개·5분 캔들1개가 `closed=false`였다. Binance는 해당 조건0개였다. 17:13:58 상세 재조회에서도 업비트17:00,17:03,17:11 시작 캔들이 미마감으로 남아 있었다.

예를 들어17:00~17:01 캔들의 마지막 수신은17:00:53이며17:15:04에도 미마감이었다. 시세 수신은 계속 진행됐으므로 이것을 전체 WebSocket 연결 중단으로 설명할 수 없다.

후속17:17:26 조회에서는 위 표본3개가 모두 `closed=true`, `source=REST`, 수신17:15:31.696656으로 바뀌었다. 같은 시각 정기 REST 보충 완료 로그와도 일치했다.17:01에 마감되는 표본은 약14분31초 뒤 REST 보충에서 마감 상태가 반영된 사례다. 영구 손실이 아니라 보충 전까지의 반영 지연이며, 이 표본의 지연을 전체 최대 지연으로 일반화하지 않는다.

코드 원인: [CandlePayloadMapper](../../backend/src/main/java/com/bitcoinwatch/market/candle/CandlePayloadMapper.java)는 **메시지를 파싱하는 순간**의 시각으로 Upbit `closed`를 정한다. [CandleIngestionService](../../backend/src/main/java/com/bitcoinwatch/market/candle/CandleIngestionService.java)는 해당 캔들만 갱신하며, 새로운 캔들 수신이나 시간 경과만으로 이전 캔들을 다시 확인하지 않는다. 이후 같은 캔들의 메시지가 없으면 [15분 REST 보충](../../backend/src/main/java/com/bitcoinwatch/market/candle/CandleBackfillCoordinator.java)을 기다릴 수 있다.

마감 캔들만 사용하는 추세·Zone 계산에서 해당 자료가 일시 제외될 수 있다. 시간만 지났다고 마지막 WebSocket 값을 최종 OHLCV로 강제 확정하는 것도 안전하지 않다. **다음 구현은 마감 경계 부근의 제한된 REST 재확인, 실패/재연결 시 보충, 역순 메시지 방어를 함께 설계하는 것**을 우선 제안한다. 이번 점검에서는 서비스 코드를 변경하거나 DB의 `closed` 값을 수동 교정하지 않았다.

## 저장 용량·발행 보존

17:13:10 기준 실제 DB 용량167,122,623바이트(약159.4MiB), 캔들8,455개, 관측 버전13,156개다. 파일시스템 C 드라이브 잔여 공간은 별도 조회에서 약132GiB였으며 당장 공간 부족을 확인한 것은 아니다.

| 테이블 | 테이블·TOAST·인덱스 합계 | 의미 |
| --- | ---: | --- |
| `market_collection_observation` | 86,499,328바이트 | 수집 실행과 그때 받은 관측 버전의 연결 |
| `market_analysis_publication_observation` | 19,243,008바이트 | 발행의 관측 근거 참조 |
| `market_analysis_publication` | 18,235,392바이트 | 발행 본문과 메타데이터 |
| `market_analysis_publication_candle` | 12,206,080바이트 | 발행의 캔들 근거 참조 |

51개 발행 본문은 총54,144,744바이트, 평균1,061,662바이트, 최대1,080,620바이트다. 평균 크기로5분마다288개를 저장한다는 단순 계산은 **본문 비압축 기준 약291.6MiB/일**이다. 실제 디스크 증가량에는 압축·참조·인덱스·WAL·백업이 다르게 반영되므로 이 숫자로 일일 디스크 사용량이나 보존 가능 일수를 확정하지 않는다. 통계의 물리 용량/추정 행 수는 실행 중 수집으로 같은 트랜잭션의 논리 개수와 조금 다를 수 있다.

수집-관측 연결에서는 FRED_VIX13회가 관측 버전9,268개에120,478개의 참조를 만들었다. 파생도 동일 관측 버전을 수집마다 다시 참조한다. 이것은 원천값의 중복 버전 생성과 다른 문제이며 수신 근거를 보존하는 의도가 있다. 무조건 중복 삭제하거나 현재 분석에 필요한 구간만 남기면 과거 발행 재현 근거를 잃을 수 있다.

후속: 공급자별 참조 증가량·실제 하루 디스크/WAL 증가량을 측정한 뒤, 변경 없는 입력 묶음 재사용·이력 조회 범위·보존/아카이브 정책을 검토한다. 원발행·근거의 불변성과 복원 검증을 먼저 유지한다. 이번에 자료 삭제·VACUUM FULL·스키마 변경은 수행하지 않았다.

발행51건의 검사 결과: 본문 바이트 수·SHA-256·주요 헤더(ID, Snapshot ID, 평가/발행시각, schema, quality) 불일치0건. 최초13:03:20~17:10:48 사이50개 발행 간격의 최대344.350초,10분 초과0건이었다. 첫 정상 발행 이전의 실패나 개별 입력의 경제적 정확성까지 통과한 것은 아니다.

## 백업 파일 검사와 복원 경계

- 대상: `data/backups/before-market-updates-v9-20260909-1623.dump`,15,470,166바이트. 내부 기록의 생성 시각은16:22:46이며 이름과 구분한다. **V9 적용 전 V8 백업**이다.
- `pg_restore --list` 성공, 전체 archive를 `pg_restore --file=NUL`로 읽고 SQL 변환하는 과정도 exit0이었다. SQL 본문은 출력/별도 저장하지 않았다.
- SHA-256: `f3502d3d6551851c3adaa3467526f24b0e5b7b308e796de41177781052e91bff`.
- 위 검사는 archive 읽기 가능성에 한정한다. PostgreSQL이 실제로 SQL을 실행하고 제약·행·해시·마이그레이션을 복원했다는 뜻이 아니다.
- 현재 `bitcoin_watch` 역할은 `rolcreatedb=false`, `rolsuper=false`다. 권한을 확대하지 않았고 운영 DB로 복원을 시도하지 않았다.

실제 복원 시험은 관리자가 **운영 DB와 다른 빈 시험 DB**를 준비하고 소유권/접속 범위를 지정한 뒤 진행한다. 예시 이름은 `bitcoin_watch_restore_check_20260909`이며 실제 생성한 DB가 아니다. 이후 V8 스키마·백업 당시 행 수·본문 해시·제약을 대조하고, 필요하면 외부 수집을 꺼 둔 격리 환경에서 V9 이행을 별도로 시험한다. 운영 DB·기존 백업을 덮어쓰는 방식은 사용하지 않는다.

## 반복 점검 방법

[PowerShell 실행기](../../scripts/diagnose-operations.ps1)와 [읽기 전용 SQL](../../scripts/diagnose-operations.sql)을 추가했다. 프로젝트 루트에서:

```powershell
.\scripts\diagnose-operations.ps1
```

현재 프로젝트의 `KEY=value` 형식 `.env`에서 DB 계정만 메모리로 읽어 로컬5432의 `bitcoin_watch`에 접속한다. 비밀번호를 인자·출력에 넣지 않고 기존 환경 값을 복구한다. PostgreSQL18 클라이언트와 V9 이상 스키마가 필요하며 경로/시험 DB는 명시적 매개변수로 바꿀 수 있다. SQL은 READ ONLY·REPEATABLE READ, 문장별30초·잠금2초 한도를 사용한다. 진단1회 약7.3초로 완료했고, 자동 수집 요청·읽음 처리·복구 작업·계정 생성은 실행하지 않는다.

최신100개 발행의 무결성 검사와 전체 참조 집계는 DB가 커지면 시간이 늘 수 있다. 시간 초과는 무결성 실패와 구별하고, 대규모 환경에서는 별도 표본/증분 점검을 설계한다. 예약 실행이나 장기 모니터링은 생성하지 않았다.

[현재 현황](../00-overview/current-status.md) · [구현 계획](../00-overview/implementation-plan.md) · [운영 목차](index.md)
