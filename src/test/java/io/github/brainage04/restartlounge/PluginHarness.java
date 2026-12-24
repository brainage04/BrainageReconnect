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

package io.github.brainage04.restartlounge;

import com.velocitypowered.api.command.CommandSource;
import com.velocitypowered.api.command.SimpleCommand;
import com.velocitypowered.api.permission.Tristate;
import com.velocitypowered.api.plugin.PluginContainer;
import com.velocitypowered.api.plugin.PluginManager;
import com.velocitypowered.api.proxy.ProxyServer;
import com.velocitypowered.api.scheduler.Scheduler;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import net.elytrium.limboapi.api.Limbo;
import net.elytrium.limboapi.api.LimboFactory;
import org.slf4j.Logger;

/** A {@link RestartLounge} on fake proxy and LimboAPI objects, with its config in {@code dir}. */
public final class PluginHarness {

  public final Fake server = new Fake();
  public final Fake factory = new Fake();
  public final Fake scheduler = new Fake();
  public final Fake logger = new Fake();
  /** One handler per Limbo the plugin created, oldest first. */
  public final List<Fake> limbos = new CopyOnWriteArrayList<>();
  public final RestartLounge plugin;
  private final Path config;

  public PluginHarness(Path dir) {
    this.config = dir.resolve("config.yml");
    // Reloading the static CONFIG from a missing file keeps whatever an earlier test loaded, so start from the defaults.
    new Config().save(this.config);
    Fake container = new Fake().answer("getInstance", args -> Optional.of(Fake.of(LimboFactory.class, this.factory)));
    Fake plugins = new Fake().answer("getPlugin", args -> Optional.of(Fake.of(PluginContainer.class, container)));
    this.server.answer("getPluginManager", args -> Fake.of(PluginManager.class, plugins));
    this.server.answer("getScheduler", args -> Fake.of(Scheduler.class, this.scheduler));
    this.factory.answer("createLimbo", args -> {
      Fake limbo = new Fake();
      this.limbos.add(limbo);
      return Fake.of(Limbo.class, limbo);
    });
    this.plugin = new RestartLounge(Fake.of(Logger.class, this.logger), Fake.of(ProxyServer.class, this.server), dir);
  }

  /** Replaces the value of {@code key} (a top-level or nested key, as written in config.yml) in the config file. */
  public void set(String key, String value) {
    try {
      String text = Files.readString(this.config);
      Matcher line = Pattern.compile("(?m)^(\\s*" + Pattern.quote(key) + ": ).*$").matcher(text);
      if (!line.find()) {
        throw new IllegalArgumentException("No " + key + " in " + text);
      }
      Files.writeString(this.config, text.substring(0, line.start()) + line.group(1) + value + text.substring(line.end()));
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }

  /** A command sender with every permission, recording what it is sent. */
  public static Fake sender() {
    return new Fake().answer("hasPermission", args -> true).answer("getPermissionValue", args -> Tristate.TRUE);
  }

  public static SimpleCommand.Invocation invocation(Fake sender, String... arguments) {
    return Fake.of(SimpleCommand.Invocation.class, new Fake()
        .answer("source", args -> Fake.of(CommandSource.class, sender))
        .answer("arguments", args -> arguments)
        .answer("alias", args -> "restartlounge"));
  }

  /** Everything sent to {@code sender}, one message per line, as each component's debug string. */
  public static String received(Fake sender) {
    return sender.calls("sendMessage").stream().map(args -> String.valueOf(args[0])).collect(Collectors.joining("\n"));
  }
}
