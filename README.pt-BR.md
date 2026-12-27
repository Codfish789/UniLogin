# UniLogin — Minecraft 1.7.10 Forge

[English](README.md) · [简体中文](README.zh-CN.md) · [繁體中文](README.zh-TW.md) · [日本語](README.ja-JP.md) · [한국어](README.ko-KR.md) · [Deutsch](README.de-DE.md) · [Français](README.fr-FR.md) · [Español](README.es-ES.md) · **Português (Brasil)** · [Русский](README.ru-RU.md)

## Objetivo

UniLogin é um mod de login e registro com autoridade no servidor para Minecraft Java Edition 1.7.10 em Forge 10.13.4.1614. Ele mantém todo jogador não autenticado ou não registrado bloqueado até que conclua o registro ou o login, protegendo servidores em modo offline e de autenticação mista contra jogo não autorizado.

O mesmo Universal Jar é instalado no servidor e, opcionalmente, no cliente. O complemento de cliente é opcional: clientes vanilla podem se autenticar inteiramente por comandos de chat.

- Registro e login por comandos de chat ou por uma interface gráfica (GUI) opcional no jogo.
- Protocolo de autenticação criptografado; as senhas são armazenadas apenas como hashes com sal.
- Isolamento configurável de jogadores, limite de tentativas, tempo limite de autenticação, banimentos temporários de conta/IP, sessões por IP, registro de auditoria, localização e comandos administrativos.
- Versão: Minecraft 1.7.10 · Forge 10.13.4.1614 · Java 8 · Versão do mod 1.0.0.
- Artefato: `UniLogin-1.0.0-1.7.10-Forge.jar`.

## Uso

### Instalação

1. Instale o Minecraft 1.7.10 com Forge 10.13.4.1614.
2. Coloque `UniLogin-1.0.0-1.7.10-Forge.jar` no diretório `mods/` do servidor. Esse único arquivo é a compilação de servidor e cliente.
3. Para usar a GUI de login opcional, coloque também o mesmo jar no diretório `mods/` do cliente.
4. Inicie o servidor. Na primeira inicialização, o UniLogin cria sua configuração e banco de dados em `config/unilogin/`.

Com o complemento de cliente instalado, a tela de login é exibida quando o servidor a solicita; sem o complemento de cliente, os comandos de chat continuam totalmente utilizáveis.

### Primeira conexão

O modo de isolamento padrão é `lockdown`: o jogador permanece em sua posição original e em seu modo de jogo original e não pode se mover nem interagir até a autenticação. `void` não está disponível nesta versão do Minecraft (não há suporte a dimensões personalizadas de data-pack); uma configuração explícita de `void` recorre a `lockdown`.

- Registre-se no chat: `/register <password> <confirm>`.
- Faça login no chat: `/login <password>` (alias: `/l <password>`).
- Com o complemento de cliente instalado, `/login gui` (ou o aviso) abre a tela de login. A tela pode alternar para comandos de chat ou desconectar.
- Após a autenticação bem-sucedida, o jogador retorna à sua posição e ao seu modo de jogo originais e pode se mover e interagir normalmente.
- `/logout` retorna o jogador ao estado bloqueado.
- O tempo limite de autenticação padrão é de 120 segundos e o limite de tentativas padrão é 3.

### Comandos

| Comando | Descrição |
|---|---|
| `/register <password> <confirm>` | Cria uma conta e faz login. |
| `/login <password>`, `/l <password>` | Faz login com uma senha. |
| `/login gui`, `/unilogin gui` | Abre a tela de login (requer o complemento de cliente). |
| `/logout` | Faz logout e retorna ao estado bloqueado. |
| `/changepassword <old> <new>` | Altera a senha da conta. |
| `/unilogin info`, `register`, `unregister`, `changepassword`, `forcelogin`, `unban`, `binduuid`, `migrate`, `reload`, `purge` | Comandos de administrador (nível de permissão 4 por padrão). |

