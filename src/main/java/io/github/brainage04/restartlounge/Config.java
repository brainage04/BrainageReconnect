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

package io.github.brainage04.restartlounge;

import java.util.List;
import net.elytrium.commons.kyori.serialization.Serializers;
import net.elytrium.limboapi.api.file.BuiltInWorldFileType;
import net.elytrium.limboapi.api.player.GameMode;
import net.elytrium.serializer.SerializerConfig;
import net.elytrium.serializer.annotations.Comment;
import net.elytrium.serializer.annotations.CommentValue;
import net.elytrium.serializer.language.object.YamlSerializable;

public class Config extends YamlSerializable {

  private static final SerializerConfig CONFIG = new SerializerConfig.Builder().setCommentValueIndent(1).build();


  @Comment(value = {
      @CommentValue("Available serializers:"),
      @CommentValue("LEGACY_AMPERSAND - \"&c&lExample &c&9Text\"."),
      @CommentValue("LEGACY_SECTION - \"§c§lExample §c§9Text\"."),
      @CommentValue("MINIMESSAGE - \"<bold><red>Example</red> <blue>Text</blue></bold>\". (https://webui.adventure.kyori.net/)"),
      @CommentValue("GSON - \"[{\"text\":\"Example\",\"bold\":true,\"color\":\"red\"},{\"text\":\" \",\"bold\":true},{\"text\":\"Text\",\"bold\":true,\"color\":\"blue\"}]\". (https://minecraft.tools/en/json_text.php/)"),
      @CommentValue("GSON_COLOR_DOWNSAMPLING - Same as GSON, but uses downsampling.")
  })
  public Serializers serializer = Serializers.MINIMESSAGE;

  @Comment(value = @CommentValue("Hold a player when the whole disconnect reason matches this regex. Add your own shutdown message here if you changed it"))
  public String triggerMessage
      = "(?i)^(server closed|server is restarting|multiplayer\\.disconnect\\.server_shutdown|velocity\\.error\\.(internal-server-connection-error|connected-server-error))$";

  @Comment(value = @CommentValue("Server status check interval in milliseconds"))
  public long checkInterval = 1000;
  @Comment(value = @CommentValue("Server status check timeout in milliseconds"))
  public long pingTimeout = 500;
  @Comment(value = @CommentValue("Reconnect delay after server startup"))
  public long joinDelay = 2000;
  @Comment(value = @CommentValue("true: send held players to the world below. false: keep them where they are, unable to move"))
  public boolean useLimbo = false;
  @Comment(value = @CommentValue("Require permission to reconnect (restartlounge.reconnect)"))
  public boolean requirePermission = false;

  public Eta eta;
  public World world;
  public Messages messages;
  public Sounds sounds;
  public boolean debug = false;


  public Config() {
    super(Config.CONFIG);
    this.eta = new Eta();
    this.world = new World();
    this.messages = new Messages();
    this.sounds = new Sounds();
  }


  public static class Eta {

    @Comment(value = @CommentValue("Estimate shown before any restart of that server has been recorded"))
    public int defaultEstimateSeconds = 60;
    @Comment(value = @CommentValue("The estimate is the median of the last N recorded restarts of that server and cause (from the first held player to the first answered ping)"))
    public int historySize = 7;
    @Comment(value = @CommentValue("Durations shorter than this are not recorded (the backend never went away)"))
    public int minRecordSeconds = 5;
    @Comment(value = @CommentValue("Durations longer than this are not recorded (a stuck server, not a restart)"))
    public int maxRecordSeconds = 1800;
    @Comment(value = @CommentValue("File with the recorded restarts, relative to the plugin directory"))
    public String historyFile = "restarts.json";
    @Comment(value = @CommentValue("Optional file a restart script can write before it stops a server, see docs/RECONNECTING.md"))
    public String hintFile = "next-restart.{server}.json";
    @Comment(value = @CommentValue("Such a file is ignored when it is older than this"))
    public int hintMaxAgeSeconds = 300;
  }

  public static class World {

    @Comment(value = @CommentValue("Dimensions: OVERWORLD, NETHER, THE_END"))
    public String dimension = "OVERWORLD";
    @Comment(value = @CommentValue("Load world from file"))
    public boolean loadWorld = false;
    @Comment(value = @CommentValue("Schematic file name"))
    public String worldFilePath = "world.schem";
    public BuiltInWorldFileType worldFileType = BuiltInWorldFileType.WORLDEDIT_SCHEM;
    public int worldLightLevel = 15;
    public GameMode gamemode = GameMode.ADVENTURE;
    @Comment(value = @CommentValue("Place players apart around player-coords instead of all on it. Needs flat ground from x-9 to x+9 and z-2 to z+4"))
    public boolean spreadPlayers = false;


