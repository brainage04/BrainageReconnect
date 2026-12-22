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

package io.github.brainage04.brainagereconnect.eta;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

/**
 * The recorded restart durations as JSON, so they survive a proxy restart and a deploy script can read them:
 * {@code {"version":1,"samples":[{"durationMs":44000,"at":"2026-10-17T07:28:32Z"}, ...]}} (oldest first, at most
 * {@link #MAX_SAMPLES} kept).
 */
public final class RestartHistory {

  public static final int MAX_SAMPLES = 50;
  private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

  private final Path file;
  private final List<Long> durations = new ArrayList<>();
  private final List<String> times = new ArrayList<>();

  public RestartHistory(Path file) {
    this.file = file;
  }

  public void load() throws IOException {
    this.durations.clear();
    this.times.clear();
    if (!Files.exists(this.file)) {
      return;
    }
    try (Reader reader = Files.newBufferedReader(this.file, StandardCharsets.UTF_8)) {
      JsonObject root = GSON.fromJson(reader, JsonObject.class);
      if (root == null || !root.has("samples")) {
        return;
      }
      for (JsonElement element : root.getAsJsonArray("samples")) {
        JsonObject sample = element.getAsJsonObject();
        long duration = sample.get("durationMs").getAsLong();
        if (duration > 0) {
          this.durations.add(duration);
          this.times.add(sample.has("at") ? sample.get("at").getAsString() : "");
        }
      }
    } catch (RuntimeException e) {
      throw new IOException("Unreadable restart history " + this.file + ": " + e, e);
    }
  }

  public List<Long> durations() {
    return List.copyOf(this.durations);
  }

  public void add(long durationMillis, Instant at) {
    this.durations.add(durationMillis);
    this.times.add(at.toString());
    while (this.durations.size() > MAX_SAMPLES) {
      this.durations.remove(0);
      this.times.remove(0);
    }
  }

  /** Writes through a temp file and a rename, so a reader (the deploy script) never sees half a file. */
  public void save() throws IOException {
    JsonObject root = new JsonObject();
    root.addProperty("version", 1);
    JsonArray samples = new JsonArray();
    for (int i = 0; i < this.durations.size(); i++) {
      JsonObject sample = new JsonObject();
      sample.addProperty("durationMs", this.durations.get(i));
      sample.addProperty("at", this.times.get(i));
      samples.add(sample);
    }
    root.add("samples", samples);
    Files.createDirectories(this.file.toAbsolutePath().getParent());
    Path temp = this.file.resolveSibling(this.file.getFileName() + ".tmp");
    try (Writer writer = Files.newBufferedWriter(temp, StandardCharsets.UTF_8)) {
      GSON.toJson(root, writer);
    }
    Files.move(temp, this.file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
  }
}
