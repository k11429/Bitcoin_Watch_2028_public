---
title: 지표 이력·변화 분석 요구사항
type: requirement
status: active
owner: project
tags: [documentation, requirement]
related: [indicator-dynamics]
updated: 2026-09-09
---

# 지표 이력·변화 분석 요구사항

2026-09-09 사용자 논의에 따른 추가 요구. 9B 저장/자동 보충과 9C~9D 환경·파생 변화/흐름 첫 버전은 부분 구현했다. 시범 설명 수치는 정해졌지만 실증 검증 및 9F Regime 배점 반영은 미완료다. [현재 상태](../00-overview/current-status.md)와 전체 목표를 구분한다.

- DYN-01: 현재 수준·변화 방향·강도·지속성·비교 기간을 구분한다.
- DYN-02: 모든 지표에 동일한 기간/계산식을 강제하지 않는다. 이미 구현된 MA 기울기·OI 1h·활동 7일 비교는 재사용한다.
- DYN-03: 현재값 정상과 이력 충분을 구분한다. 이력 부족·누락·지연을 중립으로 표시하지 않는다.
- DYN-04: 공급자·단위·관측 기간·수신 시각·가능한 공개 시각·정정 버전을 보존한다.
- DYN-05: 도미넌스/시총/거래대금을 순유입으로, 활동 주소를 사람 수로 해석하지 않는다.
- DYN-06: 같은 최종값의 반대 경로와 단기/중기 상충을 설명한다.
- DYN-07: 설명 전용 단계와 종합 판단 반영 단계를 분리한다. 새 변화 규칙은 검증 전 기존 위험/방향 배점에 반영하지 않는다. 현행 경고 누락·품질 결함 수정은 별도 회귀/버전 검증과 함께 먼저 처리한다.
- DYN-08: 당시 알 수 없던 역수집 데이터가 과거 Signal 검증에 섞이지 않도록 한다.
- DYN-09: 화면은 한 줄 요약과 상세 팝업을 사용한다. 상시 대형 설명 영역을 추가하지 않는다.
- DYN-10: 이력 저장·재현·변화 분석 검증을 Signal의 선행조건으로 둔다. 자동 주문·유료 서비스 추가는 제외한다.
- DYN-11: Funding 정산 주기·누락 품질을 현재 판단과 변화/흐름에서 일관되게 적용한다. 불확실한 주기로 환산한 값을 정상 근거로 쓰지 않는다.
- DYN-12: 재계산한 과거 경로와 당시 실제 발행한 판단/전환을 구분해 기록한다. 평가 설계와 사전 관찰은 Signal/AI 구현을 기다리지 않는다.

## 추적

[9B~9F 실행 계획](../00-overview/implementation-plan.md) → [기능 설계](../30-features/market-analysis/indicator-dynamics.md) → [데이터](../50-data/observation-history.md) / [API](../40-api/indicator-dynamics-api.md) / [UI](../60-ui/indicator-dynamics.md)

[ADR](../80-decisions/ADR-001-indicator-dynamics-before-signal.md)에 대안과 이유를 기록한다.

[리뷰 반영 IR-01~08](../00-overview/investment-improvement-plan-2026-09-09.md)에 후속 우선순위·수용 기준을, [ADR-002](../80-decisions/ADR-002-correctness-and-observation-first.md)에 순서 보완 이유를 둔다.
