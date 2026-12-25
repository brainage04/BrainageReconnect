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

package io.github.brainage04.restartlounge.handler;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.velocitypowered.api.network.ProtocolVersion;
import com.velocitypowered.api.proxy.Player;
import com.velocitypowered.api.proxy.server.RegisteredServer;
import com.velocitypowered.api.proxy.server.ServerInfo;
import io.github.brainage04.restartlounge.Fake;
import io.github.brainage04.restartlounge.PluginHarness;
import java.net.InetSocketAddress;
import java.nio.file.Path;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import net.elytrium.limboapi.api.Limbo;
import net.elytrium.limboapi.api.player.LimboPlayer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ReconnectHandlerTest {

  @TempDir
  Path dir;

  @Test
  void aFailureRecordingTheRestartStillSendsThePlayerBack() throws InterruptedException {
    PluginHarness harness = new PluginHarness(this.dir);
    harness.plugin.reload();
    harness.set("check-interval", "10");
    harness.set("join-delay", "10");
    harness.set("min-record-seconds", "0");
    harness.plugin.reload();
    // Saving the restart history goes through the proxy scheduler, which rejects tasks once the proxy shuts down.
    harness.scheduler.answer("buildTask", args -> {
      throw new IllegalStateException("scheduler shut down");
    });

    assertTrue(this.isSentBack(harness, new Fake()), "the player was never sent back to the backend");
    assertFalse(harness.logger.calls("warn").isEmpty());
  }

  @Test
  void theWaitShowsInTheTitleAndTheBossBarOnly() throws InterruptedException {
    PluginHarness harness = new PluginHarness(this.dir);
    harness.plugin.reload();
    harness.set("check-interval", "10");
    harness.set("join-delay", "10");
    harness.plugin.reload();
    Fake proxyPlayer = new Fake();

    assertTrue(this.isSentBack(harness, proxyPlayer), "the player was never sent back to the backend");
    assertFalse(proxyPlayer.calls("showTitle").isEmpty());
    assertFalse(proxyPlayer.calls("showBossBar").isEmpty());
    assertTrue(proxyPlayer.calls("sendActionBar").isEmpty(), "the line above the hotbar repeats the title");
  }

  /** Holds a player whose server answers at once, and waits until they are sent back to it. */
  private boolean isSentBack(PluginHarness harness, Fake proxyPlayer) throws InterruptedException {
    proxyPlayer.answer("getProtocolVersion", version -> ProtocolVersion.MINECRAFT_26_3);
    Fake backend = new Fake()
        .answer("ping", args -> CompletableFuture.completedFuture(null))
        .answer("getServerInfo", args -> new ServerInfo("game", InetSocketAddress.createUnresolved("localhost", 25565)));
    RegisteredServer server = Fake.of(RegisteredServer.class, backend);
    ScheduledExecutorService eventLoop = Executors.newSingleThreadScheduledExecutor();
    CountDownLatch sentBack = new CountDownLatch(1);
    LimboPlayer player = Fake.of(LimboPlayer.class, new Fake()
        .answer("getScheduledExecutor", args -> eventLoop)
        .answer("getProxyPlayer", args -> Fake.of(Player.class, proxyPlayer))
        .answer("disconnect", args -> {
          if (args.length == 1 && args[0] == server) {
            sentBack.countDown();
          }
          return null;
        }));

    ReconnectHandler handler = new ReconnectHandler(harness.plugin, server);
    try {
      eventLoop.execute(() -> handler.onSpawn(Fake.of(Limbo.class), player));
      return sentBack.await(10, TimeUnit.SECONDS);
    } finally {
      eventLoop.shutdownNow();
    }
  }
}
