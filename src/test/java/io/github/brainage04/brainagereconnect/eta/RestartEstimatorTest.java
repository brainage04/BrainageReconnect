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

import java.util.List;
import org.junit.jupiter.api.Test;

class RestartEstimatorTest {

  @Test
  void usesTheDefaultBeforeAnyRecord() {
    RestartEstimator estimator = new RestartEstimator(7, 60_000, List.of());
    assertEquals(60_000, estimator.estimateMillis());
    assertFalse(estimator.hasHistory());
    assertTrue(estimator.window().isEmpty());
  }

  @Test
  void oneSampleIsTheEstimate() {
    RestartEstimator estimator = new RestartEstimator(7, 60_000, List.of());
    estimator.record(44_000);
    assertEquals(44_000, estimator.estimateMillis());
    assertTrue(estimator.hasHistory());
  }

  @Test
  void oddCountTakesTheMiddleValue() {
    RestartEstimator estimator = new RestartEstimator(7, 60_000, List.of(90_000L, 30_000L, 50_000L));
    assertEquals(50_000, estimator.estimateMillis());
  }

  @Test
  void evenCountAveragesTheTwoMiddleValues() {
    RestartEstimator estimator = new RestartEstimator(7, 60_000, List.of(40_000L, 100_000L, 50_000L, 30_000L));
    assertEquals(45_000, estimator.estimateMillis());
  }

  @Test
  void anOutlierDoesNotMoveTheMedianMuch() {
    RestartEstimator estimator = new RestartEstimator(7, 60_000, List.of(40_000L, 41_000L, 42_000L, 600_000L, 43_000L));
    assertEquals(42_000, estimator.estimateMillis());
  }

  @Test
  void onlyTheNewestNSamplesCount() {
    RestartEstimator estimator = new RestartEstimator(3, 60_000, List.of(10_000L, 10_000L, 10_000L));
    estimator.record(80_000);
    estimator.record(90_000);
    estimator.record(100_000);
    assertEquals(List.of(80_000L, 90_000L, 100_000L), estimator.window());
    assertEquals(90_000, estimator.estimateMillis());
    assertEquals(6, estimator.samples().size());
  }

  @Test
  void rejectsNonsenseSettings() {
    assertThrows(IllegalArgumentException.class, () -> new RestartEstimator(0, 60_000, List.of()));
    assertThrows(IllegalArgumentException.class, () -> new RestartEstimator(7, 0, List.of()));
  }
}
