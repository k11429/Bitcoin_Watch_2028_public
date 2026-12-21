---
title: 정산 전 Funding 실행 장부를 별도로 보존
type: decision
status: active
owner: project
tags: [decision, funding, collection, persistence]
related: [ADR-008, derivatives-multi-window, indicator-collection-quality]
updated: 2026-09-10
---

# ADR-009 예상치 실행과 정산 수집을 분리

결정 상태: Accepted. 사용자의 다음 개발 요청에 따라 ADR-008에서 제외했던 정산 전 Funding 예상치 실행 이력을 보완한다.

## 배경·대안

V12는 요율 관측과 마지막 수집 결과만 보관하므로 과거 실패를 알 수 없다. 기존 관측 개수를 성공 실행 수로 간주하면 동일 원천 응답 반복·실패·중단이 사라진다. V5의 Binance/Bybit 정산 Funding·OI 실행에 합치면 서로 다른 수집 과정의 상태/횟수가 혼합된다.

## 결정·이유

V13에 예상치 실행 전용 테이블을 추가하고 실제 완료된 시도부터 보존한다. 성공은 요율/상태/실행을 원자적으로 저장하고 실패는 같은 실행 ID로 별도 실패 저장을 시도한다. 이미 커밋된 실행 ID는 바꾸거나 추가 집계하지 않는다. 수집 품질 응답 v2에 별도 2행을 추가하고 화면은 기존 v1 6행과 새 v2 8행을 각각 검증한다. 이전 예상치로 실행을 소급 생성하지 않는다.

## 단점·후속 검증

테이블/인덱스와 성공 시 추가 INSERT가 필요하다. 이 장부도 DB 중단 동안의 미저장 실패·실행 전 프로세스 중단을 모두 알 수 없고, 완료 시각은 결과 저장 시의 서버 시각이지 외부 확인/커밋 ACK 타임스탬프가 아니다. 현재 프로세스 저장 오류를 별도 표시하되 실제 가동률로 확대하지 않는다. 수집 주기·보존 기간·Regime/Signal은 유지한다. 실제 정산 주기 검증과 장기 이력 축적은 별도다.

[데이터·원자성·검증](../50-data/funding-quote-executions.md) · [이전 범위 결정](ADR-008-recorded-collection-counts.md)
