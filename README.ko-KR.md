# UniLogin — Minecraft 1.6.4 Forge

[English](README.md) · [简体中文](README.zh-CN.md) · [繁體中文](README.zh-TW.md) · [日本語](README.ja-JP.md) · **한국어** · [Deutsch](README.de-DE.md) · [Français](README.fr-FR.md) · [Español](README.es-ES.md) · [Português (Brasil)](README.pt-BR.md) · [Русский](README.ru-RU.md)

## 목적

UniLogin은 Minecraft Java Edition 1.6.4(Forge 9.11.1.1345)용 서버 권위 기반 로그인 및 등록 모드입니다. 인증 또는 등록을 완료할 때까지 인증되지 않았거나 등록되지 않은 모든 플레이어를 잠금 상태로 유지하여, 오프라인 모드 및 혼합 인증 서버를 무단 플레이로부터 보호합니다.

**Forge 1.6.4용 UniLogin은 서버에만 설치합니다.** 플레이어는 서버와 호환되는 Forge/FML 클라이언트를 사용해야 합니다. 바닐라 클라이언트로는 접속할 수 없습니다. UniLogin 클라이언트 GUI는 제공되지 않습니다. 플레이어는 채팅 명령으로 가입하고 로그인하며 알림도 채팅으로 받습니다.

