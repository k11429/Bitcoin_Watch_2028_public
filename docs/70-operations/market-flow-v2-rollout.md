---
title: 시장 수급 v2 적용 및 검증 기록
type: operation
status: active
owner: project
tags: [market-flow, verification, deployment]
related: [market-regime-tracking]
updated: 2026-09-23
---

# 시장 국면·수급 v2 적용 기록

## 변경 범위와 완료 경계

사용자가 전체 개발·테스트·커밋·푸시를 요청했다. [구현 계약](../30-features/market-analysis/market-regime-tracking.md)에 실제 구현과 미완료를 구분한다. 체결/청산 수집·7개 연구 국면·불변 평가·앱 알림·외부 확인 입력·기존 AI 컨텍스트·가격 사후 관측을 구현했다. 자동 주문 없음. 외부 유료/API 계약·Android/FCM·장기 성능 검증·WS 오프라인 REST 백필 등은 전체 완료로 주장하지 않는다.

이전 대화의 미커밋 변경(공포·탐욕, Signal 근거 상세, Funding 설명, 관심종목 일괄 갱신, P0-A 기반)도 같은 검증 범위에 포함해 정리한다. 비밀 환경값·운영 DB·로그·백업·개인 첨부·빌드 산출물은 Git 대상이 아니다.

## 검증

- 전체 백엔드897개 중896개 통과·실패0·오류0·선택 외부 원천1개 생략. 이 중 수급/ETF/권한/보존 관련93개 통과. `AltBacktestLiveProbeTests`는 별도 opt-in이며 일반 검사에서 생략한다.
- 프런트엔드420개 통과, Vue 타입 검사·배포 빌드 성공. 주 번들550.12kB의 비차단500kB 경고는 남아 있다.
- 실제 Vue SSR과 새 v2/구버전 파서·AI 컨텍스트 허용·계정/근거 검증을 검사했다. 모든7개 후보의 조건 충족 경로, 결측/반증/상충, 롱·숏 구분,90일 표본, 새 관측의 과거 소급 금지,2회 연속/6시간 억제/경고 심화도 테스트했다.
- 테스트 전용 H2에서 마이그레이션·ADMIN/CSRF·409 충돌·불변 저장·GET 무변경 검증. 운영 DB는 PostgreSQL18.6이며 H2로 교체하지 않았다.
- Computer Use 스킬 필수 절차를 읽은 후 브라우저 초기화/재시도를 했으나 `trusted Node process exited unexpectedly`와 `helper_unknown_error`로 실패했다. 실제 브라우저 클릭·모바일 육안·실계정 입력·유료 AI 답변·외부 기기 접속은 검수 완료로 주장하지 않는다.

## DB 백업과 보존

- 적용 전 V18 백업: `data/backups/before-market-flow-v19-20260923-0300.dump`,867,863,877바이트.
- `pg_restore --list`와 전체 SQL 스트림 읽기 검사 exit0. 실제 임시 DB 복원 시험은 별도다.
- 03:05 KST 최초 v2 적용에서 V18→V19 추가 테이블5개. 기존 계정1·관심종목6·투자계획1·판단기록1 보존. ETF0·외부 확인 입력0으로 운영에 시험 값을 추가하지 않았다.
- PostgreSQL 서비스/PC 재부팅·계정/암호 초기화·키 교체·방화벽/공유기 변경 없음.

## 앱 적용

- 최종 JAR: `backend/target/bitcoin-watch-api-market-flow-v2-final-20260923.jar`,64,658,888바이트.
- SHA-256: `0432BA507888404A28A3E50B40471169C09560166EEDA6DEBAD637327AC6762E`.
- 03:15 KST 최종 적용. API PID5296·화면39508 READY/UP, API127.0.0.1:8080, 화면0.0.0.0:5173, LAN `http://LAN_HOST_C:5173/` 유지.
- 최종 적용 후 로컬/LAN 화면·프록시 Health·CSRF·새 Vue 모듈200, 비로그인 평가/외부 확인 API401, 백엔드 WARN/ERROR0행·두 stderr0바이트 확인. 운영 인증 계정으로 전체 화면을 클릭한 검수와는 구분한다.
- API 로그: `data/app-logs/backend-20260923-031524-589-1c27b303.out.log`, 화면 로그: `data/app-logs/frontend-20260923-031535-541-0a9a2c6e.out.log`. 이전 v2 JAR 및 P0-A JAR는 복구 참고용으로 보존한다. 앱 재시작은 로그인·메모리 AI 세션을 만료시킬 수 있다.

## 실제 수집 관측

03:05 첫 v2 실행 후03:06분은 중간 연결이라5개 스트림 모두 GAP으로 보존했다.03:07~03:08 완성분은 Binance 현물/선물과 Bybit 현물/선물 각각 READY2개, Bybit 청산 NO_TRADES2개였다. 이는 정상 연결 중 그 분에 청산 이벤트가 없다는 뜻이지 누락을0으로 만든 결과가 아니다. 해당 점검 시 late/scheduler gap 행0개였다.

최종 재시작 전 정상 분의 수신 이벤트 합계는 Binance 현물1,462·선물1,905·Bybit 현물1,724·선물2,794였다. Binance 선물에서 normal/RPI 분리 이벤트가 생기므로 이를 원천 원시 체결 건수로 부르지 않는다. 이후 값은 달라진다.

최종 재시작 후03:20분까지 추가 확인: 네 체결 스트림 각각 READY13분, Bybit 청산 READY1분(03:18·이벤트2개) 및 NO_TRADES12분. 최초 연결/재시작 중간 분은 각 스트림 GAP2분으로 보존되었고 late/scheduler 별도 공백 행0개다. 실제 청산 수신도 확인했지만 관측 몇 분을 장기 무누락 수집 증명으로 해석하지 않는다.

이전에 보존된03:00 P0-A 예비 기록은 v2로 덮어쓰지 않았다. 최종 배포 직후 다음 정시 v2 발행/다음4h 마감 경계/6h 억제의 실제 장기 운영은 아직 관측하지 않았다. 테스트 통과와 장기 운영 검증을 구분한다.1h/4h/24h/72h 및90일 조건이 즉시 모두 채워졌다고 표시하지 않는다.

[현재 현황](../00-overview/current-status.md) · [앱 운영](app-lifecycle.md)
