/*
 * Copyright (C) 2022 - 2025 Elytrium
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

import static io.github.brainage04.restartlounge.RestartLounge.CONFIG;

import com.velocitypowered.api.event.Subscribe;
import com.velocitypowered.api.event.player.KickedFromServerEvent;
import com.velocitypowered.api.proxy.Player;
import com.velocitypowered.api.proxy.server.RegisteredServer;
import net.elytrium.limboapi.api.event.LoginLimboRegisterEvent;
import io.github.brainage04.restartlounge.RestartLounge;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.flattener.ComponentFlattener;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;

public class ReconnectListener {

  public static final PlainTextComponentSerializer SERIALIZER = PlainTextComponentSerializer.builder().flattener(
      ComponentFlattener.basic()
  ).build();

  private final RestartLounge plugin;

  public ReconnectListener(RestartLounge plugin) {
    this.plugin = plugin;
  }

  @Subscribe
  public void onLoginLimboRegister(LoginLimboRegisterEvent event) {
    event.setOnKickCallback(kickEvent -> {
      if (!this.shouldHold(kickEvent)) {
        return false;
      }
      this.plugin.addPlayer(kickEvent.getPlayer(), kickEvent.getServer());
      return true;
    });
  }

  boolean shouldHold(KickedFromServerEvent event) {
    if (!isPlayingOn(event.getPlayer(), event.getServer())) {
      return false;
    }

    // Velocity gives no reason when the connection to the server breaks, as in a crash: it only builds this message for
    // the player (ConnectedPlayer.handleConnectionException(RegisteredServer, Throwable, boolean) in Velocity 4.2.0).
    Component kickReason = event.getServerKickReason().orElse(Component.translatable("velocity.error.connected-server-error"));
    String kickMessage = SERIALIZER.serialize(kickReason);
    boolean match = this.plugin.triggerMessage.matcher(kickMessage).matches();
    if (CONFIG.debug) {
      RestartLounge.getLogger().info("Component: {}", kickReason);
      RestartLounge.getLogger().info("Kick message: {}", kickMessage);
      RestartLounge.getLogger().info("Config: {}", CONFIG.triggerMessage);
      RestartLounge.getLogger().info("Match: {}", match);
    }
    return match && (!CONFIG.requirePermission || event.getPlayer().hasPermission("restartlounge.reconnect"));
  }

  /** kickedDuringServerConnect() is also false for a player who has no server yet (ConnectedPlayer.handleConnectionException). */
  private static boolean isPlayingOn(Player player, RegisteredServer server) {
    return player.getCurrentServer().filter(connection -> connection.getServer().equals(server)).isPresent();
  }
}
