package io.github.codfish789.unilogin.core.storage;

import java.sql.DriverManager;
import java.sql.SQLException;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class UniqueViolationTest {
    @Test void distinguishesDuplicateKeysFromOtherIntegrityErrors() {
        assertTrue(UniqueViolation.matches(new SQLException("duplicate", "23505")));
        assertTrue(UniqueViolation.matches(new SQLException("duplicate", "23000", 1062)));
        assertFalse(UniqueViolation.matches(new SQLException("foreign key", "23000", 1452)));
        assertFalse(UniqueViolation.matches(new SQLException("invalid", "23502")));
        assertFalse(UniqueViolation.matches(new SQLException("check failed", "23514")));
        SQLException batch = new SQLException("failed batch");
        batch.setNextException(new SQLException("duplicate", "23505"));
        assertTrue(UniqueViolation.matches(batch));
    }

    @Test void sqliteReportsPrimaryAndUniqueKeysButNotRejectedWrites() throws Exception {
        Class.forName("org.sqlite.JDBC");
        try (java.sql.Connection db = DriverManager.getConnection("jdbc:sqlite::memory:");
             java.sql.Statement sql = db.createStatement()) {
            sql.execute("CREATE TABLE entries (id INTEGER PRIMARY KEY, name TEXT NOT NULL UNIQUE)");
            sql.execute("INSERT INTO entries VALUES (1, 'one')");
            assertTrue(UniqueViolation.matches(assertThrows(SQLException.class,
                    () -> sql.execute("INSERT INTO entries VALUES (1, 'two')"))));
            assertTrue(UniqueViolation.matches(assertThrows(SQLException.class,
                    () -> sql.execute("INSERT INTO entries VALUES (2, 'one')"))));
            assertFalse(UniqueViolation.matches(assertThrows(SQLException.class,
                    () -> sql.execute("INSERT INTO entries VALUES (2, NULL)"))));
            sql.execute("CREATE TRIGGER refuse BEFORE INSERT ON entries BEGIN "
                    + "SELECT RAISE(ABORT, 'primary key unavailable'); END");
            assertFalse(UniqueViolation.matches(assertThrows(SQLException.class,
                    () -> sql.execute("INSERT INTO entries VALUES (2, 'two')"))));
        }
    }
}
