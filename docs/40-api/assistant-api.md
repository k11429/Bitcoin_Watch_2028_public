---
title: AI 해설 API
type: api
status: active
owner: project
tags: [api, ai, security]
related: [ai-explanation-chat]
updated: 2026-09-14
---

# AI 해설 API

모든 경로는 Session 로그인이 필요하고 `Cache-Control: no-store`를 반환한다. AI API는 userId를 요청 값으로 받지 않는다.

## 분석 응답의 Context 헤더

다음 실제 성공 응답에 서버가 `X-Explanation-Context: <UUID>`를 선택적으로 추가한다.

- `GET /api/v1/market/indicators`
- `GET /api/v1/market/structure`
- `GET /api/v1/market/timing` → `RULE_COMPARISON`
- `GET /api/v1/market/regime`
- `GET /api/v1/market/signal`
- `GET /api/me/watchlist/signal`

헤더가 없더라도 원래 시장 응답은 정상이다. 메모리 한도·지원하지 않는 응답·설명 Context 변환 실패가 시장 API를 실패시키지 않는다. ID는 서버가 실제 반환한 분석과 현재 로그인 계정을 연결할 뿐 인증 토큰이 아니다.

## Context 조회

`RULE_COMPARISON`은 실제 `TimingService.Feed` 응답 하나의 기존 추세·신규 시점 결과를 4시간·일간·주간 전체로 보관한다. 선택 주기의 전체 추세 점수, 신규 실제 상태·진입/축소/제한 전 점수·상위 방향·지표·대기 사유·자료 시각을 포함한다. 브라우저가 별도로 점수를 보내거나 서버가 다른 시점 분석을 재조회해 합치지 않는다. 기존 80개 근거·40,000자 제한을 유지한다.

```http
GET /api/me/assistant/contexts/{contextId}
X-Assistant-Account: 41
```

Query parameter는 허용하지 않는다. 헤더 값은 브라우저가 알고 있는 로그인 계정 ID의 교차 탭 확인값이며 서버 Session 주체와 같아야 한다. 다른 사용자 Context는 존재 여부를 드러내지 않고 `404 CONTEXT_UNAVAILABLE`, Session과 헤더가 다르면 `412 ACCOUNT_CHANGED`다.

응답 주요 필드:

- `id`, `accountId`, `expiresAt`
- `configured`, `provider`, `model`, `maxQuestions`
- `context.kind/title/market/timeframe/asOf/ruleVersion`
- `context.facts[]`: 서버 근거 `id/label/text`
- `context.guides[]`: 점수 구분·계산·한계
- `turns[]`: `requestId/question/answer/evidenceIds/status/errorCode/createdAt/requestedAt/completedAt`

시각 계약(2026-09-14): 서버 Clock의 UTC ISO 시각이다. `requestedAt`은 질문 접수 때 한 번 기록하고 고정한다. `completedAt`은 `PENDING`에서 null, `COMPLETED/FAILED`에서 답변/오류 완료 시각이다. 기존 호환 필드 `createdAt`은 접수 중에는 `requestedAt`, 완료 뒤에는 `completedAt`과 같은 **현재 상태 시각**을 유지한다. 조회·같은 requestId 재조회로 시각을 바꾸지 않으며 질문 재전송으로 시간을 생성하지 않는다. `context.asOf`는 별도의 분석 기준 시각이다. 요청 본문에 클라이언트 시각을 추가하지 않고 Provider 전송 형식도 바꾸지 않는다.

화면은 구버전 응답도 읽되, 새 필드가 하나라도 있으면 쌍·상태·완료 순서·기존 createdAt과의 일치까지 검사한다. 구버전 완료 기록의 질문 접수 시각을 추정하지 않는다. 실제 실행 서버 적용 여부는 [현재 현황](../00-overview/current-status.md)을 따른다.

## 질문

두 규칙 대화의 질문에는 `[질문 기준: 일간 (1d) · 두 규칙 비교]`처럼 화면에 공개된 관점·기간 접두어가 붙는다. 1,200자 제한은 접두어를 포함하며 아래 세 필드 계약은 동일하다. 이 값은 질문 관점을 지정할 뿐 분석 근거나 개인 보유 정보를 추가하지 않는다. 전체 고정 근거가 전송됨을 동의 문구로 안내한다.

```http
POST /api/me/assistant/contexts/{contextId}/messages
X-Assistant-Account: 41
X-CSRF-TOKEN: ...
Content-Type: application/json

{
  "requestId": "d26b274a-b410-49bb-bf11-02b2a3a89ad4",
  "question": "제한 전 소계와 최종 점수가 왜 달라?",
  "consent": true
}
```

정확히 세 필드만 허용한다. 질문은 공백 제외1~1,200자, 본문은 최대8KiB다. `requestId`는 소문자 UUID 형식이고 같은 Context의 같은 ID를 재사용하면 저장된 `PENDING/COMPLETED/FAILED` 결과만 반환한다. 같은 ID로 다른 질문을 보내면 `409 REQUEST_CONFLICT`다.

외부 호출 실패·답변 거절·잘못된 근거 연결은 HTTP 성공 응답의 `FAILED` turn으로 남겨 상태 조회가 가능하게 한다. 네트워크 결과가 불확실할 때 서버와 화면은 자동 재호출하지 않는다. 요청 자체가 잘못됐거나 권한·한도·Context에 문제가 있으면4xx/5xx와 `{code,message}`를 반환한다.

대표 오류:

- `CONSENT_REQUIRED`, `INVALID_QUESTION`, `SECRET_IN_QUESTION`, `REQUEST_TOO_LARGE`, `INVALID_REQUEST`
- `ACCOUNT_REQUIRED`, `ACCOUNT_CHANGED`, `UNAUTHENTICATED`, `CONTEXT_UNAVAILABLE`
- `NOT_CONFIGURED`, `BUSY`, `USAGE_LIMIT`, `QUESTION_LIMIT`, `CONVERSATION_LIMIT`
- turn의 `ANSWER_REFUSED`, `PROVIDER_UNAVAILABLE`, `ANSWER_UNAVAILABLE`, `MISSING_EVIDENCE`, `INVALID_EVIDENCE`

시장/계정/점수/근거는 POST 본문으로 받지 않는다. 서버가 고정 Context에서만 제공한다. 현재 버전에는 임의 URL·SQL·파일·주문·포트폴리오·브라우저 제어 Tool이 없다.

[기능 설명](../30-features/ai-explanation-chat.md) · [인증 API](auth-api.md) · [API 목차](index.md)
