package com.syauth.core.storage;

import java.sql.Connection;
import java.sql.SQLException;

/**
 * Supplies JDBC connections for a repository.
 *
 * <p>All calls are blocking and must only happen on the storage executor thread.
 */
@FunctionalInterface
public interface ConnectionSource {

  /**
   * Opens or leases a connection.
   *
   * @return connection owned by the caller (closed by the caller)
   * @throws SQLException if no connection can be obtained
   */
  Connection getConnection() throws SQLException;
}
