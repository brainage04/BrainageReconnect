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

package io.github.brainage04.restartlounge;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.velocitypowered.api.scheduler.Scheduler;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class LimboDisposeTest {

  @TempDir
  Path dir;

  @Test
  void aReloadDisposesOfTheLimboItReplacesOnceSpawnsIntoItHaveStarted() {
    PluginHarness harness = new PluginHarness(this.dir);
    List<Runnable> tasks = new CopyOnWriteArrayList<>();
    Fake builder = new Fake();
    harness.scheduler.answer("buildTask", args -> {
      tasks.add((Runnable) args[1]);
      return Fake.of(Scheduler.TaskBuilder.class, builder);
    });
    harness.plugin.reload();
    harness.plugin.reload();
    harness.plugin.reload();

    assertEquals(3, harness.limbos.size());
    // A kick handled during the reload may still be spawning its player into the replaced Limbo.
    assertEquals(0, harness.limbos.get(0).calls("dispose").size());
    assertEquals(0, harness.limbos.get(1).calls("dispose").size());
    assertEquals(2, builder.calls("schedule").size());
    assertEquals(List.of(10L, TimeUnit.SECONDS), Arrays.asList(builder.calls("delay").get(0)));

    tasks.forEach(Runnable::run);
    assertEquals(1, harness.limbos.get(0).calls("dispose").size());
    assertEquals(1, harness.limbos.get(1).calls("dispose").size());
    assertEquals(0, harness.limbos.get(2).calls("dispose").size());
  }
}
