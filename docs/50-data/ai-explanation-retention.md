---
title: AI 해설 임시 데이터와 보존 경계
type: data
status: active
owner: project
tags: [data, ai, privacy]
related: [ai-explanation-chat]
updated: 2026-09-14
---

# AI 해설 임시 데이터와 보존 경계

## 현재 구현

AI 해설은 PostgreSQL 테이블을 추가하지 않는다. 분석 응답에서 추출한 공개 시장 근거, 사용자 질문, AI 답변, 요청 상태와 접수/완료 시각은 현재 백엔드 프로세스의 제한된 메모리에만 있다. 서버가 재시작되거나 Context가 만료되면 서버 기록은 사라진다. 앱 DB 백업·복원·과거 발행 조회에는 포함되지 않는다. 2026-09-14 시각·닫기 보완도 마이그레이션을 추가하지 않는다.

2026-09-14부터 브라우저 **페이지 메모리**에 계정·분석 범위별 마지막 대화 화면/고정 Context/초안/동의/미확인 요청 ID/질문 관점과 기간을 유지한다. X·ESC, 상위 팝업 닫기, 화면 전환은 이를 지우지 않는다. 서버 만료·조회 오류 뒤에도 이미 받은 답변은 읽기 전용으로 남긴다. localStorage·sessionStorage·IndexedDB·파일에 저장하지 않으며 새로고침·페이지 종료·로그아웃·계정 변경·인증 불일치 때 복원하지 않는다. 이는 영속 대화 저장이나 서버 만료 연장이 아니다. 명시적인 새 분석 시작은 현재 범위의 화면 기록을 교체하며 이전 화면 기록이 다시 열리지 않는다는 확인을 먼저 받는다.

임시 Context에는 로그인 계정 ID를 소유권 확인용으로만 보유한다. 사용자 이름·이메일·비밀번호·Session·CSRF·OpenAI API 키·포트폴리오·거래 계획은 넣지 않는다. OpenAI에는 계정 ID도 보내지 않으며 고정된 공개 시장 근거, 질문, 같은 Context의 최근 완료 대화 최대4쌍만 전송한다.

서버 메모리의15분/30분 만료와 앱 DB 비저장은 외부 OpenAI 처리·보존 정책과 별개다. 요청은 Responses API에 `store:false`를 지정하지만 외부 처리 범위는 [OpenAI 데이터 제어 정책](https://platform.openai.com/docs/models/default-usage-policies-by-endpoint)을 확인한다.

## 계획 데이터와의 구분

[사용자별 AI 대화 요구](../10-requirements/personal-investment.md#51-사용자별-ai-대화)의 `CHAT_SESSION`/`CHAT_MESSAGE`는 아직 구현하지 않았다. 영속 대화가 필요해질 때는 별도 마이그레이션, 삭제/보존 기간, 사용자별 조회, 관리자 접근, 내보내기, Provider 요청 ID·사용량 감사 정책을 먼저 결정한다. 현재 임시 메모리를 과거 투자 판단 기록이나 Signal 이력으로 사용하지 않는다.

[API 계약](../40-api/assistant-api.md) · [ADR-012](../80-decisions/ADR-012-frozen-read-only-ai-explanation.md) · [데이터 목차](index.md)
