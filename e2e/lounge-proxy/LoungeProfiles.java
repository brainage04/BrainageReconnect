/* Copyright (C) 2026 brainage04. SPDX-License-Identifier: GPL-3.0-or-later */
package lounge.e2e;

import com.google.gson.JsonParser;
import com.velocitypowered.api.event.Subscribe;
import com.velocitypowered.api.event.player.GameProfileRequestEvent;
import com.velocitypowered.api.plugin.Plugin;
import com.velocitypowered.api.util.GameProfile;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.UUID;

/** Test-only: give offline clients public, genuinely signed Mojang skin profiles. Never install on a real proxy. */
@Plugin(id = "loungefixture", name = "Lounge e2e profiles", version = "test")
public final class LoungeProfiles {
  @Subscribe
  public void profile(GameProfileRequestEvent event) throws Exception {
    String name = event.getOriginalProfile().getName();
    var fixtures = JsonParser.parseString(Files.readString(Path.of("lounge-profiles.json"))).getAsJsonObject();
    if (!fixtures.has(name)) {
      return;
    }
    var profile = fixtures.getAsJsonObject(name);
    String id = profile.get("id").getAsString().replaceFirst(
        "(........)(....)(....)(....)(............)", "$1-$2-$3-$4-$5");
    var properties = new ArrayList<GameProfile.Property>();
    for (var property : profile.getAsJsonArray("properties")) {
      var p = property.getAsJsonObject();
      properties.add(new GameProfile.Property(p.get("name").getAsString(), p.get("value").getAsString(),
          p.get("signature").getAsString()));
    }
    event.setGameProfile(new GameProfile(UUID.fromString(id), name, properties));
  }
}
