# UniLogin — Minecraft 1.6.4 Forge

[English](README.md) · [简体中文](README.zh-CN.md) · [繁體中文](README.zh-TW.md) · [日本語](README.ja-JP.md) · **한국어** · [Deutsch](README.de-DE.md) · [Français](README.fr-FR.md) · [Español](README.es-ES.md) · [Português (Brasil)](README.pt-BR.md) · [Русский](README.ru-RU.md)

## 목적

UniLogin은 Minecraft Java Edition 1.6.4(Forge 9.11.1.1345)용 서버 권위 기반 로그인 및 등록 모드입니다. 인증 또는 등록을 완료할 때까지 인증되지 않았거나 등록되지 않은 모든 플레이어를 잠금 상태로 유지하여, 오프라인 모드 및 혼합 인증 서버를 무단 플레이로부터 보호합니다.

동일한 Universal Jar를 서버에, 선택적으로 클라이언트에도 설치합니다. 클라이언트 애드온은 선택 사항입니다. 바닐라 클라이언트도 채팅 명령만으로 인증할 수 있습니다.

- 채팅 명령 또는 선택적 인게임 GUI를 통한 등록 및 로그인.
- 암호화된 인증 프로토콜. 비밀번호는 솔트가 적용된 해시로만 저장됩니다.
- 설정 가능한 플레이어 격리, 시도 횟수 제한, 인증 시간 초과, 계정/IP 임시 밴, IP 세션, 감사 로그, 현지화 및 관리자 명령.
- 버전: Minecraft 1.6.4 · Forge 9.11.1.1345 · Java 8 · 모드 버전 1.0.0.
- 산출물: `UniLogin-1.0.0-1.6.4-Forge.jar`.

## 사용법

### 설치

1. Minecraft 1.6.4와 Forge 9.11.1.1345을 설치합니다.
2. `UniLogin-1.0.0-1.6.4-Forge.jar`를 서버의 `mods/` 디렉터리에 넣습니다. 이 파일 하나가 서버 및 클라이언트 빌드입니다.
3. 선택적 로그인 GUI를 사용하려면 동일한 jar를 클라이언트의 `mods/` 디렉터리에도 넣습니다.
4. 서버를 시작합니다. 첫 시작 시 UniLogin은 `config/unilogin/` 아래에 설정과 데이터베이스를 생성합니다.

이 브랜치는 서버 전용으로 클라이언트 GUI가 없습니다. 등록과 로그인에는 채팅 명령을 사용하세요. 이 버전에서는 서버가 채팅 기반 알림을 전송합니다.

### 첫 연결

기본 격리 모드는 `lockdown`입니다. 플레이어는 원래 게임 모드와 원래 위치에 머무르며 인증이 완료될 때까지 이동하거나 상호작용할 수 없습니다. 이 Minecraft 버전에서는 `void`를 사용할 수 없습니다(데이터 팩 사용자 지정 차원 지원이 없음). `void`를 명시적으로 설정하면 `lockdown`으로 폴백됩니다.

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
| `/unilogin info`, `register`, `unregister`, `changepassword`, `forcelogin`, `unban`, `binduuid`, `migrate`, `reload`, `purge` | 관리자 명령(기본 권한 레벨 4). |

- 비밀번호는 6~64자이며 영문자, 숫자 및 `_ . - ! @ # % ^ & * + = ?`를 포함할 수 있습니다. 비밀번호는 사용자 이름과 같거나 내장된 흔한 비밀번호 목록에 있는 값일 수 없습니다.
- 설정: `config/unilogin/config.json`. 인증 시간 초과 및 시도 횟수, 격리 모드, 알림 표시 및 간격, 저장소, 밴, 세션, 현지화 및 관련 옵션을 다룹니다. 지원되는 변경 사항을 적용하려면 서버를 재시작하거나 `/unilogin reload`를 실행합니다.
- 저장소: 기본적으로 `config/unilogin/` 아래의 SQLite를 사용합니다. 설정을 통해 H2, MySQL/MariaDB, PostgreSQL을 지원합니다.

