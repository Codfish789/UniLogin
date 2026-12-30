# Third-Party Notices

UniLogin (`MITNC-1.0`, see `LICENSE`) bundles the following third-party libraries in its Universal JAR.
Non-JNI dependencies are relocated under `io.github.codfish789.unilogin.libs.*` to prevent classpath conflicts.
SQLite JDBC (`org.sqlite`) retains its original package name as required for JNI native library bindings.

## sqlite-jdbc (`org.xerial:sqlite-jdbc:3.46.1.3`)
- Package: `org.sqlite` (JNI native bindings)
- License: Apache License, Version 2.0 (http://www.apache.org/licenses/LICENSE-2.0)
- Copyright (c) Taro L. Saito and contributors

## H2 Database Engine (`com.h2database:h2:2.2.224`)
- Relocated package: `io.github.codfish789.unilogin.libs.org.h2`
- License: Dual licensed under MPL 2.0 or EPL 1.0 (https://www.h2database.com/html/license.html)
- Copyright (c) 2004-2023 H2 Group

## MySQL Connector/J (`com.mysql:mysql-connector-j:8.0.33`)
- Relocated package: `io.github.codfish789.unilogin.libs.com.mysql`
- License: GNU General Public License, Version 2.0 with the Universal FOSS Exception, Version 1.0
- Copyright (c) Oracle and/or its affiliates

## MariaDB Connector/J (`org.mariadb.jdbc:mariadb-java-client:3.3.3`)
- Relocated package: `io.github.codfish789.unilogin.libs.org.mariadb`
- License: GNU Lesser General Public License, Version 2.1 (LGPL-2.1)
- Copyright (c) MariaDB Corporation Ab and contributors

## PostgreSQL JDBC Driver (`org.postgresql:postgresql:42.7.3`)
- Relocated package: `io.github.codfish789.unilogin.libs.org.postgresql`
- License: BSD 2-Clause License
- Copyright (c) 1997-2024 PostgreSQL Global Development Group

## HikariCP (`com.zaxxer:HikariCP:4.0.3`)
- Relocated package: `io.github.codfish789.unilogin.libs.com.zaxxer.hikari`
- License: Apache License, Version 2.0 (http://www.apache.org/licenses/LICENSE-2.0)
- Copyright (c) Brett Wooldridge

## bcrypt & bytes (`at.favre.lib:bcrypt:0.10.2`, `at.favre.lib:bytes:1.5.0`)
- Relocated package: `io.github.codfish789.unilogin.libs.at.favre`
- License: Apache License, Version 2.0 (http://www.apache.org/licenses/LICENSE-2.0)
- Copyright (c) Patrick Favre-Bulle

## SLF4J API (`org.slf4j:slf4j-api:1.7.36`)
- Relocated package `io.github.codfish789.unilogin.libs.org.slf4j`
- MIT License, copyright (c) 2004-2022 QOS.ch
