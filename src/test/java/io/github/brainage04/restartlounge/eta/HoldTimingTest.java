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

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

class HoldTimingTest {

  @Test
  void configuredIntervalsAreKept() {
    assertEquals(1_000, HoldTiming.titleIntervalMillis(20));
    assertEquals(50, HoldTiming.titleIntervalMillis(1));
    assertEquals(1_000, HoldTiming.checkIntervalMillis(1_000));
    assertEquals(50, HoldTiming.checkIntervalMillis(50));
  }

  @Test
  void intervalsBelowOneTickWaitOneTick() {
    assertEquals(50, HoldTiming.titleIntervalMillis(0));
    assertEquals(50, HoldTiming.titleIntervalMillis(-3));
    assertEquals(50, HoldTiming.checkIntervalMillis(0));
    assertEquals(50, HoldTiming.checkIntervalMillis(-1_000));
  }
}
