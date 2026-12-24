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

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.function.Predicate;

/**
 * Estimates a restart as the median of that server's last {@code historySize} recorded restarts of the same cause. A
 * cause without a record uses the floor its hint gave, then the server's unannounced restarts, then all of the server's
 * restarts, then the default. Another server's restarts never count.
 */
public final class RestartEstimator {

  private final int historySize;
  private final long defaultMillis;
  private final List<RestartSample> samples;

  public RestartEstimator(int historySize, long defaultMillis, List<RestartSample> initialSamples) {
    if (historySize < 1) {
      throw new IllegalArgumentException("eta.history-size must be at least 1: " + historySize);
    }
    if (defaultMillis < 1) {
      throw new IllegalArgumentException("eta.default-estimate-seconds must be at least 1: " + defaultMillis / 1000);
    }
    this.historySize = historySize;
    this.defaultMillis = defaultMillis;
    this.samples = new ArrayList<>(initialSamples);
  }

  public synchronized void record(RestartSample sample) {
    this.samples.add(sample);
  }

  public synchronized List<RestartSample> samples() {
    return List.copyOf(this.samples);
  }

  public synchronized long estimateMillis(String server, String cause, long floorMillis) {
    List<Long> own = this.window(sample -> sample.server().equals(server) && sample.cause().equals(cause));
    if (!own.isEmpty()) {
      return median(own);
    }
    if (floorMillis > 0) {
      return floorMillis;
    }
    List<Long> unannounced = this.window(sample -> sample.server().equals(server) && sample.cause().equals(RestartHint.UNKNOWN));
    if (!unannounced.isEmpty()) {
      return median(unannounced);
    }
    List<Long> all = this.window(sample -> sample.server().equals(server));
    return all.isEmpty() ? this.defaultMillis : median(all);
  }

  private List<Long> window(Predicate<RestartSample> filter) {
    List<Long> matching = this.samples.stream().filter(filter).map(RestartSample::durationMillis).toList();
    return matching.subList(Math.max(0, matching.size() - this.historySize), matching.size());
  }

  static long median(List<Long> values) {
    long[] sorted = values.stream().mapToLong(Long::longValue).toArray();
    Arrays.sort(sorted);
    int middle = sorted.length / 2;
    return sorted.length % 2 == 1 ? sorted[middle] : Math.floorDiv(sorted[middle - 1] + sorted[middle], 2);
  }
}
