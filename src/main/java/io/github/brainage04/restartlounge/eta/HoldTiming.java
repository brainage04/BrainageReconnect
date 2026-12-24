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

/** The hold's repeating delays, at least one tick: a zero delay reschedules on every event loop pass. */
public final class HoldTiming {

  private static final long MILLIS_PER_TICK = 50;

  private HoldTiming() {
  }

  public static long titleIntervalMillis(long showDelayTicks) {
    return Math.max(1, showDelayTicks) * MILLIS_PER_TICK;
  }

  public static long checkIntervalMillis(long checkInterval) {
    return Math.max(MILLIS_PER_TICK, checkInterval);
  }
}
