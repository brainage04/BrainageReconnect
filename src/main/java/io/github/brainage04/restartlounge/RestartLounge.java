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

package io.github.brainage04.restartlounge;

import com.google.inject.Inject;
import com.velocitypowered.api.command.CommandManager;
import com.velocitypowered.api.command.CommandMeta;
import com.velocitypowered.api.event.Subscribe;
import com.velocitypowered.api.event.proxy.ProxyInitializeEvent;
import com.velocitypowered.api.network.ProtocolVersion;
import com.velocitypowered.api.plugin.Dependency;
import com.velocitypowered.api.plugin.Plugin;
import com.velocitypowered.api.plugin.PluginContainer;
import com.velocitypowered.api.plugin.annotation.DataDirectory;
import com.velocitypowered.api.proxy.Player;
import com.velocitypowered.api.proxy.ProxyServer;
import com.velocitypowered.api.proxy.server.RegisteredServer;
import com.velocitypowered.proxy.connection.MinecraftConnection;
import com.velocitypowered.proxy.connection.MinecraftSessionHandler;
import com.velocitypowered.proxy.connection.client.ClientPlaySessionHandler;
import com.velocitypowered.proxy.connection.client.ConnectedPlayer;
import com.velocitypowered.proxy.protocol.packet.BossBarPacket;
import io.github.brainage04.restartlounge.eta.EtaView;
import io.github.brainage04.restartlounge.eta.OutageTracker;
import io.github.brainage04.restartlounge.eta.RestartEstimator;
import io.github.brainage04.restartlounge.eta.RestartHint;
import io.github.brainage04.restartlounge.eta.RestartHistory;
import io.github.brainage04.restartlounge.eta.RestartSample;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.time.Instant;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Collection;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;
import net.elytrium.limboapi.api.Limbo;
import net.elytrium.limboapi.api.LimboFactory;
import net.elytrium.limboapi.api.chunk.Dimension;
import net.elytrium.limboapi.api.chunk.VirtualWorld;
import net.elytrium.limboapi.api.file.WorldFile;
import net.elytrium.limboapi.api.protocol.PacketDirection;
import net.elytrium.limboapi.api.protocol.packets.PacketMapping;
import io.github.brainage04.restartlounge.commands.RestartLoungeCommand;
import io.github.brainage04.restartlounge.handler.ReconnectHandler;
import io.github.brainage04.restartlounge.handler.Lounge;
import io.github.brainage04.restartlounge.listener.ReconnectListener;
import io.github.brainage04.restartlounge.protocol.packets.PlaySound;
import io.github.brainage04.restartlounge.protocol.packets.PlayPing;
import io.github.brainage04.restartlounge.protocol.packets.LoungePackets;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.ComponentSerializer;
import net.kyori.adventure.title.Title;
import org.slf4j.Logger;

@Plugin(
    id = "restartlounge",
    name = "RestartLounge",
    version = BuildConstants.VERSION,
    description = BuildConstants.DESCRIPTION,
    url = "https://github.com/brainage04/RestartLounge",
    authors = {"SkyWatcher_2019", "hevav", "brainage04"},
    dependencies = {@Dependency(id = "limboapi")}
)
public class RestartLounge {

  // As long as LimboImpl.onDisconnect (LimboAPI 1.2.0) waits before releasing the packets a Limbo
  // replaced, for writes still in flight.
  private static final long DISPOSE_DELAY_SECONDS = 10;
  public static volatile Config CONFIG = new Config();
  @Inject
  private static Logger LOGGER;
  private static ComponentSerializer<Component, Component, String> SERIALIZER;
  public Pattern triggerMessage;
  private final ProxyServer server;
  private final Path configPath;
  private final Path dataDirectory;
  private final LimboFactory factory;
  private final CommandMeta commandMeta;
  private final OutageTracker tracker = new OutageTracker(System::nanoTime);
  private RestartHistory history;
  private RestartEstimator estimator;
  private Limbo limbo;
  private final Lounge lounge = new Lounge();

  @Inject
  public RestartLounge(Logger logger, ProxyServer server, @DataDirectory Path dataDirectory) {
    setLogger(logger);
    this.server = server;
    this.commandMeta = server.getCommandManager().metaBuilder("restartlounge").plugin(this).build();

    this.dataDirectory = dataDirectory;
    this.configPath = dataDirectory.resolve("config.yml");

    this.factory = (LimboFactory) this.server.getPluginManager().getPlugin("limboapi").flatMap(PluginContainer::getInstance).orElseThrow();
  }

  public static ComponentSerializer<Component, Component, String> getSerializer() {
    return SERIALIZER;
  }

  private static void setSerializer(ComponentSerializer<Component, Component, String> serializer) {
    SERIALIZER = serializer;
  }

  public static Logger getLogger() {
    return LOGGER;
  }

