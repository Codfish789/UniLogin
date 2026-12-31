# UniLogin — Minecraft 1.16.5 Fabric

[English](README.md) · [简体中文](README.zh-CN.md) · [繁體中文](README.zh-TW.md) · [日本語](README.ja-JP.md) · [한국어](README.ko-KR.md) · [Deutsch](README.de-DE.md) · [Français](README.fr-FR.md) · **Español** · [Português (Brasil)](README.pt-BR.md) · [Русский](README.ru-RU.md)

## Propósito

UniLogin es un mod de inicio de sesión y registro con autoridad en el servidor para Minecraft Java Edition 1.16.5 en Fabric 0.16.14. Mantiene bloqueado a todo jugador no autenticado o no registrado hasta que completa el registro o el inicio de sesión, protegiendo a los servidores en modo offline y de autenticación mixta frente al juego no autorizado.

Instala el Universal Jar en el servidor. Los jugadores pueden usar los comandos de chat sin instalar UniLogin en el cliente.

- Registro e inicio de sesión mediante comandos de chat o una interfaz gráfica (GUI) opcional dentro del juego.
- El servidor almacena las contraseñas como hashes `bcrypt-sha256` con una sal individual.
- Aislamiento configurable de jugadores, límites de intentos, tiempo de espera de autenticación, bloqueos temporales de cuenta/IP, sesiones por IP, registro de auditoría, localización y comandos administrativos.
- Versión: Minecraft 1.16.5 · Fabric 0.16.14 · Java 8 · Versión del mod 1.0.0.
- [Descarga](https://github.com/Codfish789/UniLogin/releases/tag/1.16.5-Fabric) · [`UniLogin-1.0.0-1.16.5-Fabric.jar`](https://github.com/Codfish789/UniLogin/releases/download/1.16.5-Fabric/UniLogin-1.0.0-1.16.5-Fabric.jar) · [SHA-256](https://github.com/Codfish789/UniLogin/releases/download/1.16.5-Fabric/SHA256SUMS.txt)

Antes de instalar el JAR, comprueba que su suma SHA-256 coincida con la del archivo adjunto `SHA256SUMS.txt`. Antes de actualizar, detén el servidor y haz una copia de seguridad conjunta del mundo, la configuración y la base de datos.

En los servidores dedicados con `online-mode=true`, UniLogin omite por defecto su propio inicio de sesión. Mantén este ajuste en `server.properties`. Para exigir una contraseña adicional, tras el primer arranque, establece `auth.enableInOnlineMode` en `true` en `config/unilogin/config.json`. Cambia también `premium.policy` del valor predeterminado `"PREMIUM_AUTO_PASS"` a `"REQUIRE_ALL"`.

## Uso

### Instalación

1. Instala Minecraft 1.16.5 con Fabric 0.16.14. Instala también una versión compatible de Fabric API donde instales UniLogin.
2. Coloca `UniLogin-1.0.0-1.16.5-Fabric.jar` en el directorio `mods/` del servidor.
3. Para usar la GUI de inicio de sesión opcional, coloca también el mismo jar en el directorio `mods/` del cliente.
4. Inicia el servidor. En el primer arranque, UniLogin crea su configuración y base de datos en `config/unilogin/`.

Con el complemento de cliente instalado, la pantalla de inicio de sesión se muestra cuando el servidor la solicita; sin el complemento de cliente, los comandos de chat siguen siendo completamente utilizables.

> **Recordar contraseña** guarda la contraseña en `config/unilogin/client.json` con una ofuscación reversible. Cualquiera que pueda leer el archivo podrá recuperar la contraseña. Desactiva esta opción en equipos compartidos.

### Primera conexión

El modo de aislamiento predeterminado es `void`: el jugador se traslada a la dimensión de data-pack `unilogin:void` en modo SPECTATOR y no puede moverse ni interactuar hasta autenticarse. `lockdown` está disponible como alternativa explícita.

- Regístrate en el chat: `/register <password> <confirm>`.
- Inicia sesión en el chat: `/login <password>` (alias: `/l <password>`).
- Con el complemento de cliente instalado, `/login gui` (o el aviso) abre la pantalla de inicio de sesión. La pantalla puede cambiar a comandos de chat o desconectarse.
- Tras una autenticación correcta, el jugador vuelve a su posición y modo de juego originales y puede moverse e interactuar con normalidad.
- `/logout` devuelve al jugador al estado bloqueado.
- El tiempo de espera de autenticación predeterminado es de 60 segundos y el límite de intentos predeterminado es 3.

### Comandos

| Comando | Descripción |
|---|---|
| `/register <password> <confirm>` | Crea una cuenta e inicia sesión. |
| `/login <password>`, `/l <password>` | Inicia sesión con una contraseña. |
| `/login gui`, `/unilogin gui` | Abre la pantalla de inicio de sesión (requiere el complemento de cliente). |
| `/logout` | Cierra la sesión y vuelve al estado bloqueado. |
| `/changepassword <old> <new>` | Cambia la contraseña de la cuenta. |
| `/unregister <password>` | Elimina tu propia cuenta si esta opción está habilitada. |
| `/unilogin info`, `register`, `unregister`, `changepassword`, `forcelogin`, `unban`, `binduuid`, `migrate`, `reload`, `purge` | Comandos de administrador (nivel de permiso 4 de forma predeterminada). |

- Las contraseñas tienen entre 6 y 64 caracteres y pueden contener letras, dígitos y `_ . - ! @ # % ^ & * + = ?`. Una contraseña no puede ser igual al nombre de usuario ni figurar en la lista integrada de contraseñas comunes.
- Configuración: `config/unilogin/config.json`. Abarca el tiempo de espera y los intentos de autenticación, el modo de aislamiento, la visualización e intervalo de los recordatorios, el almacenamiento, los bloqueos, las sesiones, la localización y las opciones relacionadas. Reinicia el servidor o ejecuta `/unilogin reload` para aplicar los cambios admitidos.
- Almacenamiento: de forma predeterminada se usa SQLite en `config/unilogin/`; H2, MySQL/MariaDB y PostgreSQL son compatibles mediante configuración.
- Usa `NONE` en `proxy.mode` para las conexiones directas. UniLogin aún no admite el reenvío de IP de `BUNGEE` ni de `VELOCITY`. En ambos modos, descarta la dirección del proxy como IP del jugador y desactiva las sesiones, los bloqueos y los límites de registro por IP.
- Esta versión incluye **H2 2.2.224**. Antes de actualizar o cambiar de cargador de mods, detén el servidor y haz una copia de seguridad de la base de datos. Comprueba la compatibilidad de la versión del motor H2, el formato de archivo y los nombres de las clases del JAR. Estos nombres pueden variar incluso con la misma versión de H2. Si hay incompatibilidades, usa la versión y el JAR originales para exportar los datos de una copia a SQL. Importa el SQL en una base de datos nueva de la versión de destino. No sobrescribas los archivos originales.

## Cómo funciona

- **Autoridad del servidor.** El estado de la cuenta, los desafíos, los plazos, los contadores de intentos y los bloqueos se mantienen en el servidor. La GUI del cliente es solo una vista; el servidor nunca confía en una marca «authenticated» proporcionada por el cliente.
- Los clientes compatibles con el protocolo 1 protegen las solicitudes de autenticación en `unilogin:auth` con RSA-2048 OAEP-SHA-256 y AES-128-GCM. Los comandos de chat no usan este cifrado.
- **Aislamiento.** Los jugadores no autenticados se bloquean antes de que comience el juego normal. En el modo `void`, el mod usa una dimensión de data-pack pura (`unilogin:void`; sin registro de dimensión Java), sitúa al jugador en SPECTATOR en un ancla privada y congela el movimiento y la interacción. En el modo `lockdown`, el jugador permanece en su posición y modo de juego originales con todo movimiento, interacción y acceso a contenedores bloqueados. Se permite mirar con el ratón; cualquier desviación de la posición se corrige de inmediato.
- **Privacidad y recuperación en estado bloqueado.** UniLogin descarta los mensajes de chat públicos y privados dirigidos al jugador durante el bloqueo. Tras la autenticación, el jugador solo recibe mensajes nuevos. Durante el bloqueo, el jugador no ve las entradas de otros jugadores en la lista del tabulador ni sus datos del marcador, los equipos o las barras de jefe. La pantalla sigue mostrando recordatorios mediante títulos, subtítulos y la barra de acción. Tras la autenticación, se restauran la posición, el modo de juego y los metadatos originales; `/logout` vuelve a ocultarlos. La recuperación al reconectar devuelve a un lugar seguro a los jugadores varados en el vacío.
- **Chat y GUI.** El servidor dirige el mismo flujo con comandos de chat y mensajes localizados de título/barra de acción de vanilla. Si el complemento de cliente está instalado, `/login gui` abre la pantalla de inicio de sesión; de lo contrario, el flujo de chat sigue siendo completamente utilizable.
- Para cada versión de Minecraft, los cargadores compatibles comparten el protocolo 1, el esquema 1 y la API 1.0.0. Antes de reutilizar los datos, comprueba el motor de la base de datos, el esquema y el formato de archivo. Si instalas el complemento del cliente, usa la misma versión de Minecraft y el mismo cargador que el servidor.

## Compilación

- Ejecuta el wrapper incluido de Gradle 8.8 con **JDK 17**. La primera compilación necesita acceso a la red para descargar las dependencias.
- La compilación genera bytecode compatible con Java 8.
- Compila el Universal Jar:

```bash
./gradlew clean build
```

En Windows, usa `gradlew.bat clean build`.

- Instala solo `build/libs/UniLogin-1.0.0-1.16.5-Fabric.jar`. Los archivos marcados con `dev` o `dev-shadow` son para desarrollo.
- Ejecuta las pruebas con `./gradlew test`.

## Licencia

MITNC-1.0 — consulta [LICENSE](LICENSE).

Los componentes de terceros incluidos en el jar y sus licencias se enumeran en [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md).
