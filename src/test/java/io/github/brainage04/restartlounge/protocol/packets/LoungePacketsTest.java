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

package io.github.brainage04.restartlounge.protocol.packets;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.velocitypowered.api.network.ProtocolVersion;
import com.velocitypowered.proxy.protocol.MinecraftPacket;
import com.velocitypowered.proxy.protocol.ProtocolUtils;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** The two versions put an entity's position in different layouts, and number the player's entity type differently. */
class LoungePacketsTest {

  private static ByteBuf encode(MinecraftPacket packet, ProtocolVersion version) {
    ByteBuf buf = Unpooled.buffer();
    packet.encode(buf, ProtocolUtils.Direction.CLIENTBOUND, version);
    return buf;
  }

  @Test
  void aSpawnNamesThePlayerEntityTypeOfItsVersion() {
    LoungePackets.Spawn spawn = new LoungePackets.Spawn(5, new UUID(1, 2), 16, 111, 8, 90, 0);
    for (ProtocolVersion version : new ProtocolVersion[] {ProtocolVersion.MINECRAFT_26_2, ProtocolVersion.MINECRAFT_26_3}) {
      ByteBuf buf = encode(spawn, version);
      assertEquals(5, ProtocolUtils.readVarInt(buf));
      assertEquals(new UUID(1, 2), ProtocolUtils.readUuid(buf));
      assertEquals(version == ProtocolVersion.MINECRAFT_26_2 ? 156 : 159, ProtocolUtils.readVarInt(buf));
      assertEquals(16, buf.readDouble());
      assertEquals(111, buf.readDouble());
      assertEquals(8, buf.readDouble());
      assertEquals(5, buf.readableBytes(), "no velocity, three angles and no data");
    }
  }

  @Test
  void aPositionHasADeltaIn262AndAPathTypeIn263() {
    LoungePackets.Position position = new LoungePackets.Position(5, 16, 111, 8, 90, 10, true);
    ByteBuf before = encode(position, ProtocolVersion.MINECRAFT_26_2);
    assertEquals(5, ProtocolUtils.readVarInt(before));
    assertEquals(16, before.readDouble());
    before.skipBytes(2 * Double.BYTES + 3 * Double.BYTES);
    assertEquals(90, before.readFloat());
    assertEquals(Float.BYTES + 1, before.readableBytes());

    ByteBuf after = encode(position, ProtocolVersion.MINECRAFT_26_3);
    assertEquals(5, ProtocolUtils.readVarInt(after));
    assertEquals(0, ProtocolUtils.readVarInt(after), "a linear path");
    assertEquals(16, after.readDouble());
    after.skipBytes(2 * Double.BYTES);
    assertEquals(90, after.readFloat());
    assertEquals(Float.BYTES + 1, after.readableBytes());
  }
}
