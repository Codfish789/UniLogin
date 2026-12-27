# UniLogin — Minecraft 1.7.10 Forge

[English](README.md) · [简体中文](README.zh-CN.md) · [繁體中文](README.zh-TW.md) · [日本語](README.ja-JP.md) · [한국어](README.ko-KR.md) · [Deutsch](README.de-DE.md) · [Français](README.fr-FR.md) · **Español** · [Português (Brasil)](README.pt-BR.md) · [Русский](README.ru-RU.md)

## Propósito

UniLogin es un mod de inicio de sesión y registro con autoridad en el servidor para Minecraft Java Edition 1.7.10 en Forge 10.13.4.1614. Mantiene bloqueado a todo jugador no autenticado o no registrado hasta que completa el registro o el inicio de sesión, protegiendo a los servidores en modo offline y de autenticación mixta frente al juego no autorizado.

El mismo Universal Jar se instala en el servidor y, opcionalmente, en el cliente. El complemento de cliente es opcional: los clientes vanilla pueden autenticarse por completo mediante comandos de chat.

- Registro e inicio de sesión mediante comandos de chat o una interfaz gráfica (GUI) opcional dentro del juego.
- Protocolo de autenticación cifrado; las contraseñas se almacenan solo como hashes con sal.
- Aislamiento configurable de jugadores, límites de intentos, tiempo de espera de autenticación, bloqueos temporales de cuenta/IP, sesiones por IP, registro de auditoría, localización y comandos administrativos.
- Versión: Minecraft 1.7.10 · Forge 10.13.4.1614 · Java 8 · Versión del mod 1.0.0.
- Artefacto: `UniLogin-1.0.0-1.7.10-Forge.jar`.

## Uso

### Instalación

1. Instala Minecraft 1.7.10 con Forge 10.13.4.1614.
2. Coloca `UniLogin-1.0.0-1.7.10-Forge.jar` en el directorio `mods/` del servidor. Este único archivo es la compilación para servidor y cliente.
3. Para usar la GUI de inicio de sesión opcional, coloca también el mismo jar en el directorio `mods/` del cliente.
4. Inicia el servidor. En el primer arranque, UniLogin crea su configuración y base de datos en `config/unilogin/`.

Con el complemento de cliente instalado, la pantalla de inicio de sesión se muestra cuando el servidor la solicita; sin el complemento de cliente, los comandos de chat siguen siendo completamente utilizables.

### Primera conexión

El modo de aislamiento predeterminado es `lockdown`: el jugador permanece en su posición original y en su modo de juego original y no puede moverse ni interactuar hasta autenticarse. `void` no está disponible en esta versión de Minecraft (no hay soporte para dimensiones personalizadas de data-pack); un ajuste explícito de `void` recurre a `lockdown`.

- Regístrate en el chat: `/register <password> <confirm>`.
- Inicia sesión en el chat: `/login <password>` (alias: `/l <password>`).
- Con el complemento de cliente instalado, `/login gui` (o el aviso) abre la pantalla de inicio de sesión. La pantalla puede cambiar a comandos de chat o desconectarse.
- Tras una autenticación correcta, el jugador vuelve a su posición y modo de juego originales y puede moverse e interactuar con normalidad.
- `/logout` devuelve al jugador al estado bloqueado.
- El tiempo de espera de autenticación predeterminado es de 120 segundos y el límite de intentos predeterminado es 3.

### Comandos

| Comando | Descripción |
|---|---|
| `/register <password> <confirm>` | Crea una cuenta e inicia sesión. |
| `/login <password>`, `/l <password>` | Inicia sesión con una contraseña. |
| `/login gui`, `/unilogin gui` | Abre la pantalla de inicio de sesión (requiere el complemento de cliente). |
| `/logout` | Cierra la sesión y vuelve al estado bloqueado. |
| `/changepassword <old> <new>` | Cambia la contraseña de la cuenta. |
| `/unilogin info`, `register`, `unregister`, `changepassword`, `forcelogin`, `unban`, `binduuid`, `migrate`, `reload`, `purge` | Comandos de administrador (nivel de permiso 4 de forma predeterminada). |