## 작동 방식

- **서버 권위.** 계정 상태, 챌린지, 마감 시간, 시도 횟수 카운터, 밴은 모두 서버에 보관됩니다. 클라이언트 GUI는 화면일 뿐이며, 서버는 클라이언트가 제공하는 "인증됨" 플래그를 절대 신뢰하지 않습니다.
- **암호화된 교환.** 바닐라 참가 후 서버는 `unilogin:auth` 사용자 지정 페이로드로 암호화된 챌린지를 전송합니다. 클라이언트는 RSA-2048 OAEP-SHA-256과 AES-128-GCM으로 보호된 요청으로 응답합니다. 요청 ID, 연관 데이터, 일회용 논스가 재전송 공격을 방지합니다. 비밀번호는 `bcrypt-sha256` 해시로 저장됩니다.
- **격리.** 인증되지 않은 플레이어는 일반 게임플레이가 시작되기 전에 잠깁니다. `void` 모드에서 모드는 순수 데이터 팩 차원(`unilogin:void`; Java 차원 등록 없음)을 사용하여 플레이어를 SPECTATOR로 전용 앵커에 배치하고 이동과 상호작용을 동결합니다. `lockdown` 모드에서는 플레이어가 원래 위치와 게임 모드에 머무르며 모든 이동, 상호작용, 컨테이너 접근이 차단됩니다. 마우스 시점 이동은 허용되며, 위치가 벗어나면 즉시 되돌아갑니다.
- **잠금 상태의 개인정보 보호 및 복구.** 잠금 중에는 다른 플레이어의 탭 목록, 스코어보드, 팀 및 보스바 메타데이터와 채팅이 숨겨지며, 화면에는 타이틀/부제목/액션 바 알림이 계속 표시됩니다. 인증 후 원래 위치, 게임 모드, 메타데이터가 복원됩니다. `/logout`은 다시 숨깁니다. 재접속 복구는 보이드에 고립된 플레이어를 안전한 장소로 되돌립니다.
- **채팅 및 GUI.** 서버는 채팅 명령과 현지화된 바닐라 타이틀/액션 바 메시지로 동일한 흐름을 진행합니다. 클라이언트 애드온이 설치되어 있으면 `/login gui`로 로그인 화면을 엽니다. 그렇지 않아도 채팅 흐름은 완전히 사용할 수 있습니다.
- **호환성.** 하나의 Minecraft 버전에 대해 Forge, Fabric, NeoForge 빌드(제공되는 경우)는 Protocol 1, Schema 1, API 1.0.0을 공유하므로 동일한 계정과 데이터베이스를 로더 간에 사용할 수 있습니다. 서로 다른 Minecraft 버전 간에는 통신 호환성이 없습니다. 클라이언트 애드온은 서버와 동일한 Minecraft 버전 및 로더여야 합니다.

## 빌드

- 요구 사항: **JDK 8 (Gradle 9.5.0 needs a modern launcher JDK)**, 저장소에 포함된 Gradle 래퍼(Gradle 9.5.0), 첫 빌드 시 Minecraft/로더 종속성을 다운로드하기 위한 네트워크 접근.
- Universal Jar 빌드:

```bash
./gradlew clean build
```

Windows에서는 `gradlew.bat clean build`를 사용합니다.

- 결과: `build/libs/UniLogin-1.0.0-1.6.4-Forge.jar` — 유일한 산출물입니다. 서버와 클라이언트 모두를 위한 Universal Jar입니다.
- 테스트 실행: `./gradlew test`.

## 라이선스

MITNC-1.0 — [LICENSE](LICENSE)를 참조하세요.

jar에 번들로 포함된 타사 구성 요소와 해당 라이선스는 [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md)에 나열되어 있습니다.
