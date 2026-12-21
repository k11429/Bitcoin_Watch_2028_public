---
title: 현재 시스템과 변경 경계
type: architecture
status: active
owner: project
tags: [documentation, architecture]
related: [indicator-dynamics]
updated: 2026-09-09
---

# 현재 시스템과 변경 경계

## 현재

Vue 3/TypeScript/Vite 화면은 Spring Boot 4/Java 21 API를 Session 인증으로 호출한다. PostgreSQL은 계정·감사 로그·캔들·환경/파생 관측 버전·종합 Regime 기록을 보존하고 Flyway로 스키마를 관리한다. H2는 테스트/일회성 local 프로필에 한정한다.

공개 Provider 수집 → 캔들 DB 또는 환경/파생 관측 DB 저장 → 메모리 Snapshot → 독립 추세/환경 계산 → 종합 Regime → 조회 API/화면. 환경/파생 Snapshot은 재시작 시 마지막 성공 저장본에서 복구한다. 별도 이력 조회 기반 변화 계산은 화면 설명에만 사용한다.

차트 선택 주기와 종합 Regime 기준(글로벌 BTCUSDT 4h/일/주)을 구분한다. 기술적 추세와 환경은 독립 축이며 원천 근거를 방향 점수에 중복 가산하지 않는다.

읽기 전용 [AI 해설12A](../30-features/ai-explanation-chat.md)는 시장 계산 뒤에만 위치한다. Spring 응답 계층이 실제 `indicators/structure/regime/signal` 본문에서 공개 시장 근거를 추출해 로그인 계정의 임시 Context ID를 발급한다. Vue는 ID·질문·동의만 제출하고 점수·userId를 제출하지 않는다. 서버가 OpenAI Responses API를 도구 없이 호출하며 답변은 기존 분석을 변경하거나 Provider 수집을 실행하지 않는다. Context와 대화는 PostgreSQL이 아닌 제한된 프로세스 메모리다.

## 구현 경계와 후속 변경

수집 경로의 공용 관측 이력 보존과 별도 결정적 변화 계산 계층의 첫 버전을 구현했다. 9C~9D의 장기 추세 강도·전환 확인 등은 후속 범위이며, 현재 변화 계산은 기존 계산 결과를 대체하지 않는 설명 전용이다.

- 화면 조회가 외부 Provider 수집을 직접 유발하지 않는다.
- 저장 실패·Provider 장애·계산 실패를 분리해 상태를 전달한다.
- 시장 관측은 공용이다. 개인정보·포트폴리오·인증 데이터와 별개다.
- AI 해설은 현재 화면의 공용 시장 분석만 사용한다. 개인 Tool·영속 대화·주문·화면 제어는 현재 경계 밖이다.
- [중단 구간 자동 보충](../30-features/market-analysis/history-recovery.md)은 별도 작업자로 실행한다. DB의 조회 커서와 미확보 구간을 사용하며 최신 Snapshot을 덮어쓰지 않는다.
- 현재 저장/API 계약은 [구현된 이력 API](../40-api/history-api.md)를 따른다. [전체 확장 설계](../40-api/indicator-dynamics-api.md)는 draft이며 현재 버전 필드를 임의로 변경하지 않는다.

## 관련 문서

- [현재 계산 규칙](../30-features/market-analysis/index.md)
- [데이터 설계](../50-data/observation-history.md)
- [API 설계](../40-api/indicator-dynamics-api.md)
- [ADR](../80-decisions/ADR-001-indicator-dynamics-before-signal.md)
- [AI 해설 API](../40-api/assistant-api.md)
- [AI 해설 결정](../80-decisions/ADR-012-frozen-read-only-ai-explanation.md)
