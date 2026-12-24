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

import java.util.HashMap;
import java.util.Map;
import java.util.function.LongSupplier;
import java.util.function.Supplier;

/**
 * Tracks the running outage of each backend, shared by its held players: it starts when the first player is held and
 * ends when that backend answers. An outage whose holders all left before that is abandoned: nobody watched it end, so
 * it is never recorded and the next held player starts a new one with a new clock.
 */
public final class OutageTracker {

  /** What a new outage starts with. */
  public record Start(long estimateMillis, String cause) {
  }

  /** One outage; the estimate is frozen when it starts so the shown total does not jump while players watch. */
  public static final class Outage {

    private final String server;
    private final long startNanos;
    private final long estimateMillis;
    private final String cause;
    private int holders;
    private boolean reached;

    private Outage(String server, long startNanos, Start start) {
      this.server = server;
      this.startNanos = startNanos;
      this.estimateMillis = start.estimateMillis();
      this.cause = start.cause();
    }

    public String server() {
      return this.server;
    }

    public long estimateMillis() {
      return this.estimateMillis;
    }

    public String cause() {
      return this.cause;
    }
  }

  private final LongSupplier nanoClock;
  private final Map<String, Outage> running = new HashMap<>();

  public OutageTracker(LongSupplier nanoClock) {
    this.nanoClock = nanoClock;
  }

  /** {@code start} is only called when the server has no running outage. */
  public synchronized Outage join(String server, Supplier<Start> start) {
    Outage outage = this.running.computeIfAbsent(server, name -> new Outage(name, this.nanoClock.getAsLong(), start.get()));
    outage.holders++;
    return outage;
  }

  /** Call once per {@link #join}; returns true when this abandoned the outage. */
  public synchronized boolean leave(Outage outage) {
    outage.holders--;
    return outage.holders == 0 && !outage.reached && this.running.remove(outage.server, outage);
  }

  public long elapsedMillis(Outage outage) {
    return (this.nanoClock.getAsLong() - outage.startNanos) / 1_000_000L;
  }

  /** Ends the outage; returns its duration the first time, and -1 when it already ended or was abandoned. */
  public synchronized long reach(Outage outage) {
    if (!this.running.remove(outage.server, outage)) {
      return -1;
    }
    outage.reached = true;
    return this.elapsedMillis(outage);
  }
}
