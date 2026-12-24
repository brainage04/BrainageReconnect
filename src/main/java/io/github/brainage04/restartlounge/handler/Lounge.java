/* Copyright (C) 2026 brainage04. SPDX-License-Identifier: GPL-3.0-or-later */
package io.github.brainage04.restartlounge.handler;

import static io.github.brainage04.restartlounge.RestartLounge.CONFIG;

import com.velocitypowered.api.proxy.Player;
import com.velocitypowered.api.proxy.player.TabList;
import io.github.brainage04.restartlounge.RestartLounge;
import io.github.brainage04.restartlounge.protocol.packets.LoungePackets;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import net.elytrium.limboapi.api.player.LimboPlayer;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.TextReplacementConfig;

/** Limbo shares map chunks, but has no entity tracker or player chat. Own only the held sessions here. */
public final class Lounge {
  /** The flat ground that the comment on world.spread-players asks for. Once it is full, players share its cells. */
  private static final int SPREAD_WIDTH = 19;
  private static final int SPREAD_ROWS = 5;
  private final Map<LimboPlayer, Member> members = new HashMap<>();
  // Limbo's own player entity is 1 (LimboImpl.createJoinGamePacket), and a departed player's ID must
  // not be reused, so held sessions get high, increasing IDs.
  private int nextEntityId = 1_000_000;

  public synchronized void join(LimboPlayer player) {
    int slot = 0;
    while (slotUsed(slot)) {
      slot++;
    }
    Member member = new Member(player, this.nextEntityId++, slot, CONFIG.useLimbo);
    this.members.put(player, member);
    if (member.inRoom) {
      player.teleport(member.x, member.y, member.z, member.yaw, member.pitch);
    }
    for (Member other : this.members.values()) {
      show(member, other);
      if (other != member) {
        show(other, member);
      }
    }
    player.getProxyPlayer().sendMessage(RestartLounge.getSerializer().deserialize(CONFIG.messages.lounge.welcome));
  }

  private boolean slotUsed(int slot) {
    for (Member member : this.members.values()) {
      if (member.slot == slot) {
        return true;
      }
    }
    return false;
  }

  private void show(Member viewer, Member subject) {
    Player profile = subject.player.getProxyPlayer();
    LoungePackets.Spawn spawn = new LoungePackets.Spawn(subject.entityId, profile.getUniqueId(),
        subject.x, subject.y, subject.z, subject.yaw, subject.pitch);
    execute(viewer, () -> {
      TabList tab = viewer.player.getProxyPlayer().getTabList();
      // Limbo inserts the local profile without UPDATE_LISTED. Replace it as well as the peers.
      tab.removeEntry(profile.getUniqueId());
      tab.addEntry(tab.buildEntry(profile.getGameProfile(), Component.text(profile.getUsername()), 0,
          2, null, true, 0, true));
      if (viewer != subject && entitiesVisible(viewer, subject)) {
        viewer.player.writePacketAndFlush(spawn); // profile and signed textures must precede spawn
      }
    });
  }

  private static boolean entitiesVisible(Member viewer, Member subject) {
    return viewer.inRoom && subject.inRoom && LoungePackets.supported(viewer.player.getProxyPlayer().getProtocolVersion());
  }

  public synchronized void leave(LimboPlayer player) {
    Member leaving = this.members.remove(player);
    if (leaving == null) {
      return;
    }
    for (Member other : this.members.values()) {
      execute(other, () -> {
        other.player.getProxyPlayer().getTabList().removeEntry(player.getProxyPlayer().getUniqueId());
        if (entitiesVisible(other, leaving)) {
          other.player.writePacketAndFlush(new LoungePackets.Remove(leaving.entityId));
        }
      });
      if (entitiesVisible(leaving, other)) {
        player.writePacket(new LoungePackets.Remove(other.entityId));
      }
    }
    player.getProxyPlayer().getTabList().clearAll();
    player.flushPackets();
  }

  public synchronized void move(LimboPlayer player, double x, double y, double z) {
    Member member = this.members.get(player);
    if (member == null || !member.inRoom || !Double.isFinite(x) || !Double.isFinite(y) || !Double.isFinite(z)) {
      return;
    }
    if (y < member.floorY) {
      member.x = member.spawnX;
      member.y = member.spawnY;
      member.z = member.spawnZ;
      member.yaw = member.spawnYaw;
      member.pitch = CONFIG.world.playerCoords.pitch;
      player.teleport(member.x, member.y, member.z, member.yaw, member.pitch);
      scheduleMovement(member);
      return;
    }
    if (member.x != x || member.y != y || member.z != z) {
      member.x = x;
      member.y = y;
      member.z = z;
      scheduleMovement(member);
    }
  }

