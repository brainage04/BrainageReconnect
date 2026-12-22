/* Copyright (C) 2026 brainage04. SPDX-License-Identifier: GPL-3.0-or-later */
package lounge.e2e.mixin;

import lounge.e2e.Evidence;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.PlayerInfo;
import org.spongepowered.asm.mixin.Mixin;
import net.minecraft.network.protocol.ping.ServerboundPingRequestPacket;
import net.minecraft.util.Util;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Test-only observer and file-controlled keyboard input, loaded by two actual Minecraft clients. */
@Mixin(Minecraft.class)
public class LoungeClient {
  @Unique private int lounge$ticks;
  @Unique private int lounge$walkUntil;

  @Inject(method = "tick", at = @At("TAIL"))
  private void lounge$tick(CallbackInfo ci) throws Exception {
    Minecraft mc = (Minecraft) (Object) this;
    this.lounge$ticks++;
    if (mc.level == null || mc.player == null || mc.getConnection() == null) {
      return;
    }
    if (Boolean.getBoolean("lounge.ping") && this.lounge$ticks % 20 == 0) {
      long now = Util.getMillis();
      mc.getConnection().send(new ServerboundPingRequestPacket(now));
      Evidence.event("ping_request", now);
    }
    Path control = Path.of(System.getProperty("lounge.control"));
    Path capture = control.resolve("capture");
    if (Files.exists(capture)) {
      Path target = Path.of(Files.readString(capture).strip());
      Files.delete(capture);
      Evidence.capture(mc, target);
    }
    Path chat = control.resolve("chat");
    if (Files.exists(chat)) {
      String text = Files.readString(chat).strip();
      Files.delete(chat);
      mc.getConnection().sendChat(text);
      Evidence.event("sent_chat", text);
    }
    Path pose = control.resolve("pose");
    if (Files.exists(pose)) {
      String[] values = Files.readString(pose).strip().split(" ");
      Files.delete(pose);
      mc.player.setPos(Double.parseDouble(values[0]), Double.parseDouble(values[1]), Double.parseDouble(values[2]));
      mc.player.setYRot(Float.parseFloat(values[3]));
      mc.player.setXRot(Float.parseFloat(values[4]));
      Evidence.event("set_pose", String.join(" ", values));
    }
    Path walk = control.resolve("walk");
    if (Files.exists(walk)) {
      this.lounge$walkUntil = this.lounge$ticks + Integer.parseInt(Files.readString(walk).strip());
      Files.delete(walk);
    }
    mc.options.keyUp.setDown(this.lounge$ticks < this.lounge$walkUntil);
    mc.options.keyJump.setDown(this.lounge$ticks < this.lounge$walkUntil && Files.exists(control.resolve("jump")));
    mc.options.keyPlayerList.setDown(Files.exists(control.resolve("tab")));
    if (this.lounge$ticks % 10 != 0) {
      return;
    }
    Map<String, Object> snapshot = new LinkedHashMap<>();
    snapshot.put("self", Map.of("x", mc.player.getX(), "y", mc.player.getY(), "z", mc.player.getZ(),
        "yaw", mc.player.getYRot(), "pitch", mc.player.getXRot()));
    ArrayList<Object> tab = new ArrayList<>();
    for (PlayerInfo info : mc.getConnection().getListedOnlinePlayers()) {
      tab.add(Map.of("name", info.getProfile().name(), "uuid", info.getProfile().id().toString(),
          "textures", info.getProfile().properties().containsKey("textures"), "skin", info.getSkin().toString()));
    }
    snapshot.put("tab", tab);
    ArrayList<Object> entities = new ArrayList<>();
    for (var player : mc.level.players()) {
      if (player != mc.player) {
        entities.add(Map.of("name", player.getName().getString(), "id", player.getId(), "uuid", player.getUUID().toString(),
            "x", player.getX(), "y", player.getY(), "z", player.getZ(), "yaw", player.getYRot(),
            "pitch", player.getXRot(), "head_yaw", player.yHeadRot));
      }
    }
    snapshot.put("entities", entities);
    Evidence.event("snapshot", snapshot);
  }
}