- `/register <password> <confirm>`으로 가입한 뒤 `/login <password>` 또는 `/l <password>`로 로그인하세요. `/logout`을 사용하면 세션이 다시 잠깁니다.
- 서버는 비밀번호에 솔트를 추가한 뒤 `bcrypt-sha256` 해시로 저장합니다.
- 설정 가능한 플레이어 격리, 시도 횟수 제한, 인증 시간 초과, 계정/IP 임시 밴, IP 세션, 감사 로그, 현지화 및 관리자 명령.
- 버전: Minecraft 1.6.4 · Forge 9.11.1.1345 · Java 8 · 모드 버전 1.0.0.
- [다운로드](https://github.com/Codfish789/UniLogin/releases/tag/1.6.4-Forge) · [`UniLogin-1.0.0-1.6.4-Forge.jar`](https://github.com/Codfish789/UniLogin/releases/download/1.6.4-Forge/UniLogin-1.0.0-1.6.4-Forge.jar) · [SHA-256](https://github.com/Codfish789/UniLogin/releases/download/1.6.4-Forge/SHA256SUMS.txt)

설치하기 전에 JAR의 SHA-256 값이 첨부된 `SHA256SUMS.txt`와 일치하는지 확인하세요. 업그레이드 전에는 서버를 중지하고 월드, 설정, 데이터베이스를 함께 백업하세요.

`online-mode=true`인 전용 서버에서는 기본적으로 UniLogin 인증을 건너뜁니다. `server.properties`의 이 설정은 그대로 두세요. 비밀번호를 추가로 요구하려면 처음 서버를 실행한 후 `config/unilogin/config.json`에서 `auth.enableInOnlineMode`를 `true`로 설정하세요. Forge 1.6.4에서는 채팅 명령어로 인증하며 `premium.policy`는 적용되지 않습니다.

## 사용법

### 설치

1. Minecraft 1.6.4와 Forge 9.11.1.1345을 설치합니다.
2. `UniLogin-1.0.0-1.6.4-Forge.jar` 파일을 서버의 `mods/` 디렉터리에 넣으세요.
3. 서버를 시작합니다. 첫 시작 시 UniLogin은 `config/unilogin/` 아래에 설정과 데이터베이스를 생성합니다.

### 첫 연결

이 버전에서는 `lockdown`만 지원합니다. 플레이어는 원래 월드와 게임 모드를 유지하며 인증이 끝날 때까지 이동, 상호작용 및 컨테이너 열기가 차단됩니다. `void`를 설정해도 `lockdown`이 적용됩니다.

- 채팅으로 등록: `/register <password> <confirm>`.
- 채팅으로 로그인: `/login <password>` (별칭: `/l <password>`).
- `/logout`을 실행하면 플레이어가 잠금 상태로 돌아갑니다.
- 기본 인증 시간 초과는 60초이고 기본 시도 횟수 제한은 3회입니다.

### 명령

| 명령 | 설명 |
|---|---|
| `/register <password> <confirm>` | 계정을 만들고 로그인합니다. |
| `/login <password>`, `/l <password>` | 비밀번호로 로그인합니다. |
| `/logout` | 로그아웃하고 잠금 상태로 돌아갑니다. |
| `/changepassword <old> <new>` | 계정 비밀번호를 변경합니다. |
| `/unregister <password>` | 직접 계정 삭제 기능이 켜져 있을 때 자신의 계정을 삭제합니다. |
| `/unilogin info`, `register`, `unregister`, `changepassword`, `forcelogin`, `unban`, `reload`, `purge` | 콘솔, RCON 또는 인증된 서버 운영자가 실행할 수 있는 관리자 명령입니다. |

- 비밀번호는 6~64자이며 영문자, 숫자 및 `_ . - ! @ # % ^ & * + = ?`를 포함할 수 있습니다. 비밀번호는 사용자 이름과 같거나 내장된 흔한 비밀번호 목록에 있는 값일 수 없습니다.
- 설정: `config/unilogin/config.json`. 인증 시간 초과 및 시도 횟수, 격리 모드, 알림 표시 및 간격, 저장소, 밴, 세션, 현지화 및 관련 옵션을 다룹니다. 지원되는 변경 사항을 적용하려면 서버를 재시작하거나 `/unilogin reload`를 실행합니다.
- 저장소: 기본적으로 `config/unilogin/` 아래의 SQLite를 사용합니다. 설정을 통해 H2, MySQL/MariaDB, PostgreSQL을 지원합니다.
- 직접 연결할 때는 `proxy.mode`를 `NONE`으로 설정하세요. UniLogin은 아직 `BUNGEE` 및 `VELOCITY`의 IP 전달을 지원하지 않습니다. 두 모드 모두 프록시 주소를 플레이어의 IP로 신뢰하지 않으며 IP 세션, IP 차단 및 IP별 가입 수 제한을 비활성화합니다.
- 이 빌드는 **H2 2.1.214** 버전을 포함합니다. 업그레이드하거나 모드 로더를 변경하기 전에 서버를 중지하고 데이터베이스를 백업하세요. H2 엔진 버전, 파일 형식, JAR에 포함된 클래스 이름이 호환되는지 확인하세요. H2 버전이 같아도 클래스 이름이 다를 수 있습니다. 호환되지 않으면 기존 버전과 원래 JAR을 사용해 데이터베이스 사본에서 SQL을 내보낸 뒤 대상 버전의 새 데이터베이스로 가져오세요. 원본 파일은 덮어쓰지 마세요.

## 작동 방식

- Protocol 1 호환 클라이언트는 `unilogin` 채널의 인증 요청을 RSA-2048 OAEP-SHA-256 및 AES-128-GCM으로 보호합니다. 채팅 명령에는 이 암호화가 적용되지 않습니다.
- 잠금 상태에서는 다른 플레이어의 목록 항목과 점수판 데이터가 보이지 않습니다. 인증 후 서버는 해당 플레이어가 볼 수 있는 정보를 다시 동기화합니다. UniLogin은 잠금 상태인 플레이어에게 전송된 공개 채팅과 귓속말을 폐기합니다. 인증 후에는 새 메시지만 전달됩니다.
- 이 버전은 Schema 1과 API 1.0.0을 사용합니다. Minecraft 1.6.4에는 플레이어 UUID가 없어 소문자로 변환한 사용자 이름으로 계정을 식별합니다. `binduuid` 및 `migrate` 명령은 지원하지 않습니다.

## 빌드

- 프로젝트에 포함된 Gradle 9.5.0 래퍼를 **JDK 25**로 실행하세요. 첫 빌드에서는 종속 항목을 다운로드할 네트워크 연결이 필요합니다.
- 컴파일에는 **JDK 8**를 사용하세요.
- Universal Jar 빌드:

```bash
./gradlew clean build
```

Windows에서는 `gradlew.bat clean build`를 사용합니다.

- `build/libs/UniLogin-1.0.0-1.6.4-Forge.jar` 파일만 설치하세요. `dev` 또는 `dev-shadow` 표시가 있는 파일은 개발용입니다.
- 테스트 실행: `./gradlew test`.

## 라이선스

MITNC-1.0 — [LICENSE](LICENSE)를 참조하세요.

jar에 번들로 포함된 타사 구성 요소와 해당 라이선스는 [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md)에 나열되어 있습니다.
