package net.akaritakai.stream.config;

import com.fasterxml.jackson.databind.annotation.JsonDeserialize;
import com.fasterxml.jackson.databind.annotation.JsonPOJOBuilder;
import lombok.Builder;
import lombok.Value;

import java.util.List;

/**
 * Settings for scripts' {@code fetch()}: the config file's {@code scriptFetch} object. A missing object or an
 * empty {@code allowlist} lets scripts fetch nothing.
 */
@Value
@Builder
@JsonDeserialize(builder = ScriptFetchConfig.ScriptFetchConfigBuilder.class)
public class ScriptFetchConfig {
  /** The settings used when the config file has no {@code scriptFetch}: nothing may be fetched. */
  public static final ScriptFetchConfig NONE = builder().build();

  /**
   * Sites scripts may fetch from: each an origin such as {@code https://api.example.com}, optionally with a
   * path prefix such as {@code https://data.example.org/v1/}. The host may start with {@code *.} to allow every
   * subdomain, e.g. {@code https://*.googleusercontent.com/pub/} (but not {@code googleusercontent.com} itself).
   */
  @Builder.Default
  List<String> allowlist = List.of();

  /** Redirects followed per fetch; each one is checked against the allowlist. */
  @Builder.Default
  int maxRedirects = 5;

  @Builder.Default
  long connectTimeoutMs = 10_000;

  /** For the whole fetch, redirects and body included. */
  @Builder.Default
  long timeoutMs = 30_000;

  @Builder.Default
  long maxResponseBytes = 5L * 1024 * 1024;

  @JsonPOJOBuilder(withPrefix = "")
  public static class ScriptFetchConfigBuilder {
  }
}
