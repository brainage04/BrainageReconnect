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

import java.util.function.LongSupplier;

/**
 * Tracks one backend outage shared by every held player: it starts when the first player is held and ends when the backend
 * answers. The duration (hold start to backend reachable) is what gets recorded, once per outage. An outage whose holders
 * all left before the backend answered is abandoned: nobody watched it end, so it is never recorded and the next held
 * player starts a new one with a new clock.
 */
public final class OutageTracker {

  /** One outage; the estimate is frozen when it starts so the shown total does not jump while players watch. */
  public static final class Outage {

    private final long startNanos;
    private final long estimateMillis;
    private int holders;
    private boolean reached;
    private boolean abandoned;

    private Outage(long startNanos, long estimateMillis) {
      this.startNanos = startNanos;
      this.estimateMillis = estimateMillis;
    }

    public long estimateMillis() {
      return this.estimateMillis;
    }
  }

  private final LongSupplier nanoClock;
  private Outage current;

  public OutageTracker(LongSupplier nanoClock) {
    this.nanoClock = nanoClock;
  }

  public synchronized Outage join(long estimateMillis) {
    if (this.current == null || this.current.reached || this.current.abandoned) {
      this.current = new Outage(this.nanoClock.getAsLong(), estimateMillis);
    }
    this.current.holders++;
    return this.current;
  }

  public synchronized boolean leave(Outage outage) {
    if (outage.holders > 0) {
      outage.holders--;
    }
    if (outage.holders > 0 || outage.reached || outage.abandoned) {
      return false;
    }
    outage.abandoned = true;
    if (this.current == outage) {
      this.current = null;
    }
    return true;
  }

  public synchronized boolean reached(Outage outage) {
    return outage.reached;
  }

  public synchronized boolean abandoned(Outage outage) {
    return outage.abandoned;
  }

  public long elapsedMillis(Outage outage) {
    return (this.nanoClock.getAsLong() - outage.startNanos) / 1_000_000L;
  }

  public synchronized long reach(Outage outage) {
    if (outage.reached || outage.abandoned) {
      return -1;
    }
    outage.reached = true;
    return this.elapsedMillis(outage);
  }
}
