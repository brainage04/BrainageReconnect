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
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.Test;

class OutageTrackerTest {

  private final AtomicLong nanos = new AtomicLong(5_000_000_000L);
  private final OutageTracker tracker = new OutageTracker(this.nanos::get);

  private OutageTracker.Outage join(String server, long estimateMillis) {
    return this.tracker.join(server, () -> new OutageTracker.Start(estimateMillis, RestartHint.UNKNOWN));
  }

  private void pass(long seconds) {
    this.nanos.addAndGet(seconds * 1_000_000_000L);
  }

  @Test
  void playersOfOneServerShareItsOutage() {
    OutageTracker.Outage first = this.join("survival", 45_000);
    this.pass(3);
    OutageTracker.Outage second = this.tracker.join("survival", () -> {
      throw new AssertionError("a running outage must not take another hint");
    });
    assertSame(first, second);
    assertEquals(3_000, this.tracker.elapsedMillis(second));
  }

  @Test
  void serversThatAreDownTogetherKeepTheirOwnClocks() {
    OutageTracker.Outage survival = this.join("survival", 45_000);
    this.pass(10);
    OutageTracker.Outage lobby = this.join("lobby", 20_000);
    this.pass(5);
    assertEquals(5_000, this.tracker.reach(lobby));
    this.pass(20);
    assertEquals(35_000, this.tracker.reach(survival));
    assertEquals(45_000, survival.estimateMillis());
    assertEquals(20_000, lobby.estimateMillis());
  }

  @Test
  void anOutageIsRecordedOnceAndFollowedByANewOne() {
    OutageTracker.Outage first = this.join("survival", 45_000);
    this.join("survival", 45_000);
    this.pass(44);
    assertEquals(44_000, this.tracker.reach(first));
    assertEquals(-1, this.tracker.reach(first));
    this.pass(60);
    OutageTracker.Outage second = this.join("survival", 50_000);
    assertNotSame(first, second);
    assertFalse(this.tracker.leave(first), "a player sent back after the restart does not abandon anything");
    assertFalse(this.tracker.leave(first));
    this.pass(7);
    assertEquals(7_000, this.tracker.reach(second));
  }

  @Test
  void anOutageLeftByEveryHolderIsAbandonedAndNeverRecorded() {
    OutageTracker.Outage abandoned = this.join("survival", 45_000);
    this.join("survival", 45_000);
    assertFalse(this.tracker.leave(abandoned), "one holder is still there");
    assertTrue(this.tracker.leave(abandoned));
    this.pass(3_600);
    OutageTracker.Outage next = this.join("survival", 30_000);
    assertEquals(-1, this.tracker.reach(abandoned), "a ping sent before the last player left");
    this.pass(41);
    assertEquals(41_000, this.tracker.reach(next));
  }
}
