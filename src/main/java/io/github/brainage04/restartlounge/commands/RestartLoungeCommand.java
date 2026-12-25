/*
 * Copyright (C) 2022 - 2025 Elytrium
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

package io.github.brainage04.restartlounge.commands;

import static io.github.brainage04.restartlounge.RestartLounge.CONFIG;

import com.google.common.collect.ImmutableList;
import com.velocitypowered.api.command.CommandSource;
import com.velocitypowered.api.command.SimpleCommand;
import com.velocitypowered.api.permission.Tristate;
import com.velocitypowered.api.proxy.server.RegisteredServer;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.stream.Collectors;
import io.github.brainage04.restartlounge.RestartLounge;
import io.github.brainage04.restartlounge.eta.EtaView;
import io.github.brainage04.restartlounge.eta.RestartEstimator;
import io.github.brainage04.restartlounge.eta.RestartHint;
import io.github.brainage04.restartlounge.eta.RestartSample;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.format.NamedTextColor;

public class RestartLoungeCommand implements SimpleCommand {

  private static final List<Component> HELP_MESSAGE = List.of(Component.text("This server is using RestartLounge and LimboAPI.", NamedTextColor.WHITE),
      Component.text("(C) 2022 - 2026 Elytrium, brainage04 (GPL-3.0-or-later)", NamedTextColor.GRAY),
      Component.text("https://github.com/brainage04/RestartLounge", NamedTextColor.AQUA)
          .clickEvent(ClickEvent.openUrl("https://github.com/brainage04/RestartLounge")),
      Component.empty()
  );

  private static final Component AVAILABLE_SUBCOMMANDS_MESSAGE = Component.text("Available subcommands:", NamedTextColor.GRAY);
  private static final Component NO_AVAILABLE_SUBCOMMANDS_MESSAGE = Component.text("There are no subcommands available to you.", NamedTextColor.WHITE);

  private final RestartLounge plugin;

  public RestartLoungeCommand(RestartLounge plugin) {
    this.plugin = plugin;
  }

  @Override
  public List<String> suggest(SimpleCommand.Invocation invocation) {
    CommandSource source = invocation.source();
    String[] args = invocation.arguments();

    if (args.length == 0) {
      return Arrays.stream(Subcommand.values()).filter(command -> command.hasPermission(source)).map(Subcommand::getCommand).collect(Collectors.toList());
    } else if (args.length == 1) {
      String argument = args[0];
      return Arrays.stream(Subcommand.values()).filter(command -> command.hasPermission(source)).map(Subcommand::getCommand)
          .filter(str -> str.regionMatches(true, 0, argument, 0, argument.length())).collect(Collectors.toList());
    } else {
      return ImmutableList.of();
    }
  }

  @Override
  public void execute(SimpleCommand.Invocation invocation) {
    CommandSource source = invocation.source();
    String[] args = invocation.arguments();

    int argsAmount = args.length;
    if (argsAmount > 0) {
      Subcommand subcommand;
      try {
        subcommand = Subcommand.valueOf(args[0].toUpperCase(Locale.ROOT));
      } catch (IllegalArgumentException e) {
        this.showHelp(source);
        return;
      }
      if (!subcommand.hasPermission(source)) {
        this.showHelp(source);
        return;
      }

      subcommand.executor.execute(this, source, args);
    } else {
      this.showHelp(source);
    }
  }

  @Override
  public boolean hasPermission(Invocation invocation) {
    return invocation.source().getPermissionValue("restartlounge.command.help") != Tristate.FALSE;
  }

  private void showHelp(CommandSource source) {
    HELP_MESSAGE.forEach(source::sendMessage);

    List<Subcommand> availableSubcommands = Arrays.stream(Subcommand.values()).filter(command -> command.hasPermission(source)).toList();

    if (!availableSubcommands.isEmpty()) {
      source.sendMessage(AVAILABLE_SUBCOMMANDS_MESSAGE);
      availableSubcommands.forEach(command -> source.sendMessage(command.getMessageLine()));
    } else {
      source.sendMessage(NO_AVAILABLE_SUBCOMMANDS_MESSAGE);
    }
  }

  private enum Subcommand {
    STATUS("Show each server's restart estimate and recorded restarts.", (RestartLoungeCommand parent, CommandSource source, String[] args) -> {
      RestartEstimator estimator = parent.plugin.estimator();
      List<RestartSample> samples = estimator.samples();
      for (RegisteredServer registered : parent.plugin.servers()) {
        String server = registered.getServerInfo().getName();
        Map<String, List<RestartSample>> causes = samples.stream().filter(sample -> sample.server().equals(server))
            .collect(Collectors.groupingBy(RestartSample::cause, TreeMap::new, Collectors.toList()));
        source.sendMessage(row(server, "about " + EtaView.mmssCeil(estimator.estimateMillis(server, RestartHint.UNKNOWN, 0))
            + (causes.isEmpty() ? " (default, nothing recorded yet)" : "")));
        causes.forEach((cause, restarts) -> source.sendMessage(row("  " + cause,
            restarts.stream().map(sample -> EtaView.mmss(sample.durationMillis())).collect(Collectors.joining(", ")))));
      }
    }),
    RELOAD("Reload config.", (RestartLoungeCommand parent, CommandSource source, String[] args) -> {
      try {
        parent.plugin.reload();
      } catch (RuntimeException e) {
        RestartLounge.getLogger().error("Reload failed, keeping the previous config", e);
        source.sendMessage(Component.text("Reload failed, keeping the previous config: " + e.getMessage(), NamedTextColor.RED));
        return;
      }
      source.sendMessage(RestartLounge.getSerializer().deserialize(CONFIG.messages.reload));
    });

    private final String command;
    private final String description;
    private final SubcommandExecutor executor;

    Subcommand(String description, SubcommandExecutor executor) {
      this.command = this.name().toLowerCase(Locale.ROOT);
      this.description = description;
      this.executor = executor;
    }

    public boolean hasPermission(CommandSource source) {
      return source.hasPermission("restartlounge.command." + this.command);
    }

    public Component getMessageLine() {
      String typed = "/restartlounge " + this.command;
      return Component.textOfChildren(Component.text(typed, NamedTextColor.AQUA).clickEvent(ClickEvent.suggestCommand(typed)),
          Component.text(" - " + this.description, NamedTextColor.WHITE)
      );
    }

    private static Component row(String name, String value) {
      return Component.textOfChildren(Component.text(name + ": ", NamedTextColor.GRAY), Component.text(value, NamedTextColor.WHITE));
    }

    public String getCommand() {
      return this.command;
    }
  }

  private interface SubcommandExecutor {

    void execute(RestartLoungeCommand parent, CommandSource source, String[] args);
  }
}
