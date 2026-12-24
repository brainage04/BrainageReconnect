/*
 * Copyright (C) 2026 brainage04
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <http://www.gnu.org/licenses/>.
 */

package io.github.brainage04.restartlounge.eta;

import com.google.gson.Gson;
import com.google.gson.JsonObject;
import java.io.IOException;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.regex.Pattern;
import org.slf4j.Logger;

/**
 * What a script that stops a backend can say about the restart: its cause and, optionally, the estimate to use until
 * that cause has a recorded restart. Format:
 * {@code {"cause":"update","floorMs":200000,"at":"2026-11-20T13:44:00Z"}}.
 */
public record RestartHint(String cause, long floorMillis) {

  /** The cause of a restart nothing announced. */
  public static final String UNKNOWN = "unknown";

  private static final RestartHint NONE = new RestartHint(UNKNOWN, 0);
  private static final Gson GSON = new Gson();
  private static final Pattern CAUSE = Pattern.compile("[a-z0-9_-]{1,32}");
  /** How far ahead of the proxy's clock a hint may be dated: one further ahead would never go stale. */
  private static final Duration MAX_SKEW = Duration.ofSeconds(30);

  /** Reads and deletes the hint. A missing, broken or badly dated hint must not stop a hold, so it only logs. */
  public static RestartHint take(Path file, Instant now, Duration maxAge, Logger logger) {
    if (!Files.exists(file)) {
      return NONE;
    }
    try {
      RestartHint hint;
      try (Reader reader = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
        hint = parse(GSON.fromJson(reader, JsonObject.class), now, maxAge);
      } finally {
        Files.delete(file);
      }
      return hint;
    } catch (IOException | RuntimeException e) {
      logger.warn("Ignoring the restart hint {}: {}", file, e.toString());
      return NONE;
    }
  }

  private static RestartHint parse(JsonObject root, Instant now, Duration maxAge) {
    if (root == null || !root.has("cause") || !root.has("at")) {
      throw new IllegalArgumentException("it needs a cause and a time (at)");
    }
    String cause = root.get("cause").getAsString();
    if (!CAUSE.matcher(cause).matches()) {
      throw new IllegalArgumentException("the cause must match " + CAUSE + ": " + cause);
    }
    Duration age = Duration.between(Instant.parse(root.get("at").getAsString()), now);
    if (age.compareTo(maxAge) > 0 || age.negated().compareTo(MAX_SKEW) > 0) {
      throw new IllegalArgumentException("it is dated " + root.get("at").getAsString() + " and the proxy's clock says " + now);
    }
    return new RestartHint(cause, root.has("floorMs") ? root.get("floorMs").getAsLong() : 0);
  }
}
