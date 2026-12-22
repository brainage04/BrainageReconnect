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
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.Test;

class OutageTrackerTest {

  private final AtomicLong nanos = new AtomicLong(5_000_000_000L);
  private final OutageTracker tracker = new OutageTracker(this.nanos::get);

  @Test
  void twoPlayersShareOneOutage() {
    OutageTracker.Outage first = this.tracker.join(45_000);
    this.nanos.addAndGet(3_000_000_000L);
    OutageTracker.Outage second = this.tracker.join(99_000);
    assertSame(first, second);
    assertEquals(45_000, second.estimateMillis());
    assertEquals(3_000, this.tracker.elapsedMillis(second));
  }

  @Test
  void recordsTheDurationOnceFromTheHoldStart() {
    OutageTracker.Outage outage = this.tracker.join(45_000);
    this.nanos.addAndGet(44_200_000_000L);
    assertFalse(this.tracker.reached(outage));
    assertEquals(44_200, this.tracker.reach(outage));
    assertTrue(this.tracker.reached(outage));
    this.nanos.addAndGet(1_000_000_000L);
    assertEquals(-1, this.tracker.reach(outage));
  }

  @Test
  void anEndedOutageIsFollowedByANewOne() {
    OutageTracker.Outage first = this.tracker.join(45_000);
    this.nanos.addAndGet(10_000_000_000L);
    this.tracker.reach(first);
    this.nanos.addAndGet(60_000_000_000L);
    OutageTracker.Outage second = this.tracker.join(50_000);
    assertNotSame(first, second);
    assertEquals(50_000, second.estimateMillis());
    assertEquals(0, this.tracker.elapsedMillis(second));
  }

  @Test
  void anOutageLeftByEveryHolderIsAbandonedAndNeverRecorded() {
    OutageTracker.Outage abandoned = this.tracker.join(45_000);
    OutageTracker.Outage same = this.tracker.join(45_000);
    assertSame(abandoned, same);
    this.nanos.addAndGet(20_000_000_000L);
    assertFalse(this.tracker.leave(abandoned), "one holder is still there");
    assertTrue(this.tracker.leave(abandoned), "the last one leaving abandons it");
    assertTrue(this.tracker.abandoned(abandoned));

    this.nanos.addAndGet(5_000_000_000L);
    assertEquals(-1, this.tracker.reach(abandoned));

    this.nanos.addAndGet(3_600_000_000_000L);
    OutageTracker.Outage next = this.tracker.join(30_000);
    assertNotSame(abandoned, next);
    assertEquals(0, this.tracker.elapsedMillis(next));
    assertEquals(30_000, next.estimateMillis());
    this.nanos.addAndGet(41_000_000_000L);
    assertEquals(41_000, this.tracker.reach(next));
  }

  @Test
  void quitAllThenALaterRestartDoesNotPoisonTheMedian() {
    RestartEstimator estimator = new RestartEstimator(7, 60_000, java.util.List.of(40_000L, 42_000L, 44_000L));
    OutageTracker.Outage first = this.tracker.join(estimator.estimateMillis());
    this.tracker.leave(first);
    this.nanos.addAndGet(7_200_000_000_000L);
    OutageTracker.Outage second = this.tracker.join(estimator.estimateMillis());
    this.nanos.addAndGet(43_000_000_000L);
    long duration = this.tracker.reach(second);
    assertEquals(43_000, duration);                             // not 2 h 0 min 43 s
    estimator.record(duration);
    assertEquals(42_500, estimator.estimateMillis());
    assertEquals(-1, this.tracker.reach(first));
  }

  @Test
  void leavingAfterTheBackendAnsweredDoesNotAbandon() {
    OutageTracker.Outage outage = this.tracker.join(45_000);
    this.nanos.addAndGet(10_000_000_000L);
    assertEquals(10_000, this.tracker.reach(outage));
    assertFalse(this.tracker.leave(outage));
    assertFalse(this.tracker.abandoned(outage));
    assertTrue(this.tracker.reached(outage));
  }

  @Test
  void anExtraLeaveNeverGoesNegative() {
    OutageTracker.Outage outage = this.tracker.join(45_000);
    assertTrue(this.tracker.leave(outage));
    assertFalse(this.tracker.leave(outage));
    OutageTracker.Outage next = this.tracker.join(45_000);
    assertNotSame(outage, next);
    assertTrue(this.tracker.leave(next));
  }
}
