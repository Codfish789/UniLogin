# Third-Party Notices

UniLogin is licensed under the MIT + NO CLAUDE License (MITNC-1.0); see `LICENSE`
(and `META-INF/LICENSE-UniLogin` inside the Universal JAR).

The UniLogin Universal JAR bundles the following third-party runtime libraries.
Non-JNI libraries are relocated under `io.github.codfish789.unilogin.libs.*` to
prevent classpath collisions with Minecraft, mod loaders, and other mods.

| Library | Coordinate | Version | License |
| --- | --- | --- | --- |
| SQLite JDBC Driver | `org.xerial:sqlite-jdbc` | 3.46.1.3 | Apache License 2.0 (includes SQLite public-domain native library and Zentus BSD-style license components) |
| H2 Database Engine | `com.h2database:h2` | 2.2.224 | Mozilla Public License 2.0 or Eclipse Public License 1.0 |
| MySQL Connector/J | `com.mysql:mysql-connector-j` | 8.0.33 | GNU General Public License v2.0 with Universal FOSS Exception v1.0 |
| MariaDB Connector/J | `org.mariadb.jdbc:mariadb-java-client` | 3.3.3 | GNU Lesser General Public License v2.1 or later |
| PostgreSQL JDBC Driver | `org.postgresql:postgresql` | 42.7.3 | BSD 2-Clause License (includes Ongres SCRAM / Stringprep BSD 2-Clause components) |
| HikariCP | `com.zaxxer:HikariCP` | 5.1.0 | Apache License 2.0 |
| BCrypt (at.favre.lib) | `at.favre.lib:bcrypt` | 0.10.2 | Apache License 2.0 |
| Bytes (at.favre.lib) | `at.favre.lib:bytes` | 1.5.0 | Apache License 2.0 |

## License Notes

- **Apache License 2.0** (`sqlite-jdbc`, `HikariCP`, `bcrypt`, `bytes`):
  https://www.apache.org/licenses/LICENSE-2.0
- **Mozilla Public License 2.0 / Eclipse Public License 1.0** (`h2`):
  https://www.mozilla.org/en-US/MPL/2.0/ and https://www.eclipse.org/legal/epl-v10.html
- **GNU General Public License v2.0 with Universal FOSS Exception v1.0** (`mysql-connector-j`):
  https://www.gnu.org/licenses/old-licenses/gpl-2.0.html and https://oss.oracle.com/licenses/universal-foss-exception/
- **GNU Lesser General Public License v2.1+** (`mariadb-java-client`):
  https://www.gnu.org/licenses/old-licenses/lgpl-2.1.html
- **BSD 2-Clause License** (`postgresql`):
  https://opensource.org/licenses/BSD-2-Clause

Full license texts and source code for all bundled open-source libraries are
available from their respective upstream projects and Maven Central coordinates
listed above.
