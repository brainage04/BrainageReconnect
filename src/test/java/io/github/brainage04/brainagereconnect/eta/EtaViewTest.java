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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class EtaViewTest {

  @Test
  void formatsMinutesAndSeconds() {
    assertEquals("00:00", EtaView.mmss(0));
    assertEquals("00:07", EtaView.mmss(7_999));
    assertEquals("00:59", EtaView.mmss(59_000));
    assertEquals("01:00", EtaView.mmss(60_000));
    assertEquals("12:05", EtaView.mmss(725_000));
    assertEquals("100:00", EtaView.mmss(6_000_000));
    assertEquals("00:00", EtaView.mmss(-5));
  }

  @Test
  void timeLeftRoundsUp() {
    assertEquals("00:00", EtaView.mmssCeil(0));
    assertEquals("00:01", EtaView.mmssCeil(1));
    assertEquals("00:01", EtaView.mmssCeil(1_000));
    assertEquals("00:02", EtaView.mmssCeil(1_001));
  }

  @Test
  void midWayValues() {
    EtaView view = new EtaView(23_000, 45_000);
    assertFalse(view.overdue());
    assertEquals(22_000, view.leftMillis());
    assertEquals(51, view.percent());
    assertEquals(23.0f / 45.0f, view.progress(), 1e-6);
  }

  @Test
  void startAndExactEstimate() {
    EtaView start = new EtaView(0, 45_000);
    assertEquals(0, start.percent());
    assertEquals(45_000, start.leftMillis());
    assertFalse(start.overdue());

    EtaView exact = new EtaView(45_000, 45_000);
    assertEquals(100, exact.percent());
    assertEquals(0, exact.leftMillis());
    assertFalse(exact.overdue());
  }

  @Test
  void pastTheEstimateIsOverdueAndNeverNegative() {
    EtaView view = new EtaView(70_000, 45_000);
    assertTrue(view.overdue());
    assertEquals(0, view.leftMillis());
    assertEquals(100, view.percent());
    assertEquals(1.0f, view.progress());
    assertEquals("00:00", EtaView.mmssCeil(view.leftMillis()));
  }

  @Test
  void barFillsInProportion() {
    assertEquals("\u2591".repeat(10), new EtaView(0, 10_000).bar(10));
    assertEquals("\u2588\u2588\u2588\u2588\u2588" + "\u2591".repeat(5), new EtaView(5_000, 10_000).bar(10));
    assertEquals("\u2588\u2588\u2588" + "\u2591".repeat(7), new EtaView(3_999, 10_000).bar(10));
    assertEquals("\u2588".repeat(10), new EtaView(50_000, 10_000).bar(10));
  }

  @Test
  void fillsEveryPlaceholder() {
    EtaView view = new EtaView(23_400, 45_000);
    assertEquals("00:23 / ~00:45, about 00:22 left, 52% \u2588\u2588\u2588\u2588\u2588" + "\u2591".repeat(5),
        view.apply("{elapsed} / ~{estimate}, about {left} left, {percent}% {bar}"));
  }

  @Test
  void barHalvesAddUpToTheBar() {
    for (long elapsed : new long[] {0, 1_000, 4_999, 5_000, 9_999, 10_000, 99_000}) {
      EtaView view = new EtaView(elapsed, 10_000);
      assertEquals(view.bar(10), view.barFilled(10) + view.barEmpty(10));
      assertEquals(10, view.barFilled(10).length() + view.barEmpty(10).length());
    }
    assertEquals("<aqua>\u2588\u2588\u2588<dark_gray>" + "\u2591".repeat(7), new EtaView(3_000, 10_000).apply("<aqua>{bar_filled}<dark_gray>{bar_empty}"));
  }

  @Test
  void leavesTextWithoutPlaceholdersAlone() {
    assertEquals("<gold>Server is restarting...", new EtaView(1, 2).apply("<gold>Server is restarting..."));
  }

  @Test
  void rejectsAnEstimateOfZero() {
    assertThrows(IllegalArgumentException.class, () -> new EtaView(1, 0));
  }

  @Test
  void clampsNegativeElapsed() {
    assertEquals(0, new EtaView(-4, 10_000).elapsedMillis());
  }
}
