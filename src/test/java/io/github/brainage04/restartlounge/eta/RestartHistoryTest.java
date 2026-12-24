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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;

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

  private static RestartSample sample(String server, long millis) {
    return new RestartSample(server, RestartHint.UNKNOWN, millis, Instant.parse("2026-10-17T07:28:32Z"));
  }

  @Test
  void roundTripsThroughTheFile() throws IOException {
    Path file = this.dir.resolve("data").resolve("restarts.json");
    RestartHistory history = new RestartHistory(file);
    history.load();
    assertEquals(List.of(), history.samples(), "no file yet");
    history.add(sample("survival", 44_000));
    history.add(new RestartSample("lobby", "update", 51_500, Instant.parse("2026-10-17T09:00:00Z")));
    history.save();
    assertFalse(Files.exists(file.resolveSibling("restarts.json.tmp")));

    RestartHistory again = new RestartHistory(file);
    again.load();
    assertEquals(history.samples(), again.samples());
  }

  @Test
  void aBusyServerDoesNotPushOutARareOne() {
    RestartHistory history = new RestartHistory(this.dir.resolve("restarts.json"));
    history.add(sample("lobby", 9_000));
    for (int i = 1; i <= 60; i++) {
      history.add(sample("survival", i * 1000L));
    }
    assertEquals(1 + RestartHistory.MAX_SAMPLES, history.samples().size());
    assertEquals(sample("lobby", 9_000), history.samples().getFirst());
    assertEquals(sample("survival", 11_000), history.samples().get(1));
  }

  @Test
  void anUnreadableFileIsReported() throws IOException {
    Path file = this.dir.resolve("restarts.json");
    for (String text : List.of("", "{not json", "{}", "{\"samples\":[{\"durationMs\":44000,\"at\":\"2026-10-17T07:28:32Z\"}]}",
        "{\"samples\":[{\"server\":\"survival\",\"cause\":\"unknown\",\"durationMs\":0,\"at\":\"2026-10-17T07:28:32Z\"}]}")) {
      Files.writeString(file, text);
      assertThrows(IOException.class, () -> new RestartHistory(file).load(), text);
    }
  }
}
