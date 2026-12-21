---
title: ADR-001 지표 이력·변화 분석 선행
type: decision
status: active
owner: project
tags: [documentation, decision]
related: [indicator-dynamics]
updated: 2026-09-09
---

# ADR-001 지표 이력·변화 분석을 Signal보다 선행

## 상태

Accepted — 2026-09-09 사용자 논의와 계획 반영 요청에 따른 실행 순서 결정. 세부 수치/스키마는 draft, 구현은 미완료.

같은 날 후속 [ADR-002](ADR-002-correctness-and-observation-first.md)에서 현행 경고 결함 수정과 운영·사전 관찰의 우선순위를 구체화했다. 아래 원결정과 새 변화 규칙의 9F 검증 경계는 유지한다. 실제 저장·시범 설명의 부분 구현 여부는 [현재 상태](../00-overview/current-status.md)를 따른다.

## 배경

같은 VIX/MVRV 값이라도 지나온 경로가 다르다. 일부 지표는 이미 변화를 계산하지만 다른 지표는 현재 수준만 본다. 현재값 확보율이 높아도 이력과 시점 재현성이 충분한 것은 아니다.

## 대안

1. 즉시 Signal 구현: 빠르지만 현재 수준 위주의 거친 환경 판단과 이력 부재를 그대로 이어받음.
2. 모든 지표 변화율을 동일 점수로 합산: 단순하지만 부호·단위·기간 차이와 가격 근거 중복을 왜곡함.
3. 지표별 이력·변화 설명을 먼저 만들고 검증 후 독립 축에 반영: 선택.

## 결정과 이유

9B 저장 → 9C 계산 → 9D 설명 → 9E 검증 → 9F Regime 보강 → 10 Signal 순서로 진행한다. 현재값을 폐기하지 않고 수준과 변화를 함께 제공한다. 계산·시간·근거를 먼저 검증해 이후 Signal이 재사용할 기반을 확보한다.

## 단점과 제한

저장 용량·수집 제약·검증 작업이 늘어나며 Signal 착수가 늦어진다. 과거 이력이 없는 지표는 일정 기간 보류될 수 있다. 이력을 확보해도 예측력을 보장하지 않는다.

## 후속 검증

현재 등급·방향은 설명 단계에서 유지한다. 새 임계값은 근거와 테스트·버전·복귀 경로가 있을 때 반영한다. 고정 주기 예측·유료 서비스·자동 주문은 이번 결정에 포함하지 않는다.

## 관련 문서

- [계획](../00-overview/implementation-plan.md)
- [요구사항](../10-requirements/indicator-dynamics.md)
- [기능 설계](../30-features/market-analysis/indicator-dynamics.md)
- [데이터](../50-data/observation-history.md)
