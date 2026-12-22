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

import java.util.Locale;

public record EtaView(long elapsedMillis, long estimateMillis) {

  public static final char FILLED = '\u2588';
  public static final char EMPTY = '\u2591';

  public EtaView {
    if (elapsedMillis < 0) {
      elapsedMillis = 0;
    }
    if (estimateMillis < 1) {
      throw new IllegalArgumentException("estimateMillis must be positive: " + estimateMillis);
    }
  }

  public boolean overdue() {
    return this.elapsedMillis > this.estimateMillis;
  }

  public long leftMillis() {
    return Math.max(0, this.estimateMillis - this.elapsedMillis);
  }

  public float progress() {
    return Math.min(1.0f, (float) ((double) this.elapsedMillis / this.estimateMillis));
  }

  public int percent() {
    return (int) Math.min(100, this.elapsedMillis * 100 / this.estimateMillis);
  }

  private int filledCells(int width) {
    return Math.min(width, (int) Math.floor(this.progress() * width));
  }

  public String barFilled(int width) {
    return String.valueOf(FILLED).repeat(this.filledCells(width));
  }

  public String barEmpty(int width) {
    return String.valueOf(EMPTY).repeat(width - this.filledCells(width));
  }

  public String bar(int width) {
    return this.barFilled(width) + this.barEmpty(width);
  }

  public static String mmss(long millis) {
    long seconds = Math.max(0, millis) / 1000;
    return String.format(Locale.ROOT, "%02d:%02d", seconds / 60, seconds % 60);
  }

  /** Time left rounded UP to a whole second so the display does not read 00:00 while time is left. */
  public static String mmssCeil(long millis) {
    return mmss(Math.max(0, millis) + 999);
  }

  public String apply(String template) {
    return template
        .replace("{elapsed}", mmss(this.elapsedMillis))
        .replace("{estimate}", mmssCeil(this.estimateMillis))
        .replace("{left}", mmssCeil(this.leftMillis()))
        .replace("{percent}", Integer.toString(this.percent()))
        .replace("{bar}", this.bar(10))
        .replace("{bar_filled}", this.barFilled(10))
        .replace("{bar_empty}", this.barEmpty(10));
  }
}
