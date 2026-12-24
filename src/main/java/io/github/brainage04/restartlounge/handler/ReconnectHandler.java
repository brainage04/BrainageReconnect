/*
 * Copyright (C) 2022 - 2026 Elytrium, brainage04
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

import static io.github.brainage04.restartlounge.RestartLounge.CONFIG;

import com.velocitypowered.api.proxy.server.PingOptions;
import com.velocitypowered.api.proxy.server.RegisteredServer;
import com.velocitypowered.proxy.protocol.packet.StatusPingPacket;
import io.github.brainage04.restartlounge.RestartLounge;
import io.github.brainage04.restartlounge.Config;
import io.github.brainage04.restartlounge.eta.EtaView;
import io.github.brainage04.restartlounge.eta.HoldTiming;
import io.github.brainage04.restartlounge.eta.OutageTracker;
import io.github.brainage04.restartlounge.eta.TitleRotation;
import io.github.brainage04.restartlounge.protocol.packets.PlaySound;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.TimeUnit;
import net.elytrium.limboapi.api.Limbo;
import net.elytrium.limboapi.api.LimboSessionHandler;
import net.elytrium.limboapi.api.player.LimboPlayer;
import net.kyori.adventure.bossbar.BossBar;
import net.kyori.adventure.text.Component;

public class ReconnectHandler implements LimboSessionHandler {

  private final PingOptions pingOptions = PingOptions.builder().timeout(Duration.ofMillis(CONFIG.pingTimeout)).build();
  private final RestartLounge plugin;
  private final RegisteredServer server;
  private OutageTracker.Outage outage;
  private LimboPlayer player;
  private BossBar bossBar;
  private boolean connected = true;
  private boolean connecting = false;
  private boolean leaving = false;
  private boolean left = false;
  private int titleIndex = -1;
  private final PlaySound waitSound;
  private final PlaySound connectSound;

  public ReconnectHandler(RestartLounge plugin, RegisteredServer server) {
    this.plugin = plugin;
    this.server = server;
    Config.Sounds sounds = CONFIG.sounds;
    double playerX = CONFIG.world.playerCoords.x;
    double playerY = CONFIG.world.playerCoords.y;
    double playerZ = CONFIG.world.playerCoords.z;
    this.waitSound = new PlaySound(sounds.waiting.name, playerX, playerY, playerZ, sounds.waiting.volume, sounds.waiting.pitch);
    this.connectSound = new PlaySound(sounds.connecting.name, playerX, playerY, playerZ, sounds.connecting.volume, sounds.connecting.pitch);
  }

  @Override
  public void onSpawn(Limbo server, LimboPlayer player) {
    this.player = player;
    this.outage = this.plugin.joinOutage(this.server.getServerInfo().getName());
    this.player.setGameMode(CONFIG.world.gamemode);
    if (CONFIG.useLimbo && CONFIG.world.loadWorld) {
      this.player.enableFalling(); // the client's lounge blocks provide walking/collision, not a frozen zero-speed hold
    } else {
      this.player.disableFalling();
    }
    this.plugin.lounge().join(player);
    this.playSound(this.waitSound);
    this.player.getScheduledExecutor().schedule(this::tick, HoldTiming.checkIntervalMillis(CONFIG.checkInterval), TimeUnit.MILLISECONDS);
    this.tickMessages();
  }

  @Override
  public void onDisconnect() {
    this.connected = false;
    if (this.outage != null && !this.left) {
      this.plugin.lounge().leave(this.player);
      this.left = true;
      this.plugin.leaveOutage(this.outage, this.player.getProxyPlayer().getUsername());
    }
  }

  @Override
  public void onMove(double x, double y, double z) {
    this.waitSound.setPosition(x, y, z);
    this.connectSound.setPosition(x, y, z);
    this.plugin.lounge().move(this.player, x, y, z);
  }

  @Override
  public void onRotate(float yaw, float pitch) {
    this.plugin.lounge().rotate(this.player, yaw, pitch);
  }

  @Override
  public void onGround(boolean onGround) {
    this.plugin.lounge().ground(this.player, onGround);
  }

  @Override
  public void onChat(String message) {
    this.plugin.lounge().chat(this.player, message);
  }

  @Override
  public void onGeneric(Object packet) {
    if (packet instanceof StatusPingPacket) {
      // Echo immediately on the player's event loop, without waiting for a backend check or the next ETA update.
      this.player.writePacketAndFlush(packet);
    }
  }

  private void tick() {
    if (!this.connected) {
      return;
    }

    this.server.ping(this.pingOptions).whenComplete((ping, exception) -> {
      if (exception != null) {
        if (CONFIG.debug) {
          RestartLounge.getLogger()
              .info("{} can't ping {}", this.player.getProxyPlayer().getGameProfile().getName(), this.server.getServerInfo().getName());
        }

        this.player.getScheduledExecutor().schedule(this::tick, HoldTiming.checkIntervalMillis(CONFIG.checkInterval), TimeUnit.MILLISECONDS);
      } else {
        if (!this.connected) {
          return;
        }

        try {
          this.plugin.backendReachable(this.outage);
        } catch (RuntimeException e) {
          RestartLounge.getLogger().warn("Could not record the restart duration, sending {} back anyway",
              this.player.getProxyPlayer().getUsername(), e);
        }
        this.player.getScheduledExecutor().execute(() -> {
          if (!this.connected) {
            return;
          }
          this.connecting = true;
          this.titleIndex = -1;
          this.showEta();
          this.playSound(this.connectSound);
          this.player.getScheduledExecutor().schedule(() -> {
            if (!this.connected) {
              return;
            }
            this.leaving = true;
            this.plugin.lounge().leave(this.player);
            this.clearEta();
            this.player.getProxyPlayer().resetTitle();
            this.player.disconnect(this.server);
          }, CONFIG.joinDelay, TimeUnit.MILLISECONDS);
        });
      }
    });
  }

  private void playSound(PlaySound sound) {
    if (this.player.getProxyPlayer().getProtocolVersion().noGreaterThan(PlaySound.LAST_VERSION)) {
      this.player.writePacketAndFlush(sound);
    }
  }

  private void tickMessages() {
    if (!this.connected) {
      return;
    }

    this.showEta();
    this.player.getScheduledExecutor().schedule(this::tickMessages, HoldTiming.titleIntervalMillis(CONFIG.messages.titles.showDelay), TimeUnit.MILLISECONDS);
  }

  private void showEta() {
    if (this.leaving) {
      return;
    }

    EtaView view = new EtaView(this.plugin.elapsedMillis(this.outage), this.outage.estimateMillis());
    Config.Messages.Bars bars = CONFIG.messages.bars;
    List<Config.Messages.Title> titles;
    String actionBar;
    String bossBarText;
    BossBar.Color color;
    float progress;
    if (this.connecting) {
      titles = CONFIG.messages.titles.connectingTitles;
      actionBar = bars.actionBarConnecting;
      bossBarText = bars.bossBarConnecting;
      color = BossBar.Color.GREEN;
      progress = 1.0f;
    } else if (view.overdue()) {
      titles = CONFIG.messages.titles.overdueTitles;
      actionBar = bars.actionBarOverdue;
      bossBarText = bars.bossBarOverdue;
      color = BossBar.Color.YELLOW;
      progress = 1.0f;
    } else {
      titles = CONFIG.messages.titles.titles;
      actionBar = bars.actionBar;
      bossBarText = bars.bossBar;
      color = BossBar.Color.BLUE;
      progress = view.progress();
    }

    this.titleIndex = TitleRotation.next(this.titleIndex, titles.size());
    if (this.titleIndex >= 0) {
      this.player.getProxyPlayer().showTitle(this.plugin.renderTitle(titles.get(this.titleIndex), view));
    }
    this.player.getProxyPlayer().sendActionBar(this.plugin.render(actionBar, view));
    Component name = this.plugin.render(bossBarText, view);
    if (this.bossBar == null) {
      this.bossBar = BossBar.bossBar(name, progress, color, BossBar.Overlay.NOTCHED_20);
      this.player.getProxyPlayer().showBossBar(this.bossBar);
    } else {
      this.bossBar.name(name).progress(progress).color(color);
    }
  }

  private void clearEta() {
    if (this.bossBar != null) {
      this.player.getProxyPlayer().hideBossBar(this.bossBar);
      this.bossBar = null;
    }
    this.player.getProxyPlayer().sendActionBar(Component.empty());
  }
}