  public synchronized void rotate(LimboPlayer player, float yaw, float pitch) {
    Member member = this.members.get(player);
    if (member == null || !member.inRoom || !Float.isFinite(yaw) || !Float.isFinite(pitch)) {
      return;
    }
    if (member.yaw != yaw || member.pitch != pitch) {
      member.yaw = yaw;
      member.pitch = pitch;
      scheduleMovement(member);
    }
  }

  public synchronized void ground(LimboPlayer player, boolean onGround) {
    Member member = this.members.get(player);
    if (member != null) {
      member.onGround = onGround;
    }
  }

  private void scheduleMovement(Member member) {
    if (!member.movementScheduled) {
      member.movementScheduled = true;
      member.player.getScheduledExecutor().schedule(() -> relayMovement(member), 50, TimeUnit.MILLISECONDS);
    }
  }

  private synchronized void relayMovement(Member member) {
    if (this.members.get(member.player) != member) {
      return;
    }
    member.movementScheduled = false;
    LoungePackets.Position position = new LoungePackets.Position(member.entityId, member.x, member.y, member.z,
        member.yaw, member.pitch, member.onGround);
    LoungePackets.Head head = new LoungePackets.Head(member.entityId, member.yaw);
    for (Member other : this.members.values()) {
      if (other != member && entitiesVisible(other, member)) {
        execute(other, () -> {
          other.player.writePacket(position);
          other.player.writePacketAndFlush(head);
        });
      }
    }
  }

  public synchronized void chat(LimboPlayer player, String text) {
    if (!this.members.containsKey(player)) {
      return;
    }
    if (text.startsWith("/")) {
      player.getProxyPlayer().sendMessage(RestartLounge.getSerializer().deserialize(CONFIG.messages.lounge.noCommands));
      return;
    }
    // The typed text goes in last and as plain text, so it cannot add formatting or placeholders.
    Component message = RestartLounge.getSerializer().deserialize(CONFIG.messages.lounge.chat)
        .replaceText(TextReplacementConfig.builder().match("\\{player}|\\{message}").replacement((match, builder) ->
            Component.text(match.group().equals("{player}") ? player.getProxyPlayer().getUsername() : text)).build());
    for (Member member : this.members.values()) {
      execute(member, () -> member.player.getProxyPlayer().sendMessage(message));
    }
  }

  /** Order all cross-player writes on the recipient's event loop, and discard queued work after departure. */
  private void execute(Member member, Runnable action) {
    member.player.getScheduledExecutor().execute(() -> {
      synchronized (this) {
        if (this.members.get(member.player) == member) {
          action.run();
        }
      }
    });
  }

  private static final class Member {
    private final LimboPlayer player;
    private final int entityId;
    private final int slot;
    private final boolean inRoom;
    private final double spawnX, spawnY, spawnZ;
    private final float spawnYaw;
    private final double floorY;
    private double x, y, z;
    private float yaw, pitch;
    private boolean onGround;
    private boolean movementScheduled;

    private Member(LimboPlayer player, int entityId, int slot, boolean inRoom) {
      this.player = player;
      this.entityId = entityId;
      this.slot = slot;
      this.inRoom = inRoom;
      if (!CONFIG.world.spreadPlayers) {
        this.x = CONFIG.world.playerCoords.x;
        this.z = CONFIG.world.playerCoords.z;
        this.yaw = CONFIG.world.playerCoords.yaw;
      } else if (slot < 2) {
        this.x = CONFIG.world.playerCoords.x;
        this.z = CONFIG.world.playerCoords.z + (slot == 0 ? 2 : -2);
        this.yaw = slot == 0 ? 180 : 0;
      } else {
        int cell = (slot - 2) % (SPREAD_WIDTH * SPREAD_ROWS - 1);
        // Skip the first player's (centre, +2) cell.
        if (cell >= 2 * SPREAD_WIDTH + SPREAD_WIDTH / 2) {
          cell++;
        }
        this.x = CONFIG.world.playerCoords.x - SPREAD_WIDTH / 2 + cell % SPREAD_WIDTH;
        this.z = CONFIG.world.playerCoords.z + cell / SPREAD_WIDTH;
        this.yaw = CONFIG.world.playerCoords.yaw;
      }
      this.y = CONFIG.world.playerCoords.y;
      this.pitch = CONFIG.world.playerCoords.pitch;
      this.spawnX = this.x;
      this.spawnY = this.y;
      this.spawnZ = this.z;
      this.spawnYaw = this.yaw;
      // Below the loaded map there is nothing to land on. An empty world has no floor and disables falling.
      this.floorY = CONFIG.world.loadWorld ? CONFIG.world.worldCoords.y : Double.NEGATIVE_INFINITY;
    }
  }
}
