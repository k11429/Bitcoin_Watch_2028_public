---
title: 가상자산 공포·탐욕 참고 지표
type: feature
status: active
owner: market-analysis
tags: [sentiment, history, ui]
related: [regime, indicator-dynamics]
updated: 2026-09-21
---

# 가상자산 공포·탐욕 참고 지표

## 범위와 결정

사용자 승인으로 Alternative.me의 BTC 대상 일별 지수를 독립 참고 영역에 추가한다. VIX를 대체하지 않는다. **Regime·Signal·근거 확보율·세 가격 규칙·백테스트·AI 근거 계약은 변경하지 않는다.** 가격/거래량/도미넌스 중복을 평가하기 전 점수에 합산하지 않는다. 알트 개별 심리, 상승 확률, 자동 매수/매도 신호가 아니다. 구현·실제 배포 결과는 [현재 현황](../../00-overview/current-status.md)을 따른다.

CoinMarketCap 등 다른 제공자의 동명 지수와 섞지 않는다. 앱이 외부 지수를 재산출하지 않으며 원천의 `value_classification`을 번역한다. 공식 방법론에 설문 중단이 명시되어 있으므로 미확인 가중치 재배분을 추정하지 않는다.

## 수집·저장·중단 복구

- 공식 [정의·API·출처 표시 조건](https://alternative.me/crypto/fear-and-greed-index/), 조회 `https://api.alternative.me/fng/?limit=366&format=json`. 별도 키 없이 공개 조회하며 화면 점수 옆에 출처 링크를 유지한다.
- `CRYPTO_SENTIMENT_ENABLED` 기본 true. 기존 market-data/environment enabled도 함께 존중한다. 테스트에서 market-data를 끄면 실제 외부 호출하지 않는다.
- 시작 시 마지막 저장 Snapshot 복원 후 원천 최근 최대366개 일별 자료를 요청한다. 성공6시간, 실패15분 재시도. 페이지 조회는 외부 API를 호출하지 않는다.
- 중단 후 동일 범위를 재조회하여 누락 이력을 보충한다. 제공하지 않는 날짜를 복원/보간하지 않는다. 366개 범위 밖의 장기 공백 자동 복구는 이번 범위가 아니다.
- [V17](../../../backend/src/main/resources/db/migration/V17__register_crypto_sentiment.sql)은 기존 V5 장부에 `ALTERNATIVE_ME` 수집기 하나만 등록한다. 기존 자료 삭제/스키마 재작성 없음.
- 기존 `market_collection_state/run/observation_version/collection_observation` 재사용. metric=`FEAR_GREED`, market=`BTC`, unit=`points`, definition=`alternative-fng-v1`, basis=`daily-provider-timestamp`.
- 동일 날짜/동일 값은 멱등, 값 정정은 버전 추가. 실행·수치·복원 Snapshot은 한 트랜잭션으로 저장한 뒤 메모리에 공개한다. 저장 실패 시 미저장 새 값을 사용하지 않는다.
- 과거 점수 최초 수신은 현재 실제 수신 시각이며 소급하지 않는다. API timestamp는 원천 기준 시각으로 보관하고 확인되지 않은 최초 공개시각 `published_at`은 NULL. `historicalReplayEligible=false` 유지.
- 이 수집기의 상태/시각/오류는 전용 패널과 기존 수집 상태 장부에서 확인한다. 기존 8개 수집기의 품질 집계와 기존 복구 커서 목록에 자동 편입하지 않는다.

## 계산·자료 품질

- 정수0~100, 알려진5개 원천 분류, 실제 수신 이하 timestamp, UTC 날짜 중복 없음, 1~366개를 검증한다. 원천 오류·잘못된 응답은 이전 저장값 유지+ERROR로 분리한다.
- 최신 원천 기준이48시간 초과 또는 실제 수신이12시간 초과하면 STALE. 이 기준은 앱 표시 정책이며 제공자의 SLA가 아니다. DISABLED/WAITING/ERROR를 정상으로 표시하지 않는다.
- 변화량=`최신 점수 − 정확히 1/7/30일 전 UTC 날짜 점수`. 단위 **점**, 퍼센트/퍼센트포인트 아님. 근접 날짜로 대체하지 않고 기준점 부재는 MISSING_BASELINE.
- 7/30일 평균은 최신 날짜 포함 각각 연속7/30일 전체가 있을 때만 계산한다. 양 끝 변화량은 중간 날짜의 연속성을 보증하지 않는다.
- 지연/오류/비활성 시 최신 해석·변화·평균은 보류. 마지막 저장 점수·과거 차트는 명확히 이전 자료로 표시한다.

## API와 화면

- 로그인 전용 GET `/api/v1/market/crypto-sentiment`. 인증 전401. 버전 `crypto-sentiment-v1`, provider/source/market, status, asOf, latest(value/classification/at), receivedAt/lastAttemptAt/nextAttemptAt/error, availableDays/historyFrom, changes(1/7/30), average7d/30d, history(최근31일), includedInRegime=false, historicalReplayEligible=false.
- `availableDays`는 마지막 성공 원천 응답의 실제 표본 수이며 전체 DB 행수/일간 수집 성공률이 아니다.
- 환경 요약 아래 독립 한 줄. 누르면 현재 점수·3구간 비교·30일 막대·평균·원천/수신/시도/예정 시각·문단 설명 팝업을 연다. 출처는 요약/상세 모두 표시한다.
- 원천 날짜별 표는 UTC, 사용자가 보는 시각은 KST. 비어 있는 차트 날짜를 이어 그리거나0점으로 만들지 않는다.
- 팝업은 연 순간 응답에 고정, X/Escape로 닫기, 배경 클릭으로 닫지 않는다. 브라우저는60초마다 저장 응답만 확인한다.

## 검증과 후속

자동 검사: 날짜 정렬/중복/미래/범위/원천 오류, 비교 기준 부재, 0·100점, 양·음 변화, 평균 누락, 시간 경계, 인증, DB 멱등/정정/수신시각, 복원/6h 간격/15m 재시도/저장 실패. 화면 타입·전체 회귀와 실제 원천/운영 DB 검사는 현재 현황에 결과를 분리 기록한다.

후속: 장기 운영·보존 용량·실제 장기 중단 복구·개별 알트 심리와 구분한 해석 검증. Regime 반영 전 기존 근거 중복, 미사용 기간, 당시 실제 가용 시각을 검증해야 한다. 이번 수집 구현을 투자 성능 검증 완료로 간주하지 않는다.