  private static void setLogger(Logger logger) {
    LOGGER = logger;
  }

  @Subscribe
  public void onProxyInitialization(ProxyInitializeEvent event) {
    this.reload();
  }

  public void reload() {
    // Built from a fresh Config and published only once everything succeeded, so a failed reload changes nothing.
    Config config = new Config();
    config.reload(this.configPath);

    RestartHistory history = this.loadHistory(config);
    RestartEstimator estimator = new RestartEstimator(config.eta.historySize, config.eta.defaultEstimateSeconds * 1000L, history.samples());

    ComponentSerializer<Component, Component, String> serializer = config.serializer.getSerializer();

    Config.World.PlayerCoords playerCoords = config.world.playerCoords;

    VirtualWorld world = this.factory.createVirtualWorld(
        Dimension.valueOf(config.world.dimension), playerCoords.x, playerCoords.y, playerCoords.z, playerCoords.yaw, playerCoords.pitch);

    Pattern triggerMessage;
    try {
      triggerMessage = Pattern.compile(config.triggerMessage);
    } catch (PatternSyntaxException e) {
      throw new IllegalArgumentException("trigger-message is not a valid RegEx: " + config.triggerMessage, e);
    }

    if (config.world.loadWorld) {
      try {
        Path path = this.dataDirectory.resolve(config.world.worldFilePath);
        WorldFile file = this.factory.openWorldFile(config.world.worldFileType, path);

        Config.World.WorldCoords coords = config.world.worldCoords;
        file.toWorld(this.factory, world, coords.x, coords.y, coords.z, config.world.worldLightLevel);
      } catch (IOException e) {
        throw new IllegalArgumentException(e);
      }
    }

    Limbo limbo = this.factory.createLimbo(world)
        .setName("RestartLounge")
        .setShouldRejoin(config.useLimbo)
        .setShouldRespawn(config.useLimbo)
        .setGameMode(config.world.gamemode)
        .registerPacket(PacketDirection.CLIENTBOUND, PlaySound.class, null, new PacketMapping[] {
            new PacketMapping(0x29, ProtocolVersion.MINECRAFT_1_7_2, true),
            new PacketMapping(0x19, ProtocolVersion.MINECRAFT_1_9, true),
            new PacketMapping(0x1a, ProtocolVersion.MINECRAFT_1_13, true),
            new PacketMapping(0x19, ProtocolVersion.MINECRAFT_1_14, true),
            new PacketMapping(0x1a, ProtocolVersion.MINECRAFT_1_15, true),
            new PacketMapping(0x19, ProtocolVersion.MINECRAFT_1_16, true),
            new PacketMapping(0x18, ProtocolVersion.MINECRAFT_1_16_2, true),
            new PacketMapping(0x19, ProtocolVersion.MINECRAFT_1_17, true),
            new PacketMapping(0x16, ProtocolVersion.MINECRAFT_1_19, true),
            new PacketMapping(0x17, ProtocolVersion.MINECRAFT_1_19_1, true),
            new PacketMapping(0x5e, ProtocolVersion.MINECRAFT_1_19_3, true),
            new PacketMapping(0x62, ProtocolVersion.MINECRAFT_1_19_4, true),
            new PacketMapping(0x64, ProtocolVersion.MINECRAFT_1_20_2, true),
            new PacketMapping(0x66, ProtocolVersion.MINECRAFT_1_20_3, true),
            new PacketMapping(0x68, ProtocolVersion.MINECRAFT_1_20_5, true),
            new PacketMapping(0x6f, ProtocolVersion.MINECRAFT_1_21_2, true),
            new PacketMapping(0x6e, ProtocolVersion.MINECRAFT_1_21_5, true),
            new PacketMapping(0x73, ProtocolVersion.MINECRAFT_1_21_9, true),
            new PacketMapping(0x75, ProtocolVersion.MINECRAFT_26_1, true),
            new PacketMapping(0x77, ProtocolVersion.MINECRAFT_26_3, PlaySound.LAST_VERSION, true),
        });
    LoungePackets.register(limbo);
    PlayPing.register(limbo);

    Limbo previous = this.limbo;
    CONFIG = config;
    setSerializer(serializer);
    this.triggerMessage = triggerMessage;
    this.history = history;
    this.estimator = estimator;
    this.limbo = limbo;
    if (previous != null) {
      // Players held in the old Limbo stay there: LimboImpl.dispose (LimboAPI 1.2.0) only marks a
      // Limbo with players in it, and releases it when the last one leaves. A player a kick is spawning into it right
      // now is counted only once their event loop runs the spawn (LimboImpl.spawnPlayerLocal), so disposing at once
      // could release the packets that player is about to be sent.
      this.server.getScheduler().buildTask(this, () -> previous.dispose())
          .delay(DISPOSE_DELAY_SECONDS, TimeUnit.SECONDS)
          .schedule();
    }
    LOGGER.info("{} recorded restart(s) to estimate from", history.samples().size());

    this.server.getEventManager().unregisterListeners(this);
    this.server.getEventManager().register(this, new ReconnectListener(this));
    CommandManager commandManager = this.server.getCommandManager();
    commandManager.unregister("restartlounge");
    commandManager.register(this.commandMeta, new RestartLoungeCommand(this));
  }

