# Third-Party Notices — UniLogin 1.15.2-Forge

The Universal Jar embeds the following unmodified third-party libraries (flat merge, no relocation):

| Library | Version | License | Project |
| --- | --- | --- | --- |
| jBCrypt (`org.mindrot:jbcrypt`) | 0.4 | ISC | https://www.mindrot.org/projects/jBCrypt/ |
| sqlite-jdbc (`org.xerial:sqlite-jdbc`) | 3.46.1.3 | Apache-2.0 | https://github.com/xerial/sqlite-jdbc |
| H2 Database (`com.h2database:h2`) | 2.1.214 | MPL-2.0 or EPL-1.0 | https://h2database.com/ |
| MySQL Connector/J (`com.mysql:mysql-connector-j`) | 8.0.33 | GPL-2.0 with Universal FOSS Exception | https://dev.mysql.com/downloads/connector/j/ |
| MariaDB Connector/J (`org.mariadb.jdbc:mariadb-java-client`) | 3.3.3 | LGPL-2.1-or-later | https://mariadb.com/kb/en/mariadb-connector-j/ |
| PostgreSQL JDBC Driver (`org.postgresql:postgresql`) | 42.7.3 | BSD-2-Clause | https://jdbc.postgresql.org/ |

Notes:

- The sqlite-jdbc native libraries (including `org/sqlite/native/Windows/x86_64/sqlitejdbc.dll`) are embedded
  inside sqlite-jdbc and are distributed under sqlite-jdbc's Apache-2.0 license (SQLite itself is public domain).
- Transitive dependencies of these libraries (JNA, protobuf, caffeine, checkerframework, slf4j-api, commons-logging …)
  are **not** bundled: `bundled { transitive = false }`. An old slf4j-api would break sqlite-jdbc 3.46 (it would take the
  SLF4J 2.x code path and fail with `NoClassDefFoundError: org/slf4j/spi/SLF4JServiceProvider`); without slf4j it falls
  back to `java.util.logging` (verified on the real 1.15.2 Forge server).
- Minecraft, Forge, Mixin, Log4j2, Netty, Brigadier, Gson, authlib and other runtime libraries provided by Forge
  are **not** bundled; they are compile-only / runtime-provided.
- The full license texts of the embedded libraries are available from their upstream projects; UniLogin itself is
  licensed under MITNC-1.0 (see root `LICENSE`).
