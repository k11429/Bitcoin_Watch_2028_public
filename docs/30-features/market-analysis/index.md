---
title: 시장 분석 목차
type: feature
status: active
owner: project
tags: [documentation]
related: []
updated: 2026-09-23
---

# 시장 분석

## 현재 실행 규칙

- [시장 국면·수급 추적 v2](market-regime-tracking.md) — 체결/청산 수집·독립 국면 조건·앱 내 알림·AI 해설·사후 관측, 외부 자동 수집/FCM/장기 성능 검증은 별도

- [가상자산 공포·탐욕 참고](crypto-sentiment.md) — BTC 일별 심리, 366개 이력 보충·변화 설명, 기존 점수 미반영

- [추세 상태](trend-rules.md)
- [업비트 마감 캔들 REST 재확인](upbit-candle-close-verification.md)
- [하루·이틀·일주일 중단 후 캔들 이력 복구](candle-downtime-recovery.md)
- [방향 점수·실제 변화 크기·자료 충분성](trend-explanation-v21.md)
- [지지 이탈·저항 돌파 사건](zone-events.md)
- [파생환경](derivatives-rules.md)
- [OI·Funding 구간별 변화](derivatives-multi-window.md) — 6개 창, 정산 전/완료 분리. 개발 서버 적용·장기 축적 별도
- [거시·시장·온체인](environment-rules.md)
- [도미넌스·시장 규모 비교 이력](market-structure-history.md) — 다섯 구간 비교, 시간별 실제 표본 검사, 장기 기준점 부재 구분
- [종합 BTC Regime](composite-regime-rules.md)
- [Zone·Funding 경고 정확성 보완(IR-01~03)](risk-corrections-v11.md)
- [관측 이력·변화 설명 첫 버전](history-and-dynamics-v1.md)
- [서버 중단 구간 자동 보충](history-recovery.md)
- [OI 7일 비교용 최근8일 자료 보충](oi-comparison-backfill.md) — 기존 커서를 유지하고 실제 빈 구간만 추가 수집
- [Funding 정산 이력 자동 보충·주기 확인](funding-history-recovery.md) — 개발 서버 첫 적용, 과거 주기 검증은 별도
- [변화 강도·지속성·전환 시범 규칙](indicator-path-v01.md)
- [당시 판단의 공용 발행 기록(IR-06)](analysis-publications.md)
- [마지막 확인 이후 변화와 앱 내 안내(IR-07)](market-updates.md) — 첫 범위 개발 서버 적용, 실사용 검증 별도

## 전체 목표·후속 보완 설계

- [고래 이동·뉴스·SNS·밈 정보 추후 도입](market-intelligence-backlog.md) — 착수 대기 중인 참고 자료 후보
- [지표 이력·변화 분석](indicator-dynamics.md)
- [데이터 저장](../../50-data/observation-history.md)
- [API 확장](../../40-api/indicator-dynamics-api.md)
- [UI 표현](../../60-ui/indicator-dynamics.md)
- [선행 구현 결정](../../80-decisions/ADR-001-indicator-dynamics-before-signal.md)
- [전체 문서](../../README.md)