  private RestartHistory loadHistory(Config config) {
    Path file = this.dataDirectory.resolve(config.eta.historyFile);
    RestartHistory history = new RestartHistory(file);
    try {
      history.load();
    } catch (IOException e) {
      LOGGER.warn("Ignoring the restart history, starting a new one (the unreadable file is kept as .corrupt)", e);
      try {
        Files.move(file, file.resolveSibling(file.getFileName() + ".corrupt"), StandardCopyOption.REPLACE_EXISTING);
      } catch (IOException moveFailure) {
        LOGGER.warn("Could not set the unreadable restart history aside", moveFailure);
      }
      history = new RestartHistory(file);
    }
    return history;
  }

  public Collection<RegisteredServer> servers() {
    return this.server.getAllServers();
  }

  public RestartEstimator estimator() {
    return this.estimator;
  }

  /** A player of this server is held: joins its running outage or starts one. Pair with {@link #leaveOutage}. */
  public OutageTracker.Outage joinOutage(String serverName) {
    return this.tracker.join(serverName, () -> {
      Path file = this.dataDirectory.resolve("next-restart." + serverName + ".json");
      RestartHint hint = RestartHint.take(file, Instant.now(), Duration.ofSeconds(CONFIG.eta.hintMaxAgeSeconds), LOGGER);
      return new OutageTracker.Start(this.estimator.estimateMillis(serverName, hint.cause(), hint.floorMillis()), hint.cause());
    });
  }

  public void leaveOutage(OutageTracker.Outage outage, String player) {
    if (this.tracker.leave(outage)) {
      LOGGER.info("Hold abandoned: {} was the last held player of {} and left before it answered; nothing recorded",
          player, outage.server());
    }
  }

  public long elapsedMillis(OutageTracker.Outage outage) {
    return this.tracker.elapsedMillis(outage);
  }

  public void backendReachable(OutageTracker.Outage outage) {
    long duration = this.tracker.reach(outage);
    if (duration < 0) {
      return;
    }

    if (duration < CONFIG.eta.minRecordSeconds * 1000L || duration > CONFIG.eta.maxRecordSeconds * 1000L) {
      LOGGER.info("{} reachable after {} s: outside {}..{} s, not recorded", outage.server(), duration / 1000.0,
          CONFIG.eta.minRecordSeconds, CONFIG.eta.maxRecordSeconds);
      return;
    }

    LOGGER.info("{} reachable after {} s of hold (estimate was {} s, cause {})", outage.server(), duration / 1000.0,
        outage.estimateMillis() / 1000.0, outage.cause());
    RestartSample sample = new RestartSample(outage.server(), outage.cause(), duration, Instant.now());
    this.estimator.record(sample);
    RestartHistory history = this.history;
    history.add(sample);
    this.server.getScheduler().buildTask(this, () -> {
      try {
        history.save();
      } catch (IOException e) {
        LOGGER.warn("Could not save the restart history", e);
      }
    }).schedule();
  }

  public Component render(String template, EtaView view) {
    return SERIALIZER.deserialize(view.apply(template));
  }

  public Title renderTitle(Config.Messages.Title title, EtaView view) {
    return Title.title(
        this.render(title.title, view),
        this.render(title.subtitle, view),
        Title.Times.times(Duration.ZERO, Duration.ofSeconds(30), Duration.ZERO)
    );
  }

  public Lounge lounge() {
    return this.lounge;
  }

  public void addPlayer(Player player, RegisteredServer server) {
    ConnectedPlayer connectedPlayer = (ConnectedPlayer) player;
    MinecraftConnection connection = connectedPlayer.getConnection();
    MinecraftSessionHandler minecraftSessionHandler = connection.getActiveSessionHandler();
    if (minecraftSessionHandler != null) {
      if (minecraftSessionHandler instanceof ClientPlaySessionHandler sessionHandler) {
        for (UUID bossBar : sessionHandler.getServerBossBars()) {
          BossBarPacket deletePacket = new BossBarPacket();
          deletePacket.setUuid(bossBar);
          deletePacket.setAction(BossBarPacket.REMOVE);
          connectedPlayer.getConnection().delayedWrite(deletePacket);
        }
        sessionHandler.getServerBossBars().clear();
      }
    }

    connectedPlayer.getTabList().clearAll();
    this.limbo.spawnPlayer(player, new ReconnectHandler(this, server));
  }
}
