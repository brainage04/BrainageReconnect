/* Copyright (C) 2026 brainage04. SPDX-License-Identifier: GPL-3.0-or-later */
package io.github.brainage04.restartlounge.protocol.packets;

import com.velocitypowered.api.network.ProtocolVersion;
import com.velocitypowered.proxy.connection.MinecraftSessionHandler;
import com.velocitypowered.proxy.protocol.MinecraftPacket;
import com.velocitypowered.proxy.protocol.ProtocolUtils;
import io.netty.buffer.ByteBuf;
import java.util.UUID;
import net.elytrium.limboapi.api.Limbo;
import net.elytrium.limboapi.api.protocol.PacketDirection;
import net.elytrium.limboapi.api.protocol.packets.PacketMapping;

/**
 * The 26.2 (776) and 26.3 (777) entity wire formats. Other versions retain tab and chat, without guessed registry IDs.
 * IDs: e2e/protocol-776.json and e2e/protocol-777.json, generated from each version's server packet and registry reports.
 */
public final class LoungePackets {
  private LoungePackets() { }

  public static boolean supported(ProtocolVersion version) {
    return version == ProtocolVersion.MINECRAFT_26_2 || version == ProtocolVersion.MINECRAFT_26_3;
  }

  public static void register(Limbo limbo) {
    register(limbo, Spawn.class, 0x01, 0x01);
    register(limbo, Position.class, 0x23, 0x23);
    register(limbo, Head.class, 0x53, 0x55);
    register(limbo, Remove.class, 0x4d, 0x4e);
  }

  private static void register(Limbo limbo, Class<? extends Outbound> type, int id262, int id263) {
    // Only the final mapping may carry a last valid version (Velocity's PacketRegistry); 26.2 ends where 26.3 starts.
    limbo.registerPacket(PacketDirection.CLIENTBOUND, type, null, new PacketMapping[] {
        new PacketMapping(id262, ProtocolVersion.MINECRAFT_26_2, true),
        new PacketMapping(id263, ProtocolVersion.MINECRAFT_26_3, ProtocolVersion.MINECRAFT_26_3, true)
    });
  }

  private abstract static class Outbound implements MinecraftPacket {
    @Override
    public final void decode(ByteBuf buf, ProtocolUtils.Direction direction, ProtocolVersion version) {
      throw new UnsupportedOperationException("Clientbound lounge packet");
    }

    @Override
    public final boolean handle(MinecraftSessionHandler handler) {
      return false;
    }
  }

  public static final class Spawn extends Outbound {
    private final int id;
    private final UUID uuid;
    private final double x, y, z;
    private final float yaw, pitch;

    public Spawn(int id, UUID uuid, double x, double y, double z, float yaw, float pitch) {
      this.id = id;
      this.uuid = uuid;
      this.x = x;
      this.y = y;
      this.z = z;
      this.yaw = yaw;
      this.pitch = pitch;
    }

    @Override
    public void encode(ByteBuf buf, ProtocolUtils.Direction direction, ProtocolVersion version) {
      ProtocolUtils.writeVarInt(buf, this.id);
      ProtocolUtils.writeUuid(buf, this.uuid);
      // minecraft:player in the entity registry: 156 in 26.2, 159 in 26.3
      ProtocolUtils.writeVarInt(buf, version == ProtocolVersion.MINECRAFT_26_2 ? 156 : 159);
      buf.writeDouble(this.x).writeDouble(this.y).writeDouble(this.z);
      buf.writeByte(0); // LpVec3 zero velocity, not the pre-1.21.9 three shorts
      buf.writeByte(angle(this.pitch)).writeByte(angle(this.yaw)).writeByte(angle(this.yaw));
      ProtocolUtils.writeVarInt(buf, 0);
    }
  }

  public static final class Position extends Outbound {
    private final int id;
    private final double x, y, z;
    private final float yaw, pitch;
    private final boolean onGround;

    public Position(int id, double x, double y, double z, float yaw, float pitch, boolean onGround) {
      this.id = id;
      this.x = x;
      this.y = y;
      this.z = z;
      this.yaw = yaw;
      this.pitch = pitch;
      this.onGround = onGround;
    }

    @Override
    public void encode(ByteBuf buf, ProtocolUtils.Direction direction, ProtocolVersion version) {
      ProtocolUtils.writeVarInt(buf, this.id);
      if (version == ProtocolVersion.MINECRAFT_26_2) {
        // PositionMoveRotation: position, zero delta, yaw, pitch
        buf.writeDouble(this.x).writeDouble(this.y).writeDouble(this.z);
        buf.writeDouble(0).writeDouble(0).writeDouble(0);
      } else {
        // 26.3 PositionPath: type LINEAR (0) and its end position, no delta
        ProtocolUtils.writeVarInt(buf, 0);
        buf.writeDouble(this.x).writeDouble(this.y).writeDouble(this.z);
      }
      buf.writeFloat(this.yaw).writeFloat(this.pitch).writeBoolean(this.onGround);
    }
  }

  public static final class Head extends Outbound {
    private final int id;
    private final float yaw;

    public Head(int id, float yaw) {
      this.id = id;
      this.yaw = yaw;
    }

    @Override
    public void encode(ByteBuf buf, ProtocolUtils.Direction direction, ProtocolVersion version) {
      ProtocolUtils.writeVarInt(buf, this.id);
      buf.writeByte(angle(this.yaw));
    }
  }

  public static final class Remove extends Outbound {
    private final int id;

    public Remove(int id) {
      this.id = id;
    }

    @Override
    public void encode(ByteBuf buf, ProtocolUtils.Direction direction, ProtocolVersion version) {
      ProtocolUtils.writeVarInt(buf, 1);
      ProtocolUtils.writeVarInt(buf, this.id);
    }
  }

  private static int angle(float degrees) {
    return (int) Math.floor(degrees * 256.0 / 360.0);
  }
}
