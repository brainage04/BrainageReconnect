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

package io.github.brainage04.restartlounge.eta;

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
 * The recorded restarts as JSON, so they survive a proxy restart and other tools can read them, oldest first:
 * {@code {"samples":[{"server":"survival","cause":"unknown","durationMs":44000,"at":"2026-10-17T07:28:32Z"}]}}.
 */
public final class RestartHistory {

  /** Per server and cause, so frequent restarts of one do not push out the rare ones of another. */
  public static final int MAX_SAMPLES = 50;
  private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

  private final Path file;
  private final List<RestartSample> samples = new ArrayList<>();

  public RestartHistory(Path file) {
    this.file = file;
  }

  public synchronized void load() throws IOException {
    if (!Files.exists(this.file)) {
      return;
    }
    try (Reader reader = Files.newBufferedReader(this.file, StandardCharsets.UTF_8)) {
      for (JsonElement element : GSON.fromJson(reader, JsonObject.class).getAsJsonArray("samples")) {
        JsonObject sample = element.getAsJsonObject();
        this.add(new RestartSample(sample.get("server").getAsString(), sample.get("cause").getAsString(),
            sample.get("durationMs").getAsLong(), Instant.parse(sample.get("at").getAsString())));
      }
    } catch (RuntimeException e) {
      throw new IOException("Unreadable restart history " + this.file + ": " + e, e);
    }
  }

  public synchronized List<RestartSample> samples() {
    return List.copyOf(this.samples);
  }

  public synchronized void add(RestartSample added) {
    this.samples.add(added);
    List<RestartSample> alike = this.samples.stream()
        .filter(sample -> sample.server().equals(added.server()) && sample.cause().equals(added.cause())).toList();
    if (alike.size() > MAX_SAMPLES) {
      this.samples.remove(alike.getFirst());
    }
  }

  /** Writes through a temp file and a rename, so a reader never sees half a file. */
  public synchronized void save() throws IOException {
    JsonArray array = new JsonArray();
    for (RestartSample sample : this.samples) {
      JsonObject object = new JsonObject();
      object.addProperty("server", sample.server());
      object.addProperty("cause", sample.cause());
      object.addProperty("durationMs", sample.durationMillis());
      object.addProperty("at", sample.at().toString());
      array.add(object);
    }
    JsonObject root = new JsonObject();
    root.add("samples", array);
    Files.createDirectories(this.file.toAbsolutePath().getParent());
    Path temp = this.file.resolveSibling(this.file.getFileName() + ".tmp");
    try (Writer writer = Files.newBufferedWriter(temp, StandardCharsets.UTF_8)) {
      GSON.toJson(root, writer);
    }
    Files.move(temp, this.file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
  }
}
