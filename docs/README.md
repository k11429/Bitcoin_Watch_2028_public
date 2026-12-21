---
title: BTC Watch 문서 시작점
type: overview
status: active
owner: project
tags: [documentation]
related: []
updated: 2026-09-10
---

# BTC Watch 2028 문서

2026-09-10 최신 개발: [화면 연동 AI 해설12A](30-features/ai-explanation-chat.md)를 추가했다. 지표·추세·종합 Regime·Signal의 실제 화면 응답을 고정하고, 사용자가 동의한 질문만 서버에서 OpenAI로 보내 근거와 한계를 설명한다. 영속 대화·개인 Tool·백테스트·주문은 포함하지 않는다. 개발 서버 적용 여부와 첫 실제 질문 확인은 [현재 현황](00-overview/current-status.md)을 따른다.

[현재 구현 상태](00-overview/current-status.md) → [다음 구현 계획](00-overview/implementation-plan.md) → [지표 변화 분석 설계](30-features/market-analysis/indicator-dynamics.md)

최근 구현: [공용 발행 기록(IR-06)](30-features/market-analysis/analysis-publications.md), Demo 키 기반 정기 수집(IR-05), Funding 이력 보충에 이어 [마지막 확인 이후 변화 요약(IR-07)](30-features/market-analysis/market-updates.md)의 첫 범위를 개발 서버에 적용했다. 사용자별 명시 확인 기준과 기록 비교를 추가했으며 상세 검증·한계는 현재 현황을 따른다. 실제 브라우저·지속 수집 검증과 [장시간 운영·사용성·투자 효용 검증](70-operations/investment-validation-plan.md)은 남아 있다.

## 분야별 목차

2026-09-09 후속: [하루·이틀·일주일 중단 후 캔들 자동 복구](30-features/market-analysis/candle-downtime-recovery.md)를 V10으로 개발 서버에 적용했다. 전체460/163개 테스트·별도 PostgreSQL20개 복구 시나리오를 확인했으며 실제 장기 중단 시험과 구분한다.

| 영역 | 읽을 내용 |
| --- | --- |
| [개요](00-overview/index.md) | 구현 현황·실행 순서·문서 관리 규칙 |
| [요구사항](10-requirements/index.md) | V1 요구사항과 지표 변화 분석 추가 요구 |
| [아키텍처](20-architecture/index.md) | 현재 구조·변경 경계 |
| [기능](30-features/index.md) | 추세·파생·환경·종합 Regime 계산 규칙 |
| [API](40-api/index.md) | 현재 API와 미구현 확장 계약 구분 |
| [데이터](50-data/index.md) | 현재 DB·관측 이력·중단 구간 보충 |
| [UI](60-ui/index.md) | 화면 표현·상세 도움말·변화 설명 |
| [운영](70-operations/index.md) | 실행·검증·외부 수집 제약 |
| [결정 기록](80-decisions/index.md) | 이력 분석 선행·경고 정확성과 관찰 우선 결정 |
| [장애 대응](90-troubleshooting/index.md) | 브라우저 스트림 Origin 문제 |
| [보관 기록](95-archive/index.md) | 정리 전 문서 원문·사용자 제공 가이드 |

## 읽는 원칙

- [고래 이동·뉴스·SNS·밈 정보](30-features/market-analysis/market-intelligence-backlog.md)는 추후 검토용 계획이며 현재 수집·분석에 반영되지 않는다.
- `active`는 문서가 현재 기준이라는 뜻이며, 기능 구현 완료라는 뜻이 아니다.
- `draft`는 설계 초안이다. 실행 중인 코드는 현재 계산 규칙 문서를 따른다.
- 계획의 유일한 기준은 [구현 단계 계획](00-overview/implementation-plan.md), 구현 여부의 기준은 [현재 상태](00-overview/current-status.md)다.
- 기존 `doc/` 경로는 안내 링크로 보존한다. 같은 본문을 두 곳에서 수정하지 않는다.
- Git 반영은 보류 중이다. 문서 정리가 commit/push 실행을 뜻하지 않는다.
- [문서 작성 규칙](00-overview/documentation-policy.md)과 [미작성 항목](00-overview/documentation-policy.md#남은-문서화)을 확인한다.
