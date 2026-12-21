---
title: 브라우저 스트림 Origin 불일치
type: troubleshooting
status: active
owner: project
tags: [documentation, troubleshooting]
related: [indicator-dynamics]
updated: 2026-09-09
---

# 브라우저 스트림 Origin 불일치

## 증상과 영향

브라우저 스트림이 계속 자동 재연결 상태로 표시됐다. 거래소 수집은 정상이고 REST 예비 조회가 시세를 갱신해 연결 실패가 가려졌다.

## 원인과 확인 기록

Vite 프록시를 거친 Backend 주소(8080)와 브라우저 Origin(127.0.0.1:5173)이 달라 WebSocket 연결이 403으로 거절됐다. 동일 출처 8080은 101로 연결됨을 확인했다. 이 기록은 이전 수정 당시 검증이며 이번 문서 정리의 재시험 결과가 아니다.

## 적용한 해결

MARKET_WEBSOCKET_ALLOWED_ORIGINS에 로컬 화면의 정확한 Origin을 등록하고 Java 프로세스에 주입했다. 기본값은 동일 출처 전용이며 wildcard 허용을 사용하지 않는다. Session 인증은 유지한다.

## 재발 방지

정상 Origin 101, 외부 Origin 403, 미로그인 401 검증을 유지한다. 배포 주소 변경 시 정확한 Origin을 갱신한다. 거래소 수집과 브라우저 스트림 상태를 구분하고 REST 대체 조회 중임을 표시한다.

- [실행 설정](../70-operations/local-development.md)
- [시장 API](../40-api/market-api.md)
