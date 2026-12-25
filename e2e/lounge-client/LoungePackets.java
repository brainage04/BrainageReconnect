/* Copyright (C) 2026 brainage04. SPDX-License-Identifier: GPL-3.0-or-later */
package lounge.e2e.mixin;

import lounge.e2e.Evidence;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.network.protocol.game.ClientboundLoginPacket;
import net.minecraft.network.protocol.game.ClientboundRespawnPacket;
import net.minecraft.network.protocol.game.ClientboundSoundPacket;
import net.minecraft.network.protocol.game.ClientboundSystemChatPacket;
import net.minecraft.network.protocol.game.ClientboundSetActionBarTextPacket;
import net.minecraft.network.protocol.game.ClientboundSetTitleTextPacket;
import net.minecraft.network.protocol.ping.ClientboundPongResponsePacket;
import net.minecraft.util.Util;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ClientPacketListener.class)
public class LoungePackets {
  @Inject(method = "handlePongResponse", at = @At("TAIL"))
  private void lounge$pong(ClientboundPongResponsePacket packet, CallbackInfo ci) {
    Evidence.event("pong_response_ms", Util.getMillis() - packet.time());
  }

  @Inject(method = "handleSoundEvent", at = @At("TAIL"))
  private void lounge$sound(ClientboundSoundPacket packet, CallbackInfo ci) {
    Evidence.event("sound", packet.getSound().value().location().toString());
  }

  @Inject(method = "handleSystemChat", at = @At("TAIL"))
  private void lounge$chat(ClientboundSystemChatPacket packet, CallbackInfo ci) {
    Evidence.event("chat", packet.content().getString());
  }

  @Inject(method = "setTitleText", at = @At("TAIL"))
  private void lounge$title(ClientboundSetTitleTextPacket packet, CallbackInfo ci) {
    Evidence.event("title", packet.text().getString());
  }

  @Inject(method = "setActionBarText", at = @At("TAIL"))
  private void lounge$actionBar(ClientboundSetActionBarTextPacket packet, CallbackInfo ci) {
    Evidence.event("action_bar", packet.text().getString());
  }

  @Inject(method = "handleLogin", at = @At("TAIL"))
  private void lounge$login(ClientboundLoginPacket packet, CallbackInfo ci) {
    Evidence.event("join", packet.playerId());
  }

  @Inject(method = "handleRespawn", at = @At("TAIL"))
  private void lounge$respawn(ClientboundRespawnPacket packet, CallbackInfo ci) {
    Evidence.event("respawn", "received");
  }
}
