/* Copyright (C) 2026 brainage04. SPDX-License-Identifier: GPL-3.0-or-later */
package io.github.brainage04.restartlounge.protocol.packets;

import com.velocitypowered.api.network.ProtocolVersion;
import com.velocitypowered.proxy.protocol.packet.StatusPingPacket;
import net.elytrium.limboapi.api.Limbo;
import net.elytrium.limboapi.api.protocol.PacketDirection;
import net.elytrium.limboapi.api.protocol.packets.PacketMapping;

/** The debug chart's play-state long echo, distinct from Limbo's server-initiated keepalive. */
public final class PlayPing {
  private PlayPing() { }

  public static void register(Limbo limbo) {
    // Velocity registers this identical eight-byte codec in STATUS only. Limbo otherwise drops play ping requests.
    // IDs: minecraft-data's pc/1.20.2 through pc/26.1 protocol tables, e2e/protocol-776.json (26.2) and
    // e2e/protocol-777.json (26.3, generated from the 26.3 server's packet report).
    // Bound the last mapping to the last verified wire format instead of guessing IDs for future versions.
    limbo.registerPacket(PacketDirection.SERVERBOUND, StatusPingPacket.class, StatusPingPacket::new, new PacketMapping[] {
        new PacketMapping(0x1d, ProtocolVersion.MINECRAFT_1_20_2, false),
        new PacketMapping(0x1e, ProtocolVersion.MINECRAFT_1_20_3, false),
        new PacketMapping(0x21, ProtocolVersion.MINECRAFT_1_20_5, false),
        new PacketMapping(0x23, ProtocolVersion.MINECRAFT_1_21_2, false),
        new PacketMapping(0x24, ProtocolVersion.MINECRAFT_1_21_4, false),
        new PacketMapping(0x25, ProtocolVersion.MINECRAFT_1_21_6, false),
        new PacketMapping(0x26, ProtocolVersion.MINECRAFT_26_1, ProtocolVersion.MINECRAFT_26_3, false)
    });
    limbo.registerPacket(PacketDirection.CLIENTBOUND, StatusPingPacket.class, null, new PacketMapping[] {
        new PacketMapping(0x34, ProtocolVersion.MINECRAFT_1_20_2, true),
        new PacketMapping(0x36, ProtocolVersion.MINECRAFT_1_20_5, true),
        new PacketMapping(0x38, ProtocolVersion.MINECRAFT_1_21_2, true),
        new PacketMapping(0x37, ProtocolVersion.MINECRAFT_1_21_5, true),
        new PacketMapping(0x3c, ProtocolVersion.MINECRAFT_1_21_9, true),
        new PacketMapping(0x3e, ProtocolVersion.MINECRAFT_26_1, true),
        new PacketMapping(0x3f, ProtocolVersion.MINECRAFT_26_3, ProtocolVersion.MINECRAFT_26_3, true)
    });
  }
}
