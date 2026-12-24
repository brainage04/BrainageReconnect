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

import java.time.Instant;

/** One recorded restart of {@code server}: from the first held player to the first answered ping. */
public record RestartSample(String server, String cause, long durationMillis, Instant at) {

  public RestartSample {
    if (durationMillis < 1) {
      throw new IllegalArgumentException("durationMillis must be positive: " + durationMillis);
    }
  }
}
