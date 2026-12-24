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

import io.github.brainage04.restartlounge.Fake;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.slf4j.Logger;

class RestartHintTest {

  private static final Instant NOW = Instant.parse("2026-11-20T13:44:00Z");
  private static final RestartHint NONE = new RestartHint(RestartHint.UNKNOWN, 0);

  @TempDir
  Path dir;
  private final Fake logger = new Fake();

  private RestartHint take(String json) throws IOException {
    Path file = this.dir.resolve("next-restart.survival.json");
    Files.writeString(file, json);
    RestartHint hint = RestartHint.take(file, NOW, Duration.ofMinutes(5), Fake.of(Logger.class, this.logger));
    assertFalse(Files.exists(file), "a hint is about one restart");
    return hint;
  }

  @Test
  void aGoodHintGivesItsCauseAndFloor() throws IOException {
    assertEquals(new RestartHint("update", 200_000), this.take("{\"cause\":\"update\",\"floorMs\":200000,\"at\":\"2026-11-20T13:43:50Z\"}"));
    assertEquals(new RestartHint("crash", 0), this.take("{\"cause\":\"crash\",\"at\":\"2026-11-20T13:44:10Z\"}"), "10 s of clock skew");
    assertEquals(0, this.logger.calls("warn").size());
  }

  @Test
  void noFileIsNoHintAndNothingToReport() {
    assertEquals(NONE, RestartHint.take(this.dir.resolve("absent.json"), NOW, Duration.ofMinutes(5), Fake.of(Logger.class, this.logger)));
    assertEquals(0, this.logger.calls("warn").size());
  }

  @Test
  void aHintThatCannotBeUsedIsReportedAndIgnored() throws IOException {
    List<String> broken = List.of(
        "",
        "{not json",
        "{\"floorMs\":200000,\"at\":\"2026-11-20T13:43:50Z\"}",
        "{\"cause\":\"not a cause!\",\"at\":\"2026-11-20T13:43:50Z\"}",
        "{\"cause\":\"update\",\"at\":\"not a time\"}",
        "{\"cause\":\"update\",\"floorMs\":\"lots\",\"at\":\"2026-11-20T13:43:50Z\"}",
        "{\"cause\":\"update\",\"at\":\"2026-11-20T13:30:00Z\"}",
        "{\"cause\":\"update\",\"at\":\"2026-11-20T14:00:00Z\"}");
    for (int i = 0; i < broken.size(); i++) {
      assertEquals(NONE, this.take(broken.get(i)), broken.get(i));
      assertEquals(i + 1, this.logger.calls("warn").size(), broken.get(i));
    }
  }
}
