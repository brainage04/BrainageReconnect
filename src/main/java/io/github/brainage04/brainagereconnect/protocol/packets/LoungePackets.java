/* Copyright (C) 2026 brainage04. SPDX-License-Identifier: GPL-3.0-or-later */
package io.github.brainage04.brainagereconnect.protocol.packets;

import com.velocitypowered.api.network.ProtocolVersion;
import com.velocitypowered.proxy.connection.MinecraftSessionHandler;
import com.velocitypowered.proxy.protocol.MinecraftPacket;
import com.velocitypowered.proxy.protocol.ProtocolUtils;
import io.netty.buffer.ByteBuf;
import java.util.UUID;
import net.elytrium.limboapi.api.Limbo;
import net.elytrium.limboapi.api.protocol.PacketDirection;
import net.elytrium.limboapi.api.protocol.packets.PacketMapping;

/** The 26.2 (776) entity wire format. Other versions retain tab and chat, without guessed registry IDs. */
public final class LoungePackets {
  private LoungePackets() { }

  public static boolean supported(ProtocolVersion version) {
    return version == ProtocolVersion.MINECRAFT_26_2;
  }

  public static void register(Limbo limbo) {
    register(limbo, Spawn.class, 0x01);
    register(limbo, Position.class, 0x23);
    register(limbo, Head.class, 0x53);
    register(limbo, Remove.class, 0x4d);
  }

  private static void register(Limbo limbo, Class<? extends Outbound> type, int id) {
    limbo.registerPacket(PacketDirection.CLIENTBOUND, type, null, new PacketMapping[] {
        new PacketMapping(id, ProtocolVersion.MINECRAFT_26_2, ProtocolVersion.MINECRAFT_26_2, true)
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
      ProtocolUtils.writeVarInt(buf, 156); // minecraft:player in the 26.2 entity registry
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
      buf.writeDouble(this.x).writeDouble(this.y).writeDouble(this.z);
      buf.writeDouble(0).writeDouble(0).writeDouble(0);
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
