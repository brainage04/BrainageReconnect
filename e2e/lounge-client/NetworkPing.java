/* Copyright (C) 2026 brainage04. SPDX-License-Identifier: GPL-3.0-or-later */
package lounge.e2e.mixin;

import java.util.Map;
import lounge.e2e.Evidence;
import net.minecraft.client.multiplayer.ClientCommonPacketListenerImpl;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.common.ClientboundKeepAlivePacket;
import net.minecraft.network.protocol.common.ServerboundKeepAlivePacket;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ClientCommonPacketListenerImpl.class)
public class NetworkPing {
  @Inject(method = "handleKeepAlive", at = @At("HEAD"))
  private void lounge$keepalive(ClientboundKeepAlivePacket packet, CallbackInfo ci) {
    Evidence.event("keepalive_receive", Map.of("key", packet.getId(), "mono_ns", System.nanoTime()));
  }

  @Inject(method = "send", at = @At("HEAD"))
  private void lounge$send(Packet<?> packet, CallbackInfo ci) {
    if (packet instanceof ServerboundKeepAlivePacket keepalive) {
      Evidence.event("keepalive_reply", Map.of("key", keepalive.getId(), "mono_ns", System.nanoTime()));
    }
  }
}
