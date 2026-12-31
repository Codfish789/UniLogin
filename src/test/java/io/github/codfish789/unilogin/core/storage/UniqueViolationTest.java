package io.github.codfish789.unilogin.core.storage;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.sql.Statement;
import org.junit.jupiter.api.Test;

public class UniqueViolationTest {
    @Test
    public void recognizesOnlyDuplicateKeysAcrossDrivers() {
        assertTrue(Storage.isUnique(new SQLException("duplicate", "23000", 1062)));
        assertTrue(Storage.isUnique(new SQLException("duplicate", "23505", 0)));
        assertTrue(Storage.isUnique(new SQLException("duplicate", null, 2067)));
        assertFalse(Storage.isUnique(new SQLException("missing parent", "23000", 1452)));
        assertFalse(Storage.isUnique(new SQLException("missing value", "23502", 23502)));
        assertFalse(Storage.isUnique(new SQLException("constraint failed", null, 19)));
        assertFalse(Storage.isUnique(new SQLException("check", "23514", 0)));
        assertFalse(Storage.isUnique(new SQLException()));
    }

    @Test
    public void sqliteTriggerFailureIsNotARegistrationConflict() throws Exception {
        Class.forName("org.sqlite.JDBC");
        try (Connection connection = DriverManager.getConnection("jdbc:sqlite::memory:");
                Statement statement = connection.createStatement()) {
            statement.execute("CREATE TABLE users (id INTEGER PRIMARY KEY, name TEXT NOT NULL UNIQUE)");
            statement.execute("INSERT INTO users VALUES (1, 'first')");
            assertTrue(Storage.isUnique(reject(statement, "INSERT INTO users VALUES (2, 'first')")));
            assertTrue(Storage.isUnique(reject(statement, "INSERT INTO users VALUES (1, 'second')")));
            assertFalse(Storage.isUnique(reject(statement, "INSERT INTO users VALUES (2, NULL)")));
            statement.execute("CREATE TRIGGER veto BEFORE INSERT ON users "
                    + "BEGIN SELECT RAISE(ABORT, 'UNIQUE constraint failed: users.name'); END");
            assertFalse(Storage.isUnique(reject(statement, "INSERT INTO users VALUES (2, 'second')")));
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
