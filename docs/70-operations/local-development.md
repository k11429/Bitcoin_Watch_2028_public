---
title: 로컬 실행
type: operation
status: active
owner: project
tags: [documentation, operation]
related: [indicator-dynamics]
updated: 2026-09-10
---

# 로컬 실행

현재 개발 서버는 PostgreSQL 프로필을 사용한다. H2 예시는 일회성 확인 전용이며 실제 계정 보존 환경과 다르다. 아래 상대 경로는 프로젝트 루트에서 시작한다. 실행·검증 기록은 [현재 현황](../00-overview/current-status.md)에 둔다.

이미 설치·설정·빌드가 준비된 Windows PC에서는 프로젝트 루트의 `start-app.cmd`, `stop-app.cmd`, `app-status.cmd`로 화면 서버와 백엔드를 함께 관리할 수 있다. PostgreSQL은 별도로 유지한다. [사용 방법·종료 방식·미시험 범위](app-lifecycle.md)를 먼저 확인한다. 아래 수동 명령과 달리 실행 도구는 `.env`의 애플리케이션 설정을 읽어 전달하며 `postgres` 프로필을 명시한다.

## H2 일회성 확인


백엔드는 기본적으로 `local` 프로필을 사용하며 메모리 H2 DB와 Flyway를 실행합니다.

```powershell
cd backend
$env:BOOTSTRAP_ADMIN_USERNAME = 'admin'
$env:BOOTSTRAP_ADMIN_PASSWORD = '로컬에서 사용할 강력한 초기 비밀번호'
.\mvnw.cmd spring-boot:run
```

초기 관리자는 사용자 테이블이 비어 있을 때만 만들어지며 최초 로그인 후 비밀번호 변경이 필요합니다. 초기 비밀번호는 12자 이상이며 영문·숫자·특수문자를 모두 포함해야 합니다. 실제 비밀번호는 소스나 예제 설정 파일에 저장하지 마세요. H2 메모리 DB는 백엔드를 종료하면 초기화됩니다.

다른 터미널에서 프런트엔드를 실행합니다.

```powershell
cd frontend
npm install
npm run dev
```

- Frontend: `http://localhost:5173`
- Backend API: `http://localhost:8080/api/v1/system/status`
- Health: `http://localhost:8080/actuator/health`

## 선택 AI 해설 설정

AI 해설은 기본적으로 꺼져 있다. [화면 연동 AI 해설12A](../30-features/ai-explanation-chat.md)를 사용할 때만 비공개 `.env`에 `AI_ASSISTANT_ENABLED=true`, `OPENAI_API_KEY`, `OPENAI_MODEL`을 설정한다. 실행 도구가 세 값을 백엔드 프로세스에만 전달하며 화면/API/로그에는 키를 반환하지 않는다.

실제 키를 소스·문서·예제·Git이나 채팅에 넣지 않는다. 외부에 노출한 키는 폐기하고 새 키로 교체한다. 질문마다 화면에서 OpenAI 전송 동의를 다시 요구하며 모델 접근 권한·사용량·비용과 외부 보존 정책은 해당 OpenAI 계정에서 별도로 확인한다.

## PostgreSQL로 실행

Docker Desktop 또는 로컬 PostgreSQL이 필요합니다. Docker를 사용할 경우 `.env.example`을 `.env`로 복사한 뒤 로컬 전용 비밀번호로 변경합니다.

```powershell
Copy-Item .env.example .env
docker compose up -d postgres
cd backend
$env:SPRING_PROFILES_ACTIVE = 'postgres'
.\mvnw.cmd spring-boot:run
```

애플리케이션은 `DB_URL`, `DB_USERNAME`, `DB_PASSWORD` 환경변수를 사용합니다. 외부 HTTPS 환경에서는 `SESSION_COOKIE_SECURE=true`를 추가하세요. 비밀번호와 API Key를 Git에 추가하지 마세요. 3단계의 Binance·Upbit 공개 시세 수집에는 API Key가 필요하지 않습니다.

주의: Docker Compose의 `.env`와 Java 프로세스의 환경변수는 별개입니다. 위 실행 전에 `.env`의 DB 설정을 실행 터미널 환경변수로 주입해야 합니다. 현재 개발 서버는 `postgres` 프로필을 사용하며, H2 빠른 실행은 일회성 확인용입니다.

로컬 브라우저 실시간 연결은 `.env`의 `MARKET_WEBSOCKET_ALLOWED_ORIGINS=http://127.0.0.1:5173,http://localhost:5173`도 Java 프로세스에 주입해야 합니다. Vite 프록시를 통과하면 서버가 보는 주소(8080)와 브라우저 Origin(5173)이 달라지므로 명시적으로 허용합니다. 미설정 시 동일 출처만 허용하며, 운영에서는 실제 화면의 정확한 Origin만 지정하세요. WebSocket 로그인 인증은 계속 적용됩니다.

같은 사설 네트워크의 다른 기기에서 화면을 열 때는 `.env`를 직접 늘리지 않고 [실행기의 LAN 모드](app-lifecycle.md#같은-네트워크에서-화면-열기)를 사용한다. 지정한 이 PC의 사설 IPv4 Origin만 실행 중인 백엔드에 추가하며 백엔드는 루프백에 유지한다. HTTP이므로 신뢰할 수 있는 LAN에서만 사용하고, 방화벽과 PostgreSQL 외부 대기 설정은 별도로 점검한다.



## Windows 실행 파일 교체

Maven 저장소는 `C:\Users\k11429\.m2\repository`를 사용한다. 실행 중인 기본 JAR을 같은 이름으로 패키징하면 Windows 파일 잠금 때문에 재패키징이 실패할 수 있다. 백엔드 폴더에서 별도 이름을 지정한다.

```powershell
.\mvnw.cmd '-Dmaven.repo.local=C:\Users\k11429\.m2\repository' '-Dapi.artifact.name=bitcoin-watch-api-ir-fixes-20260909' package
```

실제 교체는 DB 백업·테스트 성공을 확인한 다음 해당 프로젝트 프로세스만 종료하고, 환경변수와 `postgres` 프로필을 유지해 새 JAR로 시작한다. 백그라운드 실행 시 `Start-Process -WindowStyle Hidden`을 사용한다. 계정/DB 초기화나 기존 테이블 삭제는 교체 절차에 포함하지 않는다. 기본 파일명은 속성 미지정 시 `bitcoin-watch-api-0.0.1-SNAPSHOT.jar`다. 현재 실행 파일·로그와 적용 결과는 현재 현황을 따른다.

- [운영 목차](index.md)
- [현재 DB](../50-data/database-schema.md)
