/*
 * Licensed to the Apache Software Foundation (ASF) under one
 * or more contributor license agreements.  See the NOTICE file
 * distributed with this work for additional information
 * regarding copyright ownership.  The ASF licenses this file
 * to you under the Apache License, Version 2.0 (the
 * "License"); you may not use this file except in compliance
 * with the License.  You may obtain a copy of the License at
 *
 *   http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing,
 * software distributed under the License is distributed on an
 * "AS IS" BASIS, WITHOUT WARRANTIES OR CONDITIONS OF ANY
 * KIND, either express or implied.  See the License for the
 * specific language governing permissions and limitations
 * under the License.
 */

import { addDays, isoToday, subtractMonths, toIsoDate } from './date';

describe('date utils', () => {
  it('truncates ISO timestamps to calendar dates', () => {
    expect(toIsoDate('2026-12-09T10:00:00Z')).toBe('2026-12-09');
    expect(toIsoDate(null)).toBeUndefined();
  });

  it('formats a Date as a local YYYY-MM-DD calendar date', () => {
    expect(isoToday(new Date(2026, 0, 5))).toBe('2026-01-05');
  });

  it('adds and subtracts days across month and year boundaries', () => {
    expect(addDays('2029-01-01', -1)).toBe('2028-12-31');
    expect(addDays('2028-02-28', 1)).toBe('2028-02-29');
  });

  it('subtracts months and clamps leap-day dates to month end', () => {
    expect(subtractMonths('2030-01-15', 12)).toBe('2029-01-15');
    expect(subtractMonths('2028-02-29', 12)).toBe('2027-02-28');
    expect(subtractMonths('2026-03-31', 1)).toBe('2026-02-28');
  });
});
