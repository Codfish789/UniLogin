# Third-party notices

UniLogin itself is licensed under MITNC-1.0 (see `LICENSE`). The Universal Jar
embeds the following third-party libraries, unmodified, inside a nested
`unilogin-libs.jar` loaded exclusively by UniLogin's isolated `URLClassLoader`
(keeping Forge's root classpath free of colliding drivers) on Minecraft 1.12.2 / Forge 14.23.5.2860 / Java 8:

| Library | Version | Licence | Project |
| --- | --- | --- | --- |
| jBCrypt | 0.4 | ISC | https://www.mindrot.org/projects/jBCrypt/ |
| sqlite-jdbc | 3.46.1.3 | Apache-2.0 | https://github.com/xerial/sqlite-jdbc |
| H2 Database Engine | 2.1.214 | MPL-2.0 or EPL-1.0 | https://h2database.com/ |
| MySQL Connector/J | 8.0.33 | GPL-2.0 with Universal FOSS Exception | https://dev.mysql.com/downloads/connector/j/ |
| MariaDB Connector/J | 3.3.3 | LGPL-2.1 | https://mariadb.com/kb/en/about-mariadb-connector-j/ |
| PostgreSQL JDBC Driver | 42.7.3 | BSD-2-Clause | https://jdbc.postgresql.org/ |

The libraries are used only as build/runtime dependencies and are not modified.
Each retains its own copyright and licence notices in its upstream artefact.
MySQL Connector/J is distributed under GPL-2.0 with the Universal FOSS
Exception; users who redistribute UniLogin are responsible for complying with
the licences of these bundled dependencies. If you prefer not to bundle a
driver, remove it from the `bundled` configuration in `build.gradle` and
provide it on the server classpath instead.
