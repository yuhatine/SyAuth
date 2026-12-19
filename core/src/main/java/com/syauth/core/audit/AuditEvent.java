package com.swiftlogin.core.audit;

import java.util.Objects;

/**
 * Immutable security audit log event record.
 *
 * @param at timestamp in milliseconds since epoch (UTC)
 * @param type event classification
 * @param nameLower normalized username if applicable
 * @param ip client IP address if applicable and privacy allows
 * @param detail sanitized short code or event context (never passwords or secret credentials)
 */
public record AuditEvent(long at, AuditType type, String nameLower, String ip, String detail) {

  public AuditEvent {
    Objects.requireNonNull(type, "type cannot be null");
  }
}
