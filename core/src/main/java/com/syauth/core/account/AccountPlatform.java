package com.syauth.core.account;

/**
 * Platform provenance of an account.
 *
 * <p>{@link #JAVA} covers every account created through the standard password flow, including
 * legacy rows written before platform tracking existed. {@link #BEDROCK} marks accounts created for
 * a player whose identity was verified through the Floodgate API.
 */
public enum AccountPlatform {

  /** Standard password-authenticated account (or legacy account without provenance data). */
  JAVA,

  /** Account bound to a Floodgate-verified Bedrock identity. */
  BEDROCK;

  /**
   * Maps a stored database value to a platform constant.
   *
   * @param value stored value, may be null for legacy rows
   * @return mapped platform; {@code null} only when the stored value is null
   * @throws IllegalArgumentException if the stored value is not a known platform
   */
  public static AccountPlatform fromDb(String value) {
    if (value == null) {
      return null;
    }
    return AccountPlatform.valueOf(value);
  }
}
