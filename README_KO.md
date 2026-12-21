---
title: BTC Watch 2028
type: overview
status: active
owner: project
tags: [bitcoin, documentation]
related: [regime, indicator-dynamics]
updated: 2026-09-09
---

# BTC Watch 2028 by KIMHJ

공개 시장 데이터를 기반으로 BTC 시장을 관제하는 프로젝트입니다. Vue 3·TypeScript / Spring Boot 4·Java 21 / PostgreSQL을 사용합니다.

[화면 연동 AI 해설12A](docs/30-features/ai-explanation-chat.md)는 기술지표·추세·Regime·Signal의 실제 화면 근거를 고정해 질문하는 읽기 전용 기능이다. OpenAI 키는 서버 비공개 설정에만 두며 질문별 동의가 필요하다. AI가 점수를 다시 계산하거나 주문하지 않고, 영속 대화·개인 포트폴리오 Tool·백테스트는 후속 범위다.

1~8단계 기본 범위, 종합 Regime, 관측 이력 저장 및 환경·파생 변화 설명 첫 버전을 구현했습니다. 정식 진행 순서는 **이력 누적·변화 분석 보완·검증 → Regime 보강 → Signal**입니다. 사용자 요청으로 [관심 알트 검색·비교와 BTC·알트 Signal 연구용 화면](docs/60-ui/watchlist-and-signal.md)을 먼저 구현했습니다. Binance USDT/Upbit KRW 종목 검색·계정당 10개 등록·4시간 마감 캔들 기반 분석을 지원합니다. 기존 Regime을 바꾸거나 시범 점수를 검증된 매매 권고로 승격하지 않으며 자동 주문은 제공하지 않습니다. 실제 개발 서버 적용·남은 검증은 현재 현황을 따릅니다.

서버 중단 후 빠진 지표 자료는 [자동 보충](docs/30-features/market-analysis/history-recovery.md)으로 이어받습니다. 원천의 과거 조회 범위 밖 자료와 시장 구조의 과거 Snapshot은 복구하지 않습니다.

환경·파생 지표에 [강도·지속성·전환 시범 설명](docs/30-features/market-analysis/indicator-path-v01.md)을 추가했습니다. 시범 기준을 통과했다는 뜻이며 시장 추세 확정이나 매매 유효성 검증 완료를 뜻하지 않습니다.

리뷰 후속 [Zone 사건·독립 Funding 경고·정산 주기 품질 보완](docs/30-features/market-analysis/risk-corrections-v11.md)을 구현하고 PostgreSQL V7에 적용했습니다. 확인되지 않은 Funding 구간은 환산·흐름을 보류하며 유효한 가격·OI는 유지합니다.

[추세 설명 보완(IR-04)](docs/30-features/market-analysis/trend-explanation-v21.md)은 기존 방향 점수를 유지하며 조건 우세·실제 변화 크기·자료 충분성을 나눠 보여줍니다. 10봉 변화율·ATR당 기울기는 설명 전용이며 새 위험 배점이나 성공확률이 아닙니다.

## 문서 시작점

[당시 판단 기록(IR-06)](docs/30-features/market-analysis/analysis-publications.md)은 5분 정기 평가의 Regime·변화·경고·근거를 보존합니다. 과거 조회는 현재 규칙으로 다시 계산하지 않으며 개인 읽음/알림이나 모든 실시간 화면 응답 저장과는 구분합니다. 개발 서버 적용·검증 결과는 현재 구현 현황을 따릅니다.

- [전체 문서 목차](docs/README.md)
- [현재 구현 현황](docs/00-overview/current-status.md)
- [단계별 구현 계획](docs/00-overview/implementation-plan.md)
- [마지막 확인 이후 변화·앱 내 안내(IR-07)](docs/30-features/market-analysis/market-updates.md)
- [나중에 할 일: 고래 이동·뉴스·SNS·밈 정보](docs/30-features/market-analysis/market-intelligence-backlog.md)
- [지표 이력·변화 분석 설계](docs/30-features/market-analysis/indicator-dynamics.md)
- [현재 계산 규칙](docs/30-features/market-analysis/index.md)
- [요구사항](docs/10-requirements/index.md)
- [결정 기록](docs/80-decisions/index.md)

## 실행과 API

- [로컬 서버 시작·종료·상태 확인](docs/70-operations/app-lifecycle.md) — `start-app.cmd` / `stop-app.cmd` / `app-status.cmd`, 같은 PC의 화면·백엔드를 관리하고 PostgreSQL은 유지
- [로컬 실행 안내](docs/70-operations/local-development.md) — 실제 개발은 PostgreSQL, H2는 일회성 확인용
- [수집 설정·검증](docs/70-operations/data-collection.md)
- [API 목차](docs/40-api/index.md)
- [화면 연동 AI 해설12A](docs/30-features/ai-explanation-chat.md)
- [DB 현황](docs/50-data/database-schema.md)
- [브라우저 스트림 장애 기록](docs/90-troubleshooting/browser-stream-origin.md)

프런트엔드: http://127.0.0.1:5173/ · Backend Health: http://localhost:8080/actuator/health

## 프로젝트 구조

```text
backend/      API·수집·분석·DB 마이그레이션
frontend/     화면·차트·설명 팝업
docs/         주제별 지식베이스·계획·ADR
doc/          이전 문서 경로 안내
scripts/      로컬 서버 실행·상태 확인 및 문서 검증 도구
compose.yaml  PostgreSQL 로컬 실행 정의
```

문서 검사: `node scripts/check-docs.mjs`

[정리 전 문서](docs/95-archive/index.md)는 보존했습니다. 기존 `doc/` 링크도 안내 파일로 유지합니다. Git 작업은 사용자 요청대로 보류합니다.

## 라이선스

BTC Watch 2028에서 직접 작성한 소스 코드에는 [Apache 라이선스 2.0](LICENSE)을 적용합니다. 라이선스 조건에 따라 상업적 사용, 수정, 재배포가 가능합니다. 재배포 시 라이선스 사본과 해당 고지를 포함하고 수정한 파일에 변경 사실을 명시하세요.

외부 시장 데이터의 재배포 권한은 이 라이선스에 포함되지 않습니다. 데이터와 API에는 제공자의 이용 조건이 적용됩니다. 라이브러리와 글꼴의 조건은 [서드파티 고지](THIRD_PARTY_NOTICES.md)를 참고하세요.