- Las contraseñas tienen entre 6 y 64 caracteres y pueden contener letras, dígitos y `_ . - ! @ # % ^ & * + = ?`. Una contraseña no puede ser igual al nombre de usuario ni figurar en la lista integrada de contraseñas comunes.
- Configuración: `config/unilogin/config.json`. Abarca el tiempo de espera y los intentos de autenticación, el modo de aislamiento, la visualización e intervalo de los recordatorios, el almacenamiento, los bloqueos, las sesiones, la localización y las opciones relacionadas. Reinicia el servidor o ejecuta `/unilogin reload` para aplicar los cambios admitidos.
- Almacenamiento: de forma predeterminada se usa SQLite en `config/unilogin/`; H2, MySQL/MariaDB y PostgreSQL son compatibles mediante configuración.

## Cómo funciona

- **Autoridad del servidor.** El estado de la cuenta, los desafíos, los plazos, los contadores de intentos y los bloqueos se mantienen en el servidor. La GUI del cliente es solo una vista; el servidor nunca confía en una marca «authenticated» proporcionada por el cliente.
- **Intercambio cifrado.** Tras la unión vanilla, el servidor envía un desafío cifrado mediante el payload personalizado `unilogin:auth`. El cliente responde con una solicitud protegida por RSA-2048 OAEP-SHA-256 y AES-128-GCM; los ID de solicitud, los datos asociados y los nonces de un solo uso evitan la repetición. Las contraseñas se almacenan como hashes `bcrypt-sha256`.
- **Aislamiento.** Los jugadores no autenticados se bloquean antes de que comience el juego normal. En el modo `void`, el mod usa una dimensión de data-pack pura (`unilogin:void`; sin registro de dimensión Java), sitúa al jugador en SPECTATOR en un ancla privada y congela el movimiento y la interacción. En el modo `lockdown`, el jugador permanece en su posición y modo de juego originales con todo movimiento, interacción y acceso a contenedores bloqueados. Se permite mirar con el ratón; cualquier desviación de la posición se corrige de inmediato.
- **Privacidad y recuperación en estado bloqueado.** Mientras está bloqueado, se ocultan a otros jugadores los metadatos de la lista de jugadores (Tab-list), la tabla de puntuaciones, el equipo y la barra de jefe, así como el chat, y la pantalla muestra recordatorios persistentes de título/subtítulo/barra de acción. Tras la autenticación, se restauran la posición, el modo de juego y los metadatos originales; `/logout` vuelve a ocultarlos. La recuperación al reconectar devuelve a un lugar seguro a los jugadores varados en el vacío.
- **Chat y GUI.** El servidor dirige el mismo flujo con comandos de chat y mensajes localizados de título/barra de acción de vanilla. Si el complemento de cliente está instalado, `/login gui` abre la pantalla de inicio de sesión; de lo contrario, el flujo de chat sigue siendo completamente utilizable.
- **Compatibilidad.** Para una misma versión de Minecraft, las compilaciones de Forge, Fabric y NeoForge (cuando están disponibles) comparten Protocol 1, Schema 1 y API 1.0.0, de modo que las mismas cuentas y la misma base de datos pueden usarse entre cargadores. Las distintas versiones de Minecraft no son compatibles a nivel de protocolo. El complemento de cliente debe coincidir con la versión de Minecraft y el cargador del servidor.

## Compilación

- Requisitos: **JDK 8 (Gradle 9.5.0 launcher: JDK 25)**, el Gradle wrapper incluido en el repositorio (Gradle 9.5.0) y acceso a la red en la primera compilación para descargar las dependencias de Minecraft y del cargador.
- Compila el Universal Jar:

```bash
./gradlew clean build
```

En Windows, usa `gradlew.bat clean build`.

- Resultado: `build/libs/UniLogin-1.0.0-1.7.10-Forge.jar` — el único artefacto. Es el Universal Jar tanto para servidor como para cliente.
- Ejecuta las pruebas con `./gradlew test`.

## Licencia

MITNC-1.0 — consulta [LICENSE](LICENSE).

Los componentes de terceros incluidos en el jar y sus licencias se enumeran en [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md).
