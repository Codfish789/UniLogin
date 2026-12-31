package io.github.codfish789.unilogin.core.storage;

import java.sql.SQLException;
import org.sqlite.SQLiteErrorCode;
import org.sqlite.SQLiteException;

/** Only a duplicate key means that an account already exists. */
final class UniqueViolation {
    private UniqueViolation() {}

    static boolean matches(SQLException error) {
        for (SQLException e = error; e != null; e = e.getNextException()) {
            if (e instanceof SQLiteException) {
                SQLiteErrorCode result = ((SQLiteException) e).getResultCode();
                if (result == SQLiteErrorCode.SQLITE_CONSTRAINT_UNIQUE
                        || result == SQLiteErrorCode.SQLITE_CONSTRAINT_PRIMARYKEY
                        || result == SQLiteErrorCode.SQLITE_CONSTRAINT_ROWID) {
                    return true;
                }
            } else if ("23505".equals(e.getSQLState()) || e.getErrorCode() == 23505
                    || e.getErrorCode() == 1062) {
                return true;
            }
        }
        return false;
    }
}
