# Third-Party Notices

UniLogin is licensed under the **MIT + NO CLAUDE License (MITNC-1.0)** (see `LICENSE`).

This Universal JAR bundles the following third-party libraries (relocated under
`io.github.codfish789.unilogin.libs.*`, except `org.sqlite` which keeps its original package name
for JNI `NativeDB` compatibility):

---

## 1. Xerial sqlite-jdbc 3.46.1.3
- **Artifact:** `org.xerial:sqlite-jdbc:3.46.1.3`
- **Project:** https://github.com/xerial/sqlite-jdbc
- **License:** Apache License, Version 2.0 (https://www.apache.org/licenses/LICENSE-2.0)
- **Notes:** Bundles SQLite native binaries (Public Domain, https://www.sqlite.org/copyright.html).

## 2. H2 Database Engine 2.1.214
- **Artifact:** `com.h2database:h2:2.1.214`
- **Project:** https://www.h2database.com/
- **License:** Dual-licensed under Mozilla Public License 2.0 (MPL-2.0) and Eclipse Public License 1.0 (EPL-1.0).
  Relocated under `io.github.codfish789.unilogin.libs.org.h2`.

## 3. jBCrypt 0.4
- **Artifact:** `org.mindrot:jbcrypt:0.4`
- **Project:** https://www.mindrot.org/projects/jBCrypt/
- **License:** ISC / BSD-style License (Copyright (c) 2006 Damien Miller <djm@mindrot.org>).
  Relocated under `io.github.codfish789.unilogin.libs.org.mindrot`.

## 4. MySQL Connector/J 8.0.33
- **Artifact:** `com.mysql:mysql-connector-j:8.0.33`
- **Project:** https://dev.mysql.com/downloads/connector/j/
- **License:** GNU General Public License, Version 2.0 with the Universal FOSS Exception, Version 1.0.
  Relocated under `io.github.codfish789.unilogin.libs.com.mysql`.

## 5. MariaDB Connector/J 3.1.4
- **Artifact:** `org.mariadb.jdbc:mariadb-java-client:3.1.4`
- **Project:** https://mariadb.com/kb/en/about-mariadb-connector-j/
- **License:** GNU Lesser General Public License, Version 2.1 or later (LGPL-2.1-or-later).
  Relocated under `io.github.codfish789.unilogin.libs.org.mariadb`.

## 6. PostgreSQL JDBC Driver 42.6.0
- **Artifact:** `org.postgresql:postgresql:42.6.0`
- **Project:** https://jdbc.postgresql.org/
- **License:** BSD-2-Clause License (Copyright (c) 1997, PostgreSQL Global Development Group).
  Relocated under `io.github.codfish789.unilogin.libs.org.postgresql`.
