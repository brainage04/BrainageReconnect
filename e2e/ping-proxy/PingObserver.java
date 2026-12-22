/* Copyright (C) 2026 brainage04. SPDX-License-Identifier: GPL-3.0-or-later */
package ping.e2e;

import com.velocitypowered.api.event.Subscribe;
import com.velocitypowered.api.event.connection.PostLoginEvent;
import com.velocitypowered.api.plugin.Plugin;
import com.velocitypowered.proxy.connection.client.ConnectedPlayer;
import com.velocitypowered.proxy.protocol.packet.KeepAlivePacket;
import io.netty.channel.ChannelDuplexHandler;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelPromise;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.TimeUnit;

/** Test-only observer. Never install on a production proxy. */
@Plugin(id = "pingobserver", name = "Ping observer", version = "test")
public final class PingObserver {
  @Subscribe
  public void login(PostLoginEvent event) {
    ConnectedPlayer player = (ConnectedPlayer) event.getPlayer();
    var connection = player.getConnection();
    connection.eventLoop().execute(() -> connection.getChannel().pipeline().addBefore("handler", "ping-observer",
        new ChannelDuplexHandler() {
          private final Map<Long, Long> sent = new HashMap<>();
          private long due = System.nanoTime();
          private final Runnable heartbeat = new Runnable() {
            @Override
            public void run() {
              if (!connection.getChannel().isActive()) {
                return;
              }
              long now = System.nanoTime();
              if (now - due > 20_000_000L) {
                row("loop_lag", now, "\"ms\":" + (now - due) / 1_000_000.0);
              }
              due = now + 10_000_000L;
              connection.eventLoop().schedule(this, 10, TimeUnit.MILLISECONDS);
            }
          };

          @Override
          public void handlerAdded(ChannelHandlerContext context) {
            this.heartbeat.run();
          }

          private void row(String kind, long nanos, String fields) {
            System.out.println("PING_OBSERVER {\"event\":\"" + kind + "\",\"player\":\"" + player.getUsername()
                + "\",\"mono_ns\":" + nanos + ",\"wall\":" + System.currentTimeMillis() / 1000.0
                + ",\"session\":\"" + connection.getActiveSessionHandler().getClass().getSimpleName() + "\"," + fields + "}");
          }

          @Override
          public void write(ChannelHandlerContext context, Object message, ChannelPromise promise) throws Exception {
            if (message instanceof KeepAlivePacket packet) {
              long now = System.nanoTime();
              this.sent.put(packet.getRandomId(), now);
              row("keepalive_send", now, "\"key\":" + packet.getRandomId());
            }
            super.write(context, message, promise);
          }

          @Override
          public void channelRead(ChannelHandlerContext context, Object message) throws Exception {
            if (message instanceof KeepAlivePacket packet) {
              long now = System.nanoTime();
              Long started = this.sent.remove(packet.getRandomId());
              row("keepalive_echo", now, "\"key\":" + packet.getRandomId()
                  + ",\"rtt_ms\":" + (started == null ? -1 : (now - started) / 1_000_000.0));
            }
            super.channelRead(context, message);
          }
        }));
  }
}