    public WorldCoords worldCoords;
    public PlayerCoords playerCoords;

    public World() {
      this.worldCoords = new WorldCoords();
      this.playerCoords = new PlayerCoords();
    }

    public static class WorldCoords {

      public int x = 0;
      public int y = 100;
      public int z = 0;

      public WorldCoords() {
      }
    }

    public static class PlayerCoords {

      public int x = 0;
      public int y = 100;
      public int z = 0;
      public float pitch = 0;
      public float yaw = 90;

      public PlayerCoords() {
      }
    }
  }

  public static class Messages {

    public String reload = "<green>RestartLounge reloaded";
    public Titles titles;
    public Bars bars = new Bars();
    public Lounge lounge = new Lounge();

    public Messages() {
      this.titles = new Titles();
    }

    public static class Bars {

      @Comment(value = @CommentValue("Action bar while waiting"))
      public String actionBar = "<white>{elapsed} <gray>/ <white>~{estimate} <dark_gray>\u2502 <green>about {left} left <dark_gray>\u2502 <aqua>{percent}% <aqua>{bar_filled}<dark_gray>{bar_empty}";
      @Comment(value = @CommentValue("Action bar once the estimate is exceeded"))
      public String actionBarOverdue = "<white>{elapsed} elapsed <dark_gray>\u2502 <yellow>taking longer than usual<gray>, you will be sent back automatically";
      public String actionBarConnecting = "<green>The server is back, connecting you now";
      @Comment(value = @CommentValue("Boss bar title while waiting; the bar fills with the percentage elapsed"))
      public String bossBar = "<white>Server restarting: {elapsed} / ~{estimate} ({percent}%)";
      public String bossBarOverdue = "<yellow>Server restarting: {elapsed}, taking longer than usual";
      public String bossBarConnecting = "<green>The server is back, connecting you";
    }

    public static class Lounge {

      public String welcome = "<gray>[Lounge] Chat here is shared with the other waiting players.";
      @Comment(value = @CommentValue("Placeholders: {player}, {message}"))
      public String chat = "<gray>[Lounge] <aqua>{player}<white>: {message}";
      public String noCommands = "<gray>Commands are unavailable in the restart lounge.";
    }

    public static class Titles {

      @Comment(value = @CommentValue("time in ticks"), at = Comment.At.SAME_LINE)
      public long showDelay = 20;

      @Comment(value = {
          @CommentValue("Placeholders in every title, subtitle, action bar and boss bar text below:"),
          @CommentValue("{elapsed} time since the hold began (mm:ss), {estimate} estimated total (mm:ss), {left} estimated time left (mm:ss),"),
          @CommentValue("{percent} percent of the estimate elapsed, {bar} a 10 cell progress bar ({bar_filled} and {bar_empty} are its two halves, to colour them)")
      })
      public List<Title> titles = List.of(
          new Title("<gold>Server is restarting.", "<white>{elapsed} / ~{estimate} \u00b7 about {left} left"),
          new Title("<gold>Server is restarting..", "<white>{elapsed} / ~{estimate} \u00b7 about {left} left"),
          new Title("<gold>Server is restarting...", "<white>{elapsed} / ~{estimate} \u00b7 about {left} left")
      );
      @Comment(value = @CommentValue("Shown instead of the titles above once the estimate is exceeded"))
      public List<Title> overdueTitles = List.of(
          new Title("<gold>Server is restarting.", "<yellow>{elapsed} \u00b7 taking longer than usual"),
          new Title("<gold>Server is restarting..", "<yellow>{elapsed} \u00b7 taking longer than usual"),
          new Title("<gold>Server is restarting...", "<yellow>{elapsed} \u00b7 taking longer than usual")
      );
      public List<Title> connectingTitles = List.of(
          new Title("<green>Connecting.", "<white>The server is back"),
          new Title("<green>Connecting..", "<white>The server is back"),
          new Title("<green>Connecting...", "<white>The server is back")
      );
    }

    public static class Title {

      public String title;
      public String subtitle = "Please wait...";

      public Title() {
      }

      public Title(String title, String subtitle) {
        this.title = title;
        this.subtitle = subtitle;
      }
    }
  }

  public static class Sounds {

    public Sound waiting = new Sound("entity.experience_orb.pickup");
    public Sound connecting = new Sound("entity.player.levelup");

    public static class Sound {

      public String name;
      public float volume = 1.0f;
      public float pitch = 1.0f;

      public Sound() {
      }

      public Sound(String name) {
        this.name = name;
      }
    }
  }
}
