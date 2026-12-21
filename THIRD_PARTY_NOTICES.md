# BTC Watch 2028 · Third-party notices

[English README](README.md) · [한국어 README](README_KO.md) · [Project license (Apache 2.0)](LICENSE)

이 문서는 BTC Watch 2028이 사용하는 외부 소프트웨어와 글꼴의 고지입니다. 아래 라이선스는 해당 구성요소에 적용됩니다. 배포할 때는 실제 빌드에 포함된 전이 의존성과 고지 파일도 확인하세요.

The licenses below apply to the named components. The project's own code is licensed separately under the [Apache License 2.0](LICENSE). The inventory covers the source tree, declared dependencies, and selected upstream notices. A packaged release can contain additional dependencies.

## Dashboard and fonts

Versions come from [package-lock.json](frontend/package-lock.json). The [frontend manifest](frontend/package.json) distinguishes application packages from development tools.

| Component | Version | License and attribution |
| --- | --- | --- |
| Vue | 3.5.42 | MIT · [Vue and related package notices](third-party/frontend-notices.txt) |
| Noto Sans KR via `@fontsource-variable/noto-sans-kr` | 5.3.0 | SIL Open Font License 1.1 · [Fontsource package license](third-party/noto-sans-kr/LICENSE.txt) · [Font copyright and OFL](third-party/noto-sans-kr/OFL.txt) |
| TypeScript | 6.0.3 | Apache-2.0 · [License](third-party/Apache-2.0.txt) |
| Vite and `@vitejs/plugin-vue` | 8.2.2 and 6.0.8 | MIT · [Vite](https://github.com/vitejs/vite/blob/main/LICENSE) · [Vue plugin](https://github.com/vitejs/vite-plugin-vue/blob/main/LICENSE) |
| `vue-tsc` and `@vue/tsconfig` | 3.3.11 and 0.9.1 | MIT · [Vue language tools](https://github.com/vuejs/language-tools) · [Vue TSConfig](https://github.com/vuejs/tsconfig) |
| `@types/node` | 24.13.3 | MIT · [DefinitelyTyped](https://github.com/DefinitelyTyped/DefinitelyTyped) |

[Frontend package notices](third-party/frontend-notices.txt) collect the license files from the npm packages that the lockfile does not mark as development-only. Identical notices are grouped. The Noto Sans KR license is kept separately so it can accompany the font. Check the final bundle for additional code and preserve applicable copyright notices when distributing it.

## Backend and database

The [Maven project](backend/pom.xml) targets Java 21. Versions managed by Spring Boot are taken from the [Spring Boot 4.1.1 dependency definitions](https://github.com/spring-projects/spring-boot/blob/v4.1.1/platform/spring-boot-dependencies/build.gradle).

| Component | Version | Role | License |
| --- | --- | --- | --- |
| Spring Boot | 4.1.1 | Application, starters, test support, H2 console, and Maven plugin | [Apache-2.0](https://github.com/spring-projects/spring-boot/blob/v4.1.1/LICENSE.txt) |
| Spring Security | 7.1.1 | Security and test support | [Apache-2.0](https://github.com/spring-projects/spring-security/blob/7.1.1/LICENSE.txt) |
| Flyway and `flyway-database-postgresql` | 12.4.0 | Database migrations | [Apache-2.0](third-party/flyway-LICENSE.txt) |
| PostgreSQL JDBC driver | 42.7.13 | PostgreSQL access | [BSD-2-Clause](third-party/pgjdbc-LICENSE.txt) |
| H2 Database | 2.4.240 | In-memory local checks | [MPL-2.0 or EPL-1.0](https://www.h2database.com/html/license.html) |
| PostgreSQL | 18.6 | Separate database service in [Compose](compose.yaml) | [PostgreSQL License](https://www.postgresql.org/about/licence/) |

## Build scripts included in the repository

The [Unix](backend/mvnw) and [Windows](backend/mvnw.cmd) launchers use Apache Maven Wrapper 3.3.4. The [wrapper configuration](backend/.mvn/wrapper/maven-wrapper.properties) selects Maven 3.9.16. Retain the script headers and the accompanying [Apache License 2.0](third-party/Apache-2.0.txt) and [Maven Wrapper NOTICE](third-party/maven-wrapper-NOTICE.txt).

## Before distributing a build

- Compare the shipped frontend files and fonts with the lockfile. Include the corresponding licenses and notices with the distribution.
- Inspect the resolved Maven dependency tree and the libraries packaged in the executable JAR. Preserve applicable licenses, copyright statements, source availability information, and upstream NOTICE files.
- Check container image contents separately if distributing images. Access to market data and hosted APIs is governed by the providers' own terms.
