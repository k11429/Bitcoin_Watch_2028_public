---
title: 지표 변화 API 확장 초안
type: api
status: draft
owner: backend
tags: [documentation, api]
related: [indicator-dynamics]
updated: 2026-09-09
---

# 지표 변화 API 확장 초안

전체 목표 계약의 초안이다. 첫 버전의 실제 URL·필드·조회 한도는 [현재 이력 API](history-api.md)를 따른다. 아래 목표 중 장기 백분위·과거 판단 재현 등은 아직 제공하지 않는다.

## 응답 후보

- 지표/시장/공급자/단위/규칙 버전, 평가 시각.
- 현재값과 관측 기간, 비교 기준값과 기간, 표본 수.
- 분석 기간별 방향·차이·변화율(적합한 경우만)·강도·지속성.
- 현재값 품질과 이력 품질, 계산 불가 사유.
- 설명과 원천 관측 ID, 현재 Regime 판단 반영 여부.
- 장기 백분위와 기준 기간은 충분한 자료가 있을 때만 제공.

## 호환성과 오류

- 기존 environment/derivatives/regime 계약을 보존하고 추가 필드 또는 별도 조회 경로를 검토한다.
- 계산 불가 값은 null과 사유를 제공한다. 0·횡보·안전으로 대체하지 않는다.
- 로그인 필요. 기간·지표·공급자 입력은 허용 목록과 범위 제한으로 검증한다.
- 조회는 외부 수집을 실행하지 않는다. 과도한 이력 응답은 한도/페이지네이션을 적용한다.
- 과거 평가 API는 시점 가용성 검증 전 공개하지 않는다. 역사 관측 조회와 당시 판단 재현은 다른 기능이다.

## 검증

기존 소비자 호환, 인증, 잘못된 기간, 최대 한도, 빈 이력, 부분 이력, 오류 상태, 미래시각·정정값 제외, 근거 ID 일치 테스트.

- [기능](../30-features/market-analysis/indicator-dynamics.md)
- [데이터](../50-data/observation-history.md)
- [UI](../60-ui/indicator-dynamics.md)
- [API 목차](index.md)