- As senhas têm de 6 a 64 caracteres e podem conter letras, dígitos e `_ . - ! @ # % ^ & * + = ?`. Uma senha não pode ser igual ao nome de usuário nem constar na lista integrada de senhas comuns.
- Configuração: `config/unilogin/config.json`. Abrange o tempo limite e as tentativas de autenticação, o modo de isolamento, a exibição e o intervalo dos lembretes, o armazenamento, os banimentos, as sessões, a localização e as opções relacionadas. Reinicie o servidor ou execute `/unilogin reload` para aplicar as alterações suportadas.
- Armazenamento: SQLite é usado por padrão em `config/unilogin/`; H2, MySQL/MariaDB e PostgreSQL são suportados via configuração.

## Como funciona

- **Autoridade do servidor.** O estado da conta, os desafios, os prazos, os contadores de tentativas e os banimentos ficam no servidor. A GUI do cliente é apenas uma visualização; o servidor nunca confia em uma marca "authenticated" fornecida pelo cliente.
- **Troca criptografada.** Após a entrada vanilla, o servidor envia um desafio criptografado pelo payload personalizado `unilogin:auth`. O cliente responde com uma solicitação protegida por RSA-2048 OAEP-SHA-256 e AES-128-GCM; IDs de solicitação, dados associados e nonces de uso único evitam repetição. As senhas são armazenadas como hashes `bcrypt-sha256`.
- **Isolamento.** Jogadores não autenticados são bloqueados antes do início do jogo normal. No modo `void`, o mod usa uma dimensão pura de data-pack (`unilogin:void`; sem registro de dimensão Java), coloca o jogador em SPECTATOR em uma âncora privada e congela movimento e interação. No modo `lockdown`, o jogador permanece em sua posição e modo de jogo originais, com todo movimento, interação e acesso a contêineres bloqueados. Olhar com o mouse é permitido; qualquer desvio de posição é corrigido imediatamente.
- **Privacidade e recuperação no estado bloqueado.** Enquanto bloqueado, os metadados de outros jogadores na lista de jogadores (Tab-list), no placar (scoreboard), na equipe e na barra de chefe (boss-bar), bem como o chat, ficam ocultos, e a tela exibe lembretes persistentes de título/subtítulo/barra de ação. Após a autenticação, a posição, o modo de jogo e os metadados originais são restaurados; `/logout` os oculta novamente. A recuperação ao reconectar devolve a um local seguro os jogadores presos no vazio.
- **Chat e GUI.** O servidor conduz o mesmo fluxo com comandos de chat e mensagens localizadas de título/barra de ação do vanilla. Se o complemento de cliente estiver instalado, `/login gui` abre a tela de login; caso contrário, o fluxo de chat continua totalmente utilizável.
- **Compatibilidade.** Para uma mesma versão do Minecraft, as compilações para Forge, Fabric e NeoForge (quando disponíveis) compartilham Protocol 1, Schema 1 e API 1.0.0, de modo que as mesmas contas e o mesmo banco de dados possam ser usados entre os loaders. Versões diferentes do Minecraft não são compatíveis no nível do protocolo. O complemento de cliente deve corresponder à versão do Minecraft e ao loader do servidor.

## Compilação

- Requisitos: **JDK 8 (Gradle 9.5.0 launcher: JDK 25)**, o Gradle wrapper incluído no repositório (Gradle 9.5.0) e acesso à rede na primeira compilação para baixar as dependências do Minecraft e do loader.
- Compile o Universal Jar:

```bash
./gradlew clean build
```

No Windows, use `gradlew.bat clean build`.

- Resultado: `build/libs/UniLogin-1.0.0-1.7.10-Forge.jar` — o único artefato. É o Universal Jar para servidor e cliente.
- Execute os testes com `./gradlew test`.

## Licença

MITNC-1.0 — consulte [LICENSE](LICENSE).

Os componentes de terceiros incluídos no jar e suas licenças estão listados em [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md).
