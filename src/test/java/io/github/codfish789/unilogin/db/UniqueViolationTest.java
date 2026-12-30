package io.github.codfish789.unilogin.db;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.sql.Statement;
import org.junit.Test;

public class UniqueViolationTest {
    @Test
    public void recognizesOnlyDuplicateKeysAcrossDrivers() {
        assertTrue(Storage.isUniqueViolation(new SQLException("duplicate", "23000", 1062)));
        assertTrue(Storage.isUniqueViolation(new SQLException("duplicate", "23505", 0)));
        assertTrue(Storage.isUniqueViolation(new SQLException("duplicate", null, 2067)));
        assertFalse(Storage.isUniqueViolation(new SQLException("missing parent", "23000", 1452)));
        assertFalse(Storage.isUniqueViolation(new SQLException("missing value", "23502", 23502)));
        assertFalse(Storage.isUniqueViolation(new SQLException("constraint failed", null, 19)));
        assertFalse(Storage.isUniqueViolation(new SQLException("check", "23514", 0)));
        assertFalse(Storage.isUniqueViolation(new SQLException()));
    }

    @Test
    public void sqliteTriggerFailureIsNotARegistrationConflict() throws Exception {
        Class.forName("org.sqlite.JDBC");
        try (Connection connection = DriverManager.getConnection("jdbc:sqlite::memory:");
                Statement statement = connection.createStatement()) {
            statement.execute("CREATE TABLE users (id INTEGER PRIMARY KEY, name TEXT NOT NULL UNIQUE)");
            statement.execute("INSERT INTO users VALUES (1, 'first')");
            assertTrue(Storage.isUniqueViolation(reject(statement, "INSERT INTO users VALUES (2, 'first')")));
            assertTrue(Storage.isUniqueViolation(reject(statement, "INSERT INTO users VALUES (1, 'second')")));
            assertFalse(Storage.isUniqueViolation(reject(statement, "INSERT INTO users VALUES (2, NULL)")));
            statement.execute("CREATE TRIGGER veto BEFORE INSERT ON users "
                    + "BEGIN SELECT RAISE(ABORT, 'UNIQUE constraint failed: users.name'); END");
            assertFalse(Storage.isUniqueViolation(reject(statement, "INSERT INTO users VALUES (2, 'second')")));
        }
    }

    private static SQLException reject(Statement statement, String sql) {
        try {
            statement.execute(sql);
        } catch (SQLException expected) {
            return expected;
        }
        throw new AssertionError("Expected statement to fail");
    }
}
