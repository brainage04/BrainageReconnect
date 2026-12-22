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

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

public final class RestartEstimator {

  private final int historySize;
  private final long defaultMillis;
  private final List<Long> samples = new ArrayList<>();

  public RestartEstimator(int historySize, long defaultMillis, List<Long> initialSamples) {
    if (historySize < 1) {
      throw new IllegalArgumentException("historySize must be at least 1: " + historySize);
    }
    if (defaultMillis < 1) {
      throw new IllegalArgumentException("defaultMillis must be positive: " + defaultMillis);
    }
    this.historySize = historySize;
    this.defaultMillis = defaultMillis;
    this.samples.addAll(initialSamples);
  }

  /** Appends a duration; older ones beyond the history size stop counting (they are kept for the file). */
  public synchronized void record(long durationMillis) {
    this.samples.add(durationMillis);
  }

  public synchronized boolean hasHistory() {
    return !this.samples.isEmpty();
  }

  public synchronized List<Long> window() {
    return List.copyOf(this.samples.subList(Math.max(0, this.samples.size() - this.historySize), this.samples.size()));
  }

  public synchronized List<Long> samples() {
    return List.copyOf(this.samples);
  }

  public synchronized long estimateMillis() {
    List<Long> window = this.window();
    if (window.isEmpty()) {
      return this.defaultMillis;
    }
    return median(window);
  }

  static long median(List<Long> values) {
    long[] sorted = values.stream().mapToLong(Long::longValue).toArray();
    Arrays.sort(sorted);
    int middle = sorted.length / 2;
    return sorted.length % 2 == 1 ? sorted[middle] : Math.floorDiv(sorted[middle - 1] + sorted[middle], 2);
  }
}
