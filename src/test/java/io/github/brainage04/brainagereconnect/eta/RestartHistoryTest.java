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

package io.github.brainage04.brainagereconnect.eta;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class RestartHistoryTest {

  @TempDir
  Path dir;

  @Test
  void aMissingFileIsAnEmptyHistory() throws IOException {
    RestartHistory history = new RestartHistory(this.dir.resolve("restarts.json"));
    history.load();
    assertTrue(history.durations().isEmpty());
  }

  @Test
  void roundTripsThroughTheFile() throws IOException {
    Path file = this.dir.resolve("data").resolve("restarts.json");
    RestartHistory history = new RestartHistory(file);
    history.add(44_000, Instant.parse("2026-10-17T07:28:32Z"));
    history.add(51_500, Instant.parse("2026-10-17T09:00:00Z"));
    history.save();
    assertFalse(Files.exists(file.resolveSibling("restarts.json.tmp")));

    RestartHistory again = new RestartHistory(file);
    again.load();
    assertEquals(List.of(44_000L, 51_500L), again.durations());
    String text = Files.readString(file);
    assertTrue(text.contains("\"durationMs\": 44000"), text);
    assertTrue(text.contains("2026-10-17T07:28:32Z"), text);
  }

  @Test
  void keepsOnlyTheNewestFifty() throws IOException {
    RestartHistory history = new RestartHistory(this.dir.resolve("restarts.json"));
    for (int i = 1; i <= 60; i++) {
      history.add(i * 1000L, Instant.EPOCH);
    }
    assertEquals(RestartHistory.MAX_SAMPLES, history.durations().size());
    assertEquals(11_000L, history.durations().get(0));
    assertEquals(60_000L, history.durations().get(49));
  }

  @Test
  void aCorruptFileIsReportedNotSwallowed() throws IOException {
    Path file = this.dir.resolve("restarts.json");
    Files.writeString(file, "{not json");
    assertThrows(IOException.class, () -> new RestartHistory(file).load());
    Files.writeString(file, "{\"samples\":[{\"durationMs\":\"abc\"}]}");
    assertThrows(IOException.class, () -> new RestartHistory(file).load());
  }

  @Test
  void ignoresNonPositiveDurationsInTheFile() throws IOException {
    Path file = this.dir.resolve("restarts.json");
    Files.writeString(file, "{\"samples\":[{\"durationMs\":0},{\"durationMs\":30000}]}");
    RestartHistory history = new RestartHistory(file);
    history.load();
    assertEquals(List.of(30_000L), history.durations());
  }
}
