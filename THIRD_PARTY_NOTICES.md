# Third-Party Notices — UniLogin 1.21.1-Forge

The Universal Jar embeds the following third-party libraries (non-JNI libraries relocated under `io.github.codfish789.unilogin.libs.*`; `sqlite-jdbc` kept in `org.sqlite` for JNI native-loader compatibility):

| Library | Version | Relocation | License | Project |
| --- | --- | --- | --- | --- |
| jBCrypt (`org.mindrot:jbcrypt`) | 0.4 | `io.github.codfish789.unilogin.libs.jbcrypt` | ISC | https://www.mindrot.org/projects/jBCrypt/ |
| sqlite-jdbc (`org.xerial:sqlite-jdbc`) | 3.46.1.3 | `org.sqlite` (un-relocated for JNI) | Apache-2.0 | https://github.com/xerial/sqlite-jdbc |
| H2 Database (`com.h2database:h2`) | 2.1.214 | `io.github.codfish789.unilogin.libs.h2` | MPL-2.0 or EPL-1.0 | https://h2database.com/ |
| MySQL Connector/J (`com.mysql:mysql-connector-j`) | 8.0.33 | `io.github.codfish789.unilogin.libs.mysql` | GPL-2.0 with Universal FOSS Exception | https://dev.mysql.com/downloads/connector/j/ |
| MariaDB Connector/J (`org.mariadb.jdbc:mariadb-java-client`) | 3.3.3 | `io.github.codfish789.unilogin.libs.mariadb` | LGPL-2.1-or-later | https://mariadb.com/kb/en/mariadb-connector-j/ |
| PostgreSQL JDBC Driver (`org.postgresql:postgresql`) | 42.7.3 | `io.github.codfish789.unilogin.libs.postgresql` | BSD-2-Clause | https://jdbc.postgresql.org/ |

Notes:

- The `sqlite-jdbc` native libraries are embedded inside `sqlite-jdbc` and distributed under its Apache-2.0 license (SQLite itself is public domain).
- Optional/colliding transitive dependencies (JNA, protobuf, Waffle, Caffeine, Checker Framework, SLF4J, commons-logging) and global `META-INF/services/java.sql.Driver` registrations are **not** bundled.
- Minecraft, Forge, Mixin, Log4j2, Netty, Brigadier, Gson, authlib and other runtime libraries provided by Forge are **not** bundled; they are compile-only / runtime-provided.
- The full license texts of the embedded libraries are available from their upstream projects; UniLogin itself is licensed under `MITNC-1.0` (see root `LICENSE` and `META-INF/LICENSE`).
