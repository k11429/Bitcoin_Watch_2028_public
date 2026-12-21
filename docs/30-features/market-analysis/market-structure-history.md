---
title: 시장 비중·규모 이력 비교 보완
type: feature
status: active
owner: project
tags: [dominance, history, data-quality]
related: [indicator-dynamics, indicator-path]
updated: 2026-09-10
---

# 도미넌스·시장 규모 비교 이력

## 원인과 승인된 수정 범위

2026-09-10 사용자 화면의 ‘비교 이력 부족·불규칙 이력’을 조사했다. 00:35 KST DB에 각 시장 지표 33개, 원천 관측 기간은 9월 9일 01:19:09~9월 10일 00:29:56 KST였다. 현재 자료 수집은 성공했지만 7일·30일 전 값은 실제로 없었다. `IndicatorDynamicsService`는 시장 지표에 항상 `continuous=false`를 넘겨 실제 정기 자료의 충분성과 관계없이 흐름을 `IRREGULAR_HISTORY`로 막고 있었다.

사용자 요청으로 구현하고 00:52~00:53 KST 개발 서버에 적용했다. 기존 7일·30일 비교는 유지하고 1시간·4시간·24시간 비교를 추가한다. 결측을 0으로 바꾸거나 다른 공급자의 분모/자산 범위를 섞어 과거 도미넌스를 만들지 않는다. 흐름 분석은 실제 시간별 대표 관측 22개가 확보됐는지 검사한다. 기존 위험 점수·Regime·Signal·저장된 발행 원문은 바꾸지 않는다.

## 수집·원천 한계

현재 CoinGecko `/global`은 최신 도미넌스·시총·거래대금을 반환한다. Demo 키가 있으면 기존 수집기가 약30분마다 저장한다. 서버 중단 전/후의 실제 관측을 보존하지만 이 경로로 수집 이전7일·30일 도미넌스를 소급 취득할 수는 없다. `/global/market_cap_chart`는 별도 Pro 인증 경로의 시총·거래대금 이력이며 도미넌스 이력을 직접 반환하지 않는다. 이번에 유료 구독·키·외부 공급자·추정 과거값을 추가하지 않는다.

## 비교·흐름 정책

- 비교는 현재 원천 시각에서 각 기간을 뺀 목표 시각 **이전45분 이내**의 실제 관측을 고른다. 실제 비교 시각을 노출하며 미래/목표 이후 값을 선택하지 않는다.
- 현재 원값과 같은 단위·정의·출처·집계 기준만 사용한다. 기준점 부재·시각 충돌·조회 실패·현재 수집 지연을 구분한다.
- 짧은/긴 기준점은 개별 조회하여 최근500개 한도로 장기 기준점이 잘리지 않게 한다.
- 시간별 대표 표본22개(21시간 범위)는 같은45분 허용 범위로 각각 선택하며 중복 표본 재사용·빈칸 보간을 하지 않는다. 해당 표본 수·부족 이유를 안내한다. 장기7일 비교가 없어도 충분한 단기 시간별 자료가 있으면 흐름 계산이 가능하다.
- 흐름은 기존20회 변동폭 중앙값·25% 범위·최근10회 연속/전환 시범 규칙을 재사용한다. 도미넌스 차이는`%p`, 시총·롤링24h 거래대금은`%`다. 시범 관측 설명이며 투자 신호가 아니다.
- 시장 지표의 과거 ‘불규칙 이력’ 표시는 당시 저장 원문으로 남긴다. 새 비교 응답 버전과 시장 표본 정책을 구분한다.

## 검증·관련 문서

신규 서버 9개·화면 4개 회귀 검사를 추가했고 전체 서버 539개·화면 215개 검사와 양쪽 빌드를 통과했다. 계산/조회/결측/미래 배제/45분 경계/시간별 표본 수/단위/현재 품질/기존 규칙 불변/도움말·Vue 렌더링을 검사한다. 실제 7일·30일 축적과 장기 투자 효용은 첫 배포 성공과 구분한다. 최종 실자료 결과와 브라우저 검증 한계는 [현재 현황](../../00-overview/current-status.md)에 기록한다.

구현: [비교 및 기준점](../../../backend/src/main/java/com/bitcoinwatch/market/history/MarketStructureHistory.java), [조회 및 응답](../../../backend/src/main/java/com/bitcoinwatch/market/history/IndicatorDynamicsService.java), [시간별 흐름](../../../backend/src/main/java/com/bitcoinwatch/market/history/IndicatorPathEngine.java), [화면 표시](../../../frontend/src/components/IndicatorChanges.vue). 정책 선택 배경은 [ADR-007](../../80-decisions/ADR-007-market-history-representatives.md)을 따른다.

- [기존 환경 수집](environment-rules.md)
- [기존 흐름 시범 규칙](indicator-path-v01.md)
- [이력 API](../../40-api/history-api.md)
- [현재 global API](https://docs.coingecko.com/reference/crypto-global)
- [시총·거래대금 과거 API](https://docs.coingecko.com/reference/global-market-cap-chart)
