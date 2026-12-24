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

package io.github.brainage04.restartlounge.listener;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.velocitypowered.api.event.player.KickedFromServerEvent;
import com.velocitypowered.api.proxy.Player;
import com.velocitypowered.api.proxy.ServerConnection;
import com.velocitypowered.api.proxy.server.RegisteredServer;
import io.github.brainage04.restartlounge.Fake;
import io.github.brainage04.restartlounge.PluginHarness;
import java.nio.file.Path;
import java.util.Optional;
import net.kyori.adventure.text.Component;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ReconnectListenerTest {

  private static final Component STOPPED = Component.translatable("multiplayer.disconnect.server_shutdown");

  @TempDir
  Path dir;
  private final RegisteredServer survival = Fake.of(RegisteredServer.class);
  private PluginHarness harness;

  @BeforeEach
  void start() {
    this.harness = new PluginHarness(this.dir);
    this.harness.plugin.reload();
  }

  private boolean holds(RegisteredServer current, Component reason) {
    Fake player = new Fake();
    if (current != null) {
      Fake connection = new Fake().answer("getServer", args -> current);
      player.answer("getCurrentServer", args -> Optional.of(Fake.of(ServerConnection.class, connection)));
    }
    return new ReconnectListener(this.harness.plugin).shouldHold(new KickedFromServerEvent(Fake.of(Player.class, player),
        this.survival, reason, false, KickedFromServerEvent.DisconnectPlayer.create(Component.empty())));
  }

  @Test
  void holdsThePlayersOfAServerThatStopsOrCrashes() {
    assertTrue(this.holds(this.survival, STOPPED));
    assertTrue(this.holds(this.survival, Component.text("Server closed")));
    assertTrue(this.holds(this.survival, null), "a crash gives no reason");
  }

  @Test
  void leavesOtherKicksAlone() {
    assertFalse(this.holds(this.survival, Component.text("You are banned")));
  }

  @Test
  void leavesPlayersAloneWhoWereNotOnThatServer() {
    assertFalse(this.holds(null, STOPPED), "their first server is stopping");
    assertFalse(this.holds(null, null), "their first server is down");
    assertFalse(this.holds(Fake.of(RegisteredServer.class), STOPPED), "they were switching to it");
  }

  @Test
  void holdsOnlyPermittedPlayersWhenAPermissionIsRequired() {
    this.harness.set("require-permission", "true");
    this.harness.plugin.reload();
    assertFalse(this.holds(this.survival, STOPPED));
  }
}
