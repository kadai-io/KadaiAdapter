package io.kadai.adapter.camunda.outbox.rest.repository;

public class H2Camunda7OutboxSqlProvider implements Camunda7OutboxSqlProvider {

  // The default outbox H2 URL sets IGNORECASE=TRUE, which makes VARCHAR comparisons
  // case-insensitive. Comparing bytes keeps engine matching exact, like on the other databases.
  private static final String ENGINE_FILTER =
      "and cast(system_engine_identifier as varbinary) = cast(? as varbinary) ";

  @Override
  public String getCreateEventsFilteredBySystemEngineId(String schema, int maxRows) {
    final String sql =
        "select * from %s.event_store where type = ? "
            + "and remaining_retries>0 and blocked_until < ? "
            + ENGINE_FILTER
            + "fetch first %d rows only";
    return String.format(sql, schema, maxRows);
  }

  @Override
  public String getAvailableCreateEvents(String schema, int maxRows) {
    final String sql =
        "select * from %s.event_store where type = ? and (lock_expire < ? or lock_expire is null) "
            + "and remaining_retries>0 and blocked_until < ? "
            + "fetch first %d rows only for update skip locked";
    return String.format(sql, schema, maxRows);
  }

  @Override
  public String getAvailableCreateEventsFilteredBySystemEngineId(String schema, int maxRows) {
    final String sql =
        "select * from %s.event_store where type = ? and (lock_expire < ? or lock_expire is null) "
            + "and remaining_retries>0 and blocked_until < ? "
            + ENGINE_FILTER
            + "fetch first %d rows only for update skip locked";
    return String.format(sql, schema, maxRows);
  }

  @Override
  public String getAllAvailableEvents(String schema) {
    final String sql =
        "select * from %s.event_store where lock_expire < ? or lock_expire is null "
            + "for update skip locked";
    return String.format(sql, schema);
  }

  @Override
  public String getCompleteAndDeleteEventsFilteredBySystemEngineId(String schema, int maxRows) {
    final String sql =
        "select * from %s.event_store where (type = ? OR type = ?) "
            + ENGINE_FILTER
            + "fetch first %d rows only";
    return String.format(sql, schema, maxRows);
  }

  @Override
  public String getAvailableCompleteAndDeleteEvents(String schema, int maxRows) {
    final String sql =
        "select * from %s.event_store where (type = ? OR type = ?) and (lock_expire < ? or"
            + " lock_expire is null)"
            + " fetch first %d rows only for update skip locked";
    return String.format(sql, schema, maxRows);
  }

  @Override
  public String getAvailableCompleteAndDeleteEventsFilteredBySystemEngineId(
      String schema, int maxRows) {
    final String sql =
        "select * from %s.event_store where (type = ? OR type = ?) and (lock_expire < ? or"
            + " lock_expire is null) "
            + ENGINE_FILTER
            + "fetch first %d rows only for update skip locked";
    return String.format(sql, schema, maxRows);
  }

  @Override
  public String getAvailableEventsFilteredByRetries(String schema) {
    final String sql =
        "select * from %s.event_store where remaining_retries = ? and (lock_expire "
            + "< ? or lock_expire is null) for update skip locked";
    return String.format(sql, schema);
  }
}
