# UniLogin — Minecraft 1.16.5 Fabric

[English](README.md) · [简体中文](README.zh-CN.md) · [繁體中文](README.zh-TW.md) · [日本語](README.ja-JP.md) · [한국어](README.ko-KR.md) · [Deutsch](README.de-DE.md) · [Français](README.fr-FR.md) · [Español](README.es-ES.md) · **Português (Brasil)** · [Русский](README.ru-RU.md)

## Objetivo

UniLogin é um mod de login e registro com autoridade no servidor para Minecraft Java Edition 1.16.5 em Fabric 0.16.14. Ele mantém todo jogador não autenticado ou não registrado bloqueado até que conclua o registro ou o login, protegendo servidores em modo offline e de autenticação mista contra jogo não autorizado.

Instale o Universal Jar no servidor. Os jogadores podem usar os comandos de chat sem instalar o UniLogin no cliente.

- Registro e login por comandos de chat ou por uma interface gráfica (GUI) opcional no jogo.
- O servidor guarda as senhas como hashes `bcrypt-sha256` com um salt individual.
- Isolamento configurável de jogadores, limite de tentativas, tempo limite de autenticação, banimentos temporários de conta/IP, sessões por IP, registro de auditoria, localização e comandos administrativos.
- Versão: Minecraft 1.16.5 · Fabric 0.16.14 · Java 8 · Versão do mod 1.0.0.
- [Download](https://github.com/Codfish789/UniLogin/releases/tag/1.16.5-Fabric) · [`UniLogin-1.0.0-1.16.5-Fabric.jar`](https://github.com/Codfish789/UniLogin/releases/download/1.16.5-Fabric/UniLogin-1.0.0-1.16.5-Fabric.jar) · [SHA-256](https://github.com/Codfish789/UniLogin/releases/download/1.16.5-Fabric/SHA256SUMS.txt)

Antes da instalação, confira se o SHA-256 do JAR corresponde ao valor no arquivo anexo `SHA256SUMS.txt`. Antes de atualizar, pare o servidor e faça um backup conjunto do mundo, das configurações e do banco de dados.

Em servidores dedicados com `online-mode=true`, o UniLogin pula sua própria etapa de login por padrão. Mantenha essa opção em `server.properties`. Para exigir uma senha adicional, após a primeira inicialização, defina `auth.enableInOnlineMode` como `true` em `config/unilogin/config.json`. Altere também `premium.policy` do valor padrão `"PREMIUM_AUTO_PASS"` para `"REQUIRE_ALL"`.

## Uso

### Instalação

1. Instale o Minecraft 1.16.5 com Fabric 0.16.14. Instale também uma versão compatível da Fabric API onde você instalar o UniLogin.
2. Coloque `UniLogin-1.0.0-1.16.5-Fabric.jar` na pasta `mods/` do servidor.
3. Para usar a GUI de login opcional, coloque também o mesmo jar no diretório `mods/` do cliente.
4. Inicie o servidor. Na primeira inicialização, o UniLogin cria sua configuração e banco de dados em `config/unilogin/`.

Com o complemento de cliente instalado, a tela de login é exibida quando o servidor a solicita; sem o complemento de cliente, os comandos de chat continuam totalmente utilizáveis.

> A opção **Lembrar senha** salva a senha em `config/unilogin/client.json` com ofuscação reversível. Qualquer pessoa que consiga ler esse arquivo pode recuperar a senha. Mantenha essa opção desativada em computadores compartilhados.

### Primeira conexão

O modo de isolamento padrão é `void`: o jogador é movido para a dimensão de data-pack `unilogin:void` no modo SPECTATOR e não pode se mover nem interagir até a autenticação. `lockdown` está disponível como alternativa explícita.

- Registre-se no chat: `/register <password> <confirm>`.
- Faça login no chat: `/login <password>` (alias: `/l <password>`).
- Com o complemento de cliente instalado, `/login gui` (ou o aviso) abre a tela de login. A tela pode alternar para comandos de chat ou desconectar.
- Após a autenticação bem-sucedida, o jogador retorna à sua posição e ao seu modo de jogo originais e pode se mover e interagir normalmente.
- `/logout` retorna o jogador ao estado bloqueado.
- O tempo limite de autenticação padrão é de 60 segundos e o limite de tentativas padrão é 3.

### Comandos

| Comando | Descrição |
|---|---|
| `/register <password> <confirm>` | Cria uma conta e faz login. |
| `/login <password>`, `/l <password>` | Faz login com uma senha. |
| `/login gui`, `/unilogin gui` | Abre a tela de login (requer o complemento de cliente). |
| `/logout` | Faz logout e retorna ao estado bloqueado. |
| `/changepassword <old> <new>` | Altera a senha da conta. |
| `/unregister <password>` | Exclui sua própria conta se essa opção estiver habilitada. |
| `/unilogin info`, `register`, `unregister`, `changepassword`, `forcelogin`, `unban`, `binduuid`, `migrate`, `reload`, `purge` | Comandos de administrador (nível de permissão 4 por padrão). |

- As senhas têm de 6 a 64 caracteres e podem conter letras, dígitos e `_ . - ! @ # % ^ & * + = ?`. Uma senha não pode ser igual ao nome de usuário nem constar na lista integrada de senhas comuns.
- Configuração: `config/unilogin/config.json`. Abrange o tempo limite e as tentativas de autenticação, o modo de isolamento, a exibição e o intervalo dos lembretes, o armazenamento, os banimentos, as sessões, a localização e as opções relacionadas. Reinicie o servidor ou execute `/unilogin reload` para aplicar as alterações suportadas.
- Armazenamento: SQLite é usado por padrão em `config/unilogin/`; H2, MySQL/MariaDB e PostgreSQL são suportados via configuração.
- Para conexões diretas, defina `proxy.mode` como `NONE`. O UniLogin ainda não oferece encaminhamento de IP para `BUNGEE` ou `VELOCITY`. Nos dois modos, o servidor não considera o endereço do proxy como o IP do jogador e desativa sessões, bloqueios e limites de cadastro por IP.
- Esta versão inclui o **H2 2.2.224**. Antes de atualizar ou trocar de carregador de mods, pare o servidor e faça um backup do banco de dados. Verifique a compatibilidade da versão do mecanismo do H2, do formato de arquivo e dos nomes das classes no JAR. Esses nomes podem mudar mesmo que a versão do H2 seja a mesma. Se houver incompatibilidade, use a versão e o JAR originais para exportar os dados de uma cópia para SQL. Importe o SQL em um novo banco de dados na versão de destino. Não sobrescreva os arquivos originais.

## Como funciona

- **Autoridade do servidor.** O estado da conta, os desafios, os prazos, os contadores de tentativas e os banimentos ficam no servidor. A GUI do cliente é apenas uma visualização; o servidor nunca confia em uma marca "authenticated" fornecida pelo cliente.
- Clientes compatíveis com o protocolo 1 protegem as solicitações de autenticação em `unilogin:auth` com RSA-2048 OAEP-SHA-256 e AES-128-GCM. Os comandos de chat não usam essa criptografia.
- **Isolamento.** Jogadores não autenticados são bloqueados antes do início do jogo normal. No modo `void`, o mod usa uma dimensão pura de data-pack (`unilogin:void`; sem registro de dimensão Java), coloca o jogador em SPECTATOR em uma âncora privada e congela movimento e interação. No modo `lockdown`, o jogador permanece em sua posição e modo de jogo originais, com todo movimento, interação e acesso a contêineres bloqueados. Olhar com o mouse é permitido; qualquer desvio de posição é corrigido imediatamente.
- **Privacidade e recuperação no estado bloqueado.** Durante o bloqueio, o UniLogin descarta as mensagens de chat públicas e privadas destinadas ao jogador. Após a autenticação, ele recebe apenas mensagens novas. Durante o bloqueio, o jogador não vê as entradas dos demais jogadores na lista da tecla Tab nem os dados de placar, equipe e barra de chefe deles. A tela continua exibindo lembretes por meio de títulos, subtítulos e da barra de ação. Após a autenticação, a posição, o modo de jogo e os metadados originais são restaurados; `/logout` os oculta novamente. A recuperação ao reconectar devolve a um local seguro os jogadores presos no vazio.
- **Chat e GUI.** O servidor conduz o mesmo fluxo com comandos de chat e mensagens localizadas de título/barra de ação do vanilla. Se o complemento de cliente estiver instalado, `/login gui` abre a tela de login; caso contrário, o fluxo de chat continua totalmente utilizável.
- Para cada versão do Minecraft, os carregadores compatíveis compartilham o protocolo 1, o esquema 1 e a API 1.0.0. Antes de reutilizar dados, verifique o tipo de banco de dados, o esquema e o formato dos arquivos. Se instalar o complemento do cliente, use a mesma versão do Minecraft e o mesmo carregador do servidor.

## Compilação

- Execute o wrapper do Gradle 8.8 incluído no projeto com o **JDK 17**. A primeira compilação exige acesso à rede para baixar as dependências.
- A compilação gera bytecode compatível com Java 8.
- Compile o Universal Jar:

```bash
./gradlew clean build
```

No Windows, use `gradlew.bat clean build`.

- Instale apenas `build/libs/UniLogin-1.0.0-1.16.5-Fabric.jar`. Arquivos com `dev` ou `dev-shadow` no nome são para desenvolvimento.
- Execute os testes com `./gradlew test`.

## Licença

MITNC-1.0 — consulte [LICENSE](LICENSE).

Os componentes de terceiros incluídos no jar e suas licenças estão listados em [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md).
