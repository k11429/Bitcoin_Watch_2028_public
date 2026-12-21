---
title: Zone·Funding 경고 정확성 보완
type: feature
status: active
owner: project
tags: [regime, derivatives, zone, correctness]
related: [investment-review, indicator-dynamics]
updated: 2026-09-09
---

# Zone·Funding 경고 정확성 보완

[리뷰 반영 개선 계획](../../00-overview/investment-improvement-plan-2026-09-09.md)의 IR-01~03 구현 기록이다. 현재 코드·최종 검증 상태는 [현재 현황](../../00-overview/current-status.md)을 따른다. 투자 성과 검증이나 새 지표·Signal 구현은 이번 범위가 아니다.

## 바뀐 동작

| 항목 | 이전 문제 | 보완한 계약 |
| --- | --- | --- |
| IR-01 Zone | 최근 마감된 캔들의 종가 기준 가까운 후보 필터가 이미 이탈/돌파한 구간을 제외 | 가까운 후보는 유지하고 고정 경계의 별도 사건 장부·API·작은 상세 팝업 제공 |
| IR-02 Funding 경고 | 먼저 선택한 가격·OI 패턴에 독립 Funding 극단 경고가 가려짐 | 가격·OI 패턴과 구조화한 위험 경고 목록을 함께 반환하고 종합 위험은 최대 수준으로 결합 |
| IR-03 주기·누락 | 인접 정산의 긴 간격을 실제 주기로 간주해 원값을 축소 환산 | 원천 주기의 적용 근거와 연속 정산을 공통 정책으로 대조; 미확인 구간의 환산·경고·흐름만 보류 |

## 파생·종합 응답

- `derivatives-v1.1`: 기존 `state` 요약을 보존하면서 Provider별 `priceOiState`, `priceOiQuality`, `fundingQuality`, `riskSignals`를 추가했다.
- 위험 경고는 `id/code/severity/observedAt/evidenceIds`를 가진다. `LONG_CROWDING`, `SHORT_CROWDING`, `DELEVERAGING`, `POSITIVE_FUNDING_EXTREME`, `NEGATIVE_FUNDING_EXTREME`를 구분한다.
- 가격·OI 패턴과 Funding 경고가 함께 나타날 수 있다. 같은 원천으로 쏠림·극단 경고가 동시에 나와도 위험 점수를 더하지 않는다. 기존 ±0.5% 가격·±1% OI·±0.03%/8h Funding 임계값은 바꾸지 않았다.
- 가격·OI와 Funding은 독립 품질을 가진다. 한쪽만 유효하면 Provider `PARTIAL`, 유효한 쪽의 분석을 유지한다. 파생 확보율은 두 거래소 × 두 근거 묶음에 각각 25%를 부여한다. 통계적 정확도나 성공확률이 아니다.
- `composite-regime-v1.1`: 독립 경고마다 근거를 남기고 실제 값·신선도·개별 품질을 확인한 뒤 위험의 최대 수준을 선택한다. `HIGH/CAUTION` 경고는 다른 근거 누락 때문에 지우지 않는다.
- 유효 경고가 없지만 위험 자료가 일부 미확인인 경우 `PARTIAL_UNKNOWN`(일부 위험 자료 미확인), 위험 자료가 전혀 없으면 `UNKNOWN`이다. 필요한 위험 자료가 모두 유효할 때만 `NO_ELEVATED_FLAG`를 사용하며 이 역시 안전을 뜻하지 않는다.
- 가격 추세 점수·방향은 변경하지 않았고 `indicator-dynamics-v1.2` / `indicator-path-v0.2-experimental`은 계속 설명 전용(`appliedToRegime=false`)이다.

## 데이터와 재시작

- [Zone 사건](zone-events.md)은 Flyway V7의 추가 장부를 사용한다. 기존 계정·캔들·V5/V6 이력 테이블을 초기화하지 않는다.
- Funding 주기 출처·수신/관측 범위는 기존 Snapshot JSON과 관측 장부에 보존한다. 주기 메타데이터를 새로 받았다고 그 이전 역사 전체에 적용하지 않는다.
- 이전 수집/저장 실패는 주기 관측의 연속 범위를 끊는다. 재성공해도 과거 구간은 보존하고 새 범위를 시작한다.
- 현재 Funding 경고와 변화/path는 같은 실제 수신 Snapshot의 정밀 원값·당시 이력 버전을 기준으로 정렬한다. 이후 과거 보충이 수정한 값을 현재 경고와 섞지 않는다.
- 이전 Snapshot JSON에 새 품질/경고 필드가 없어도 읽을 수 있다. 없는 품질은 `LEGACY_UNVERIFIED`, 경고 목록은 비어 있으며 새로운 정책의 정상 근거로 자동 승격하지 않는다. 이전 규칙 버전·저장 결과를 새 결과로 덮어쓰지 않는다.

## 화면과 운영상 주의

- Zone 사건은 저장된 마감 캔들을 재구성한 결과이며 현재 가까운 후보와 별개다. 발생 시각·자료 수신시각·장부 최초 기록시각은 다르다. 현재는 조회 시 장부를 평가하며 상시 사건 알림·사용자 마지막 확인 기능은 포함하지 않는다.
- Funding 원값·유효한 가격/OI는 유지한다. 주기를 확인하지 못하면 환산/경고 판단의 보류 사유를 표시하고, 종합 요약에서도 자료 미확인을 정상으로 해석하지 않는다.
- 처음 적용하면 기존 Funding 자료에 주기 메타데이터가 없으므로 환산·변화·흐름이 보류될 수 있다. Bybit도 현재 메타를 관측하기 시작한 뒤 실제 연속 정산 구간의 근거가 필요하다.
- Binance의 조회 경로는 조정 계약 목록이다. BTCUSDT 정보가 없으면 8시간으로 추측하지 않는다. 이 경우 보류가 계속될 수 있으며, 별도 검증된 원천/기본 주기 정책 확보는 후속이다. 과거 환산값이 즉시 모두 복원된다고 보장하지 않는다.
- 운영 품질·사용성·지표별 투자 효용 및 신규 변화 배점 승격은 여전히 [9E~9F 검증](../../70-operations/investment-validation-plan.md) 범위다.

## 검증 범위와 복귀

Zone 이탈/돌파 대칭·진행 중인 캔들/누락·재진입·롤링창·재시작/동시 요청, Funding 독립 경고·정수배 정산 누락·실제 주기 변경·미래/지연/정정/메타 미확보, API 인증·직렬화·구형 입력 읽기를 회귀 테스트로 다룬다. 최종 실행 수와 실서버 확인은 현재 현황에 별도로 남긴다.

실행 파일 교체 전에 PostgreSQL 백업을 남긴다. V7은 추가 테이블이므로 구 실행 파일로 복귀할 때 자동으로 삭제하지 않는다. 이전 결과는 그 규칙 버전으로 보존하며 DB 복원·테이블 삭제는 별도 판단 없이 수행하지 않는다. Windows에서 실행 중인 JAR을 재패키징하지 않도록 `-Dapi.artifact.name=...`으로 별도 실행 파일명을 지정할 수 있다.

[파생 계산 규칙](derivatives-rules.md) · [종합 계산 규칙](composite-regime-rules.md) · [시장 분석 목차](index.md)
