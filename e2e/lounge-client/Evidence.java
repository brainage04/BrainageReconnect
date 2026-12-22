/* Copyright (C) 2026 brainage04. SPDX-License-Identifier: GPL-3.0-or-later */
package lounge.e2e;

import com.google.gson.Gson;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;

public final class Evidence {
  private static final Gson JSON = new Gson();

  private Evidence() { }

  public static void capture(Minecraft client, Path path) {
    Path renders = Path.of(System.getProperty("lounge.renders")).toAbsolutePath().normalize();
    if (!path.toAbsolutePath().normalize().startsWith(renders)) {
      throw new IllegalArgumentException("Screenshot outside " + renders);
    }
    Screenshot.takeScreenshot(client.gameRenderer.mainRenderTarget(), image -> {
      try (image) {
        image.writeToFile(path);
        event("screenshot", path.toString());
      } catch (Exception e) {
        throw new RuntimeException(e);
      }
    });
  }

  public static synchronized void event(String kind, Object value) {
    try {
      Files.writeString(Path.of(System.getProperty("lounge.log")), JSON.toJson(Map.of(
          "wall", System.currentTimeMillis() / 1000.0, "event", kind, "value", value)) + "\n",
          StandardOpenOption.CREATE, StandardOpenOption.APPEND);
    } catch (Exception e) {
      throw new RuntimeException(e);
    }
  }
}
