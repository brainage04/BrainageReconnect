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
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.Test;

class RestartEstimatorTest {

  private static RestartSample sample(String server, String cause, long millis) {
    return new RestartSample(server, cause, millis, Instant.EPOCH);
  }

  private static long estimate(long... millis) {
    List<RestartSample> samples = Arrays.stream(millis).mapToObj(value -> sample("survival", RestartHint.UNKNOWN, value)).toList();
    return new RestartEstimator(3, 60_000, samples).estimateMillis("survival", RestartHint.UNKNOWN, 0);
  }

  @Test
  void theEstimateIsTheMedianOfTheNewestRestarts() {
    assertEquals(60_000, estimate(), "the default");
    assertEquals(44_000, estimate(44_000));
    assertEquals(45_000, estimate(40_000, 50_000));
    assertEquals(42_000, estimate(40_000, 600_000, 42_000));
    assertEquals(90_000, estimate(10_000, 10_000, 10_000, 80_000, 90_000, 100_000));
  }

  @Test
  void anotherServersRestartsNeverCount() {
    RestartEstimator estimator = new RestartEstimator(7, 60_000, List.of(sample("survival", "update", 185_000)));
    estimator.record(sample("lobby", RestartHint.UNKNOWN, 9_000));
    assertEquals(9_000, estimator.estimateMillis("lobby", RestartHint.UNKNOWN, 0));
    assertEquals(185_000, estimator.estimateMillis("survival", RestartHint.UNKNOWN, 0));
    assertEquals(60_000, estimator.estimateMillis("creative", "update", 0));
  }

  @Test
  void aCauseFallsBackFromItsRecordToTheFloorToUnannouncedToAllRestarts() {
    RestartEstimator estimator = new RestartEstimator(7, 60_000, List.of(sample("survival", "crash", 30_000)));
    assertEquals(30_000, estimator.estimateMillis("survival", "update", 0), "all restarts of the server");
    estimator.record(sample("survival", RestartHint.UNKNOWN, 50_000));
    assertEquals(50_000, estimator.estimateMillis("survival", "update", 0), "its unannounced restarts");
    assertEquals(200_000, estimator.estimateMillis("survival", "update", 200_000), "the floor");
    estimator.record(sample("survival", "update", 185_000));
    assertEquals(185_000, estimator.estimateMillis("survival", "update", 200_000), "its own record");
  }

  @Test
  void rejectsSettingsThatGiveNoEstimate() {
    assertThrows(IllegalArgumentException.class, () -> new RestartEstimator(0, 60_000, List.of()));
    assertThrows(IllegalArgumentException.class, () -> new RestartEstimator(7, 0, List.of()));
  }
}
