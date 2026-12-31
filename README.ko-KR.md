# UniLogin — Minecraft 1.21.11 Fabric

[English](README.md) · [简体中文](README.zh-CN.md) · [繁體中文](README.zh-TW.md) · [日本語](README.ja-JP.md) · **한국어** · [Deutsch](README.de-DE.md) · [Français](README.fr-FR.md) · [Español](README.es-ES.md) · [Português (Brasil)](README.pt-BR.md) · [Русский](README.ru-RU.md)

## 목적

UniLogin은 Minecraft Java Edition 1.21.11(Fabric 0.20.1)용 서버 권위 기반 로그인 및 등록 모드입니다. 인증 또는 등록을 완료할 때까지 인증되지 않았거나 등록되지 않은 모든 플레이어를 잠금 상태로 유지하여, 오프라인 모드 및 혼합 인증 서버를 무단 플레이로부터 보호합니다.

서버에 Universal Jar를 설치하세요. 클라이언트에 UniLogin을 설치하지 않아도 채팅 명령으로 인증할 수 있습니다.

- 채팅 명령 또는 선택적 인게임 GUI를 통한 등록 및 로그인.
- 서버는 비밀번호에 솔트를 추가한 뒤 `bcrypt-sha256` 해시로 저장합니다.
- 설정 가능한 플레이어 격리, 시도 횟수 제한, 인증 시간 초과, 계정/IP 임시 밴, IP 세션, 감사 로그, 현지화 및 관리자 명령.
- 버전: Minecraft 1.21.11 · Fabric 0.20.1 · Java 21 · 모드 버전 1.0.0.
- [다운로드](https://github.com/Codfish789/UniLogin/releases/tag/1.21.11-Fabric) · [`UniLogin-1.0.0-1.21.11-Fabric.jar`](https://github.com/Codfish789/UniLogin/releases/download/1.21.11-Fabric/UniLogin-1.0.0-1.21.11-Fabric.jar) · [SHA-256](https://github.com/Codfish789/UniLogin/releases/download/1.21.11-Fabric/SHA256SUMS.txt)

설치하기 전에 JAR의 SHA-256 값이 첨부된 `SHA256SUMS.txt`와 일치하는지 확인하세요. 업그레이드 전에는 서버를 중지하고 월드, 설정, 데이터베이스를 함께 백업하세요.

`online-mode=true`인 전용 서버에서는 기본적으로 UniLogin 인증을 건너뜁니다. `server.properties`의 이 설정은 그대로 두세요. 비밀번호를 추가로 요구하려면 처음 서버를 실행한 후 `config/unilogin/config.json`에서 `auth.enableInOnlineMode`를 `true`로 설정하세요. `premium.policy`도 기본값 `"PREMIUM_AUTO_PASS"`에서 `"REQUIRE_ALL"`로 변경하세요.

## 사용법

### 설치

1. Minecraft 1.21.11와 Fabric 0.20.1을 설치합니다. UniLogin을 설치하는 서버 또는 클라이언트에 호환되는 Fabric API도 설치하세요.
2. `UniLogin-1.0.0-1.21.11-Fabric.jar` 파일을 서버의 `mods/` 디렉터리에 넣으세요.
3. 선택적 로그인 GUI를 사용하려면 동일한 jar를 클라이언트의 `mods/` 디렉터리에도 넣습니다.
4. 서버를 시작합니다. 첫 시작 시 UniLogin은 `config/unilogin/` 아래에 설정과 데이터베이스를 생성합니다.

클라이언트 애드온이 설치되어 있으면 서버가 요청할 때 로그인 화면이 표시됩니다. 클라이언트 애드온이 없어도 채팅 명령은 완전히 사용할 수 있습니다.

> **비밀번호 기억**을 켜면 클라이언트가 비밀번호를 복원 가능한 형태로 난독화하여 `config/unilogin/client.json`에 저장합니다. 이 파일을 읽을 수 있는 사람은 누구나 비밀번호를 복원할 수 있습니다. 공용 컴퓨터에서는 이 기능을 꺼 두세요.

### 첫 연결

기본 격리 모드는 `void`입니다. 플레이어는 `unilogin:void` 데이터 팩 차원의 SPECTATOR 모드로 이동되며 인증이 완료될 때까지 이동하거나 상호작용할 수 없습니다. `lockdown`을 명시적 대안으로 사용할 수 있습니다.

- 채팅으로 등록: `/register <password> <confirm>`.
- 채팅으로 로그인: `/login <password>` (별칭: `/l <password>`).
- 클라이언트 애드온이 설치되어 있으면 `/login gui`(또는 프롬프트)로 로그인 화면을 엽니다. 화면에서 채팅 명령으로 전환하거나 연결을 끊을 수 있습니다.
- 인증에 성공하면 플레이어는 원래 위치와 게임 모드로 돌아가 정상적으로 이동하고 상호작용할 수 있습니다.
- `/logout`을 실행하면 플레이어가 잠금 상태로 돌아갑니다.
- 기본 인증 시간 초과는 60초이고 기본 시도 횟수 제한은 3회입니다.

### 명령

| 명령 | 설명 |
|---|---|
| `/register <password> <confirm>` | 계정을 만들고 로그인합니다. |
| `/login <password>`, `/l <password>` | 비밀번호로 로그인합니다. |
| `/login gui`, `/unilogin gui` | 로그인 화면을 엽니다(클라이언트 애드온 필요). |
| `/logout` | 로그아웃하고 잠금 상태로 돌아갑니다. |
| `/changepassword <old> <new>` | 계정 비밀번호를 변경합니다. |
| `/unregister <password>` | 직접 계정 삭제 기능이 켜져 있을 때 자신의 계정을 삭제합니다. |
| `/unilogin info`, `register`, `unregister`, `changepassword`, `forcelogin`, `unban`, `binduuid`, `migrate`, `reload`, `purge` | 관리자 명령(기본 권한 레벨 4). |

- 비밀번호는 6~64자이며 영문자, 숫자 및 `_ . - ! @ # % ^ & * + = ?`를 포함할 수 있습니다. 비밀번호는 사용자 이름과 같거나 내장된 흔한 비밀번호 목록에 있는 값일 수 없습니다.
- 설정: `config/unilogin/config.json`. 인증 시간 초과 및 시도 횟수, 격리 모드, 알림 표시 및 간격, 저장소, 밴, 세션, 현지화 및 관련 옵션을 다룹니다. 지원되는 변경 사항을 적용하려면 서버를 재시작하거나 `/unilogin reload`를 실행합니다.
- 저장소: 기본적으로 `config/unilogin/` 아래의 SQLite를 사용합니다. 설정을 통해 H2, MySQL/MariaDB, PostgreSQL을 지원합니다.
- 직접 연결할 때는 `proxy.mode`를 `NONE`으로 설정하세요. UniLogin은 아직 `BUNGEE` 및 `VELOCITY`의 IP 전달을 지원하지 않습니다. 두 모드 모두 프록시 주소를 플레이어의 IP로 신뢰하지 않으며 IP 세션, IP 차단 및 IP별 가입 수 제한을 비활성화합니다.
- 이 빌드는 **H2 2.2.224** 버전을 포함합니다. 업그레이드하거나 모드 로더를 변경하기 전에 서버를 중지하고 데이터베이스를 백업하세요. H2 엔진 버전, 파일 형식, JAR에 포함된 클래스 이름이 호환되는지 확인하세요. H2 버전이 같아도 클래스 이름이 다를 수 있습니다. 호환되지 않으면 기존 버전과 원래 JAR을 사용해 데이터베이스 사본에서 SQL을 내보낸 뒤 대상 버전의 새 데이터베이스로 가져오세요. 원본 파일은 덮어쓰지 마세요.

## 작동 방식

- **서버 권위.** 계정 상태, 챌린지, 마감 시간, 시도 횟수 카운터, 밴은 모두 서버에 보관됩니다. 클라이언트 GUI는 화면일 뿐이며, 서버는 클라이언트가 제공하는 "인증됨" 플래그를 절대 신뢰하지 않습니다.
- Protocol 1 호환 클라이언트는 `unilogin:auth` 채널의 인증 요청을 RSA-2048 OAEP-SHA-256 및 AES-128-GCM으로 보호합니다. 채팅 명령에는 이 암호화가 적용되지 않습니다.
- **격리.** 인증되지 않은 플레이어는 일반 게임플레이가 시작되기 전에 잠깁니다. `void` 모드에서 모드는 순수 데이터 팩 차원(`unilogin:void`; Java 차원 등록 없음)을 사용하여 플레이어를 SPECTATOR로 전용 앵커에 배치하고 이동과 상호작용을 동결합니다. `lockdown` 모드에서는 플레이어가 원래 위치와 게임 모드에 머무르며 모든 이동, 상호작용, 컨테이너 접근이 차단됩니다. 마우스 시점 이동은 허용되며, 위치가 벗어나면 즉시 되돌아갑니다.
- **잠금 상태의 개인정보 보호 및 복구.** UniLogin은 잠금 상태인 플레이어에게 전송된 공개 채팅과 귓속말을 폐기합니다. 인증 후에는 새 메시지만 전달됩니다. 잠금 상태에서는 다른 플레이어의 탭 목록 항목, 스코어보드, 팀 및 보스바 정보가 보이지 않습니다. 화면에는 타이틀, 부제목 및 액션 바 알림이 계속 표시됩니다. 인증 후 원래 위치, 게임 모드, 메타데이터가 복원됩니다. `/logout`은 다시 숨깁니다. 재접속 복구는 보이드에 고립된 플레이어를 안전한 장소로 되돌립니다.
- **채팅 및 GUI.** 서버는 채팅 명령과 현지화된 바닐라 타이틀/액션 바 메시지로 동일한 흐름을 진행합니다. 클라이언트 애드온이 설치되어 있으면 `/login gui`로 로그인 화면을 엽니다. 그렇지 않아도 채팅 흐름은 완전히 사용할 수 있습니다.
- 동일한 Minecraft 버전용 로더는 Protocol 1, Schema 1 및 API 1.0.0을 공유합니다. 기존 데이터를 사용하기 전에 데이터베이스 종류, 스키마와 파일 형식을 확인하세요. 클라이언트 모드를 설치할 때는 서버와 동일한 Minecraft 버전과 로더를 사용하세요.

## 빌드

- 프로젝트에 포함된 Gradle 9.9.4 래퍼를 **JDK 25**로 실행하세요. 첫 빌드에서는 종속 항목을 다운로드할 네트워크 연결이 필요합니다.
- 컴파일에는 **JDK 21**를 사용하세요.
- Universal Jar 빌드:

```bash
./gradlew clean build
```

Windows에서는 `gradlew.bat clean build`를 사용합니다.

- `build/libs/UniLogin-1.0.0-1.21.11-Fabric.jar` 파일만 설치하세요. `dev` 또는 `dev-shadow` 표시가 있는 파일은 개발용입니다.
- 테스트 실행: `./gradlew test`.

## 라이선스

MITNC-1.0 — [LICENSE](LICENSE)를 참조하세요.

jar에 번들로 포함된 타사 구성 요소와 해당 라이선스는 [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md)에 나열되어 있습니다.
