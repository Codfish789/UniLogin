# Third-party notices

UniLogin for Minecraft 1.11.2 Forge is licensed under MITNC-1.0 (see [LICENSE](LICENSE)).

The Universal Jar contains a nested `unilogin-libs.jar`. UniLogin loads these
libraries with a dedicated `URLClassLoader` whose parent is the JVM platform
or extension class loader. The build merges library classes and resources
into that archive and filters duplicate metadata and signatures.

| Library | Version | Licence | Project |
| --- | --- | --- | --- |
| jBCrypt | 0.4 | ISC | https://www.mindrot.org/projects/jBCrypt/ |
| sqlite-jdbc | 3.46.1.3 | Apache-2.0 | https://github.com/xerial/sqlite-jdbc |
| H2 Database Engine | 2.1.214 | MPL-2.0 or EPL-1.0 | https://h2database.com/ |
| MySQL Connector/J | 8.0.33 | GPL-2.0 with Universal FOSS Exception | https://dev.mysql.com/downloads/connector/j/ |
| MariaDB Connector/J | 3.3.3 | LGPL-2.1 | https://mariadb.com/kb/en/about-mariadb-connector-j/ |
| PostgreSQL JDBC Driver | 42.7.3 | BSD-2-Clause | https://jdbc.postgresql.org/ |

Each library retains its own licence. The project links above provide the
upstream sources and licence information. MySQL Connector/J is distributed
under GPL-2.0 with the Universal FOSS Exception.
