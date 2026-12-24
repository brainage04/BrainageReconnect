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
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.brainage04.restartlounge.commands.RestartLoungeCommand;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ReloadTest {

  @TempDir
  Path dir;

  @Test
  void aGoodReloadAppliesTheNewConfig() {
    PluginHarness harness = new PluginHarness(this.dir);
    harness.plugin.reload();
    assertEquals(1000, RestartLounge.CONFIG.checkInterval);

    harness.set("check-interval", "777");
    harness.set("trigger-message", "\"(?i)^bye$\"");
    Fake sender = PluginHarness.sender();
    new RestartLoungeCommand(harness.plugin).execute(PluginHarness.invocation(sender, "reload"));

    assertEquals(777, RestartLounge.CONFIG.checkInterval);
    assertEquals("(?i)^bye$", harness.plugin.triggerMessage.pattern());
    assertTrue(PluginHarness.received(sender).contains("RestartLounge reloaded"), PluginHarness.received(sender));
  }

  @Test
  void aFailedReloadKeepsThePreviousConfigAndSaysWhy() {
    PluginHarness harness = new PluginHarness(this.dir);
    harness.plugin.reload();
    String trigger = harness.plugin.triggerMessage.pattern();

    harness.set("check-interval", "777");
    harness.set("trigger-message", "\"(\"");
    Fake sender = PluginHarness.sender();
    new RestartLoungeCommand(harness.plugin).execute(PluginHarness.invocation(sender, "reload"));

    assertEquals(1000, RestartLounge.CONFIG.checkInterval);
    assertEquals(trigger, harness.plugin.triggerMessage.pattern());
    assertEquals(1, harness.limbos.size());
    assertEquals(0, harness.limbos.get(0).calls("dispose").size());
    String received = PluginHarness.received(sender);
    assertTrue(received.contains("Reload failed") && received.contains("RegEx"), received);
    assertFalse(received.contains("Available subcommands"), received);
    assertFalse(harness.logger.calls("error").isEmpty());
  }
}
