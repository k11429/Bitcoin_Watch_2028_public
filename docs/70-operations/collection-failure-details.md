---
title: 수집 실패 상세와 후속 저장 성공
type: operation
status: active
owner: project
tags: [collection, failure, operations, IR-05, IR-08]
related: [indicator-collection-quality, funding-quote-executions]
updated: 2026-09-11
---

# 실패 횟수에서 실제 기록 확인으로

수집 품질 화면의 후속 개발로 지표별 최근 실패 시각과 이후 저장 성공을 제공한다. v3에서 최근24시간·8개 항목으로 처음 구현했고, v4는 [현재 집계](indicator-collection-quality.md)의 24시간·7일 선택 범위 안에서 같은 판정을 유지한다. 새 수집/DB 스키마/분석 배점/개인 확인 기준 쓰기는 없다. [ADR-010](../80-decisions/ADR-010-following-collection-success.md)에 후속 성공 판정 범위를 둔다.

## 표시·의미

- 각 지표의 ‘실패 기록 N회 · 이후 성공 여부’를 펼친다. 실패가 없으면 상세 영역을 만들지 않으며 현재 미해결 저장 오류 표시는 별도로 유지한다.
- 최근 완료된 실패5개까지 원천 조회 실패/저장 실패, 시도 시작·실패 결과 기록 시각을 KST로 보여준다. 나머지는 전체 실패 횟수에 포함하고 생략 개수를 알린다.
- 실패 완료 뒤 새로 시작한 같은 수집기의 성공 중 가장 먼저 완료된 기록을 ‘이후 저장 성공 확인’으로 제공한다. 후속 시도 시작·성공 결과 기록 시각을 함께 표시한다.
- 실패와 겹쳐 실행됐거나 시작 시각이 실패 완료와 같은 요청, 다른 수집기, 같은 시작/완료 시각에 실패 결과가 함께 있는 성공은 연결하지 않는다.
- 집계 시각까지 해당 성공이 없으면 ‘집계 구간 내 후속 성공 미확인’이다. 현재도 장애 중이라고 단정하지 않는다. 반대로 과거 후속 성공이 있어도 이후 다시 실패하거나 현재 저장 오류가 남아 있을 수 있다.
- 여러 실패에 동일한 후속 성공이 연결될 수 있다. 실패 실행을 장애 사건 하나로 병합하거나 반복 실패 횟수를 장애 횟수로 표현하지 않는다.
- 원천 실패는 응답 수신·해석/검증, 저장 실패는 저장 처리 단계의 구분이다. 예외 원문·HTTP코드가 없는 장부에서 통신 장애·호출 제한 등 세부 원인을 추정하지 않는다. 도움말에 한계를 명시한다.

이후 성공은 수집 결과의 저장 성공이지 지표 신선도·비교 이력·Funding 주기·실제 장애 원인 해소의 증명이 아니다. 자동 복구를 실행하거나 성공이 나타날 때까지 추가 조회하지 않는다.

## API·시간·한도

`GET /api/v1/market/history/collection-quality`의 실패 상세는 v3에서 추가됐고 현재 `collection-quality-v4`에도 유지된다. 각 row의 `failureDetails={total,limit:5,omitted,items}`에서 total은 같은 row의 원천 실패+저장 실패이고 items는 선택 범위의 최근 `min(total,5)`개다.

items: `id/attemptedAt/completedAt/status/followingSuccess`. id는 실제 저장 실행 ID, status는 SOURCE_ERROR/STORAGE_ERROR다. `followingSuccess`는 null 또는 `{id,attemptedAt,completedAt}`이며 같은 조회 범위에 포함된 성공 실행이다. 실패 정렬은 완료 내림차순→시도 내림차순→ID 오름차순, 후속 성공 선택은 완료→시도→ID 오름차순이다.

기존 조회의 단일 읽기 트랜잭션에서 얻은 V5/V13 실행만 사용한다. 미래 완료·조회 범위 밖 기록은 연결하지 않는다. 한도를 초과하면 일부 실패를 정상처럼 반환하지 않고 기존503으로 보류한다. 조회마다 실패 전용 DB 요청이나 외부 API를 추가하지 않는다.

화면은 v1/v2도 읽되 실패 상세 미제공과 실패0회를 구분한다. v3/v4에는 상세가 필수이며 행 합계·상태·ID·목록 한도·정렬·시간/중복 관계를 검증한다. DB의 마이크로초를 유지해 같은 밀리초 안의 앞뒤 순서를 반올림하지 않는다. 잘못된 응답은 현재 정상 화면으로 남기지 않는다.

## 코드·검증

[집계](../../backend/src/main/java/com/bitcoinwatch/market/history/CollectionQualityService.java), [응답 검증·설명](../../frontend/src/collectionQuality.ts), [접힌 화면](../../frontend/src/components/IndicatorCollectionQuality.vue)을 수정했다. 서버 단위/인증 API와 Vue SSR 테스트에서 후속 성공·겹침·다른 원천·동시 결과 충돌·뒤이은 재실패·최신5개·시각 정밀도·현재 오류 분리·구형 응답을 검사한다. 전체 회귀/실제 적용 결과는 [현재 현황](../00-overview/current-status.md)에 둔다.

실제 인증 브라우저·장기 장애/가동률·투자 효용은 별도 검증이다. 이 화면의 자동 테스트를 운영 시험 전체 통과로 확대하지 않는다.

2026-09-10 결과: 신규 서버8개·화면8개를 포함한 전체571/237개 테스트와 양쪽 빌드 통과. 02:46~02:48 KST DB/JAR 백업 후 새 서버를 적용했고 Health UP·변경 화면 모듈200·비로그인 집계401·V13 유지·기존 계정/확인 기준/과거 발행 표본 해시 보존을 확인했다. 실제 DB의 과거 원천 실패3개에는 각각 동일 수집기의 이후 성공이 있었다. 실제 로그인 화면 조작이나 장애 원인 해소 검증과 구분한다. 실행/백업/로그와 시각은 현재 현황을 따른다.

[운영 목차](index.md) · [예상치 실행 저장](../50-data/funding-quote-executions.md)
