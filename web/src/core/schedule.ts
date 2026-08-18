/**
 * Turning timetables into "what is on right now" — the web port of
 * `ui/ScheduleMath.kt`, including the free-gap rule and mute handling.
 */

import {
  type ClassBlock,
  type Day,
  type Timetable,
  collapseToBlocks,
  dayOf,
  effectiveLead,
  blockHours,
  startMinutes,
} from './model.ts';

export interface MuteState {
  /** ISO dates (YYYY-MM-DD) that are silenced entirely. */
  days: Set<string>;
  /** `${isoDate}|${timetableId}|${day}|${hour}` for single cancelled classes. */
  classes: Set<string>;
}

export const emptyMutes = (): MuteState => ({ days: new Set(), classes: new Set() });

export function isoDate(date: Date): string {
  const y = date.getFullYear();
  const m = String(date.getMonth() + 1).padStart(2, '0');
  const d = String(date.getDate()).padStart(2, '0');
  return `${y}-${m}-${d}`;
}

export const classMuteKey = (
  date: Date,
  timetableId: string,
  day: Day,
  hour: number,
): string => `${isoDate(date)}|${timetableId}|${day}|${hour}`;

export function isDayMuted(mutes: MuteState, date: Date): boolean {
  return mutes.days.has(isoDate(date));
}

export interface Occurrence {
  timetableId: string;
  timetableName: string;
  block: ClassBlock;
  date: Date;
  /** Absolute millisecond timestamps, so comparisons never fight time zones. */
  start: number;
  end: number;
  leadMinutes: number;
  muted: boolean;
}

export interface FreeGap {
  date: Date;
  startHour: number;
  endHour: number;
  start: number;
  end: number;
  nextOccurrence: Occurrence | null;
}

function atMinutes(date: Date, minutes: number): number {
  const d = new Date(date);
  d.setHours(0, 0, 0, 0);
  return d.getTime() + minutes * 60_000;
}

/**
 * End of a block: the start of the hour after its last hour, falling back to
 * "last hour + 60 minutes" when no such period exists.
 */
function endMinutesOf(timetable: Timetable, endHour: number): number | null {
  const next = startMinutes(timetable, endHour + 1);
  if (next != null) return next;
  const last = startMinutes(timetable, endHour);
  return last == null ? null : last + 60;
}

/** Every occurrence on `date`, tagged (not filtered) with its mute state. */
export function occurrencesOn(
  timetables: Timetable[],
  date: Date,
  defaultLead: number,
  mutes: MuteState,
): Occurrence[] {
  const day = dayOf(date);
  const dayMuted = isDayMuted(mutes, date);
  const result: Occurrence[] = [];

  for (const timetable of timetables) {
    const lead = effectiveLead(timetable, defaultLead);
    const blocks = collapseToBlocks(timetable.slots).filter((b) => b.day === day);

    for (const block of blocks) {
      const startMin = startMinutes(timetable, block.startHour);
      const endMin = endMinutesOf(timetable, block.endHour);
      if (startMin == null || endMin == null) continue;

      result.push({
        timetableId: timetable.id,
        timetableName: timetable.name,
        block,
        date,
        start: atMinutes(date, startMin),
        end: atMinutes(date, endMin),
        leadMinutes: lead,
        muted:
          dayMuted ||
          mutes.classes.has(classMuteKey(date, timetable.id, day, block.startHour)),
      });
    }
  }
  return result.sort((a, b) => a.start - b.start);
}

export const notifyAt = (occurrence: Occurrence): number =>
  occurrence.start - occurrence.leadMinutes * 60_000;

export const liveAt = (occurrences: Occurrence[], now: number): Occurrence | null =>
  occurrences.find((o) => !o.muted && now >= o.start && now < o.end) ?? null;

export const nextAfter = (occurrences: Occurrence[], now: number): Occurrence | null =>
  occurrences.find((o) => !o.muted && o.start > now) ?? null;

export const remainingAfter = (occurrences: Occurrence[], now: number): Occurrence[] =>
  occurrences.filter((o) => o.end > now);

/** The next class across the coming days, skipping mutes. */
export function nextOccurrence(
  timetables: Timetable[],
  now: number,
  defaultLead: number,
  mutes: MuteState,
  horizonDays = 7,
): Occurrence | null {
  for (let offset = 0; offset <= horizonDays; offset++) {
    const date = new Date(now);
    date.setDate(date.getDate() + offset);
    const found = nextAfter(occurrencesOn(timetables, date, defaultLead, mutes), now);
    if (found) return found;
  }
  return null;
}

/**
 * Free periods: hours with no unmuted class, bounded by the first and last class
 * of the day. Time before school or after the last class is not a "free period".
 * A cancelled class turns its hour into free time — that is the point of
 * cancelling one.
 */
export function freeGaps(occurrences: Occurrence[]): FreeGap[] {
  const active = occurrences.filter((o) => !o.muted);
  if (active.length < 2) return [];

  const date = active[0]!.date;
  const busy = new Set<number>();
  for (const o of active) for (const h of blockHours(o.block)) busy.add(h);

  const firstHour = Math.min(...busy);
  const lastHour = Math.max(...busy);

  const endsByHour = new Map<number, number>();
  for (const o of active) endsByHour.set(o.block.endHour, o.end);

  const gaps: FreeGap[] = [];
  let cursor = firstHour + 1;
  while (cursor < lastHour) {
    if (busy.has(cursor)) {
      cursor++;
      continue;
    }
    const gapStart = cursor;
    let gapEnd = cursor;
    while (gapEnd + 1 < lastHour && !busy.has(gapEnd + 1)) gapEnd++;

    let previousEnd: number | null = null;
    for (let h = gapStart - 1; h >= firstHour; h--) {
      const candidate = endsByHour.get(h);
      if (candidate != null) {
        previousEnd = candidate;
        break;
      }
    }
    const nextClass =
      active.find((o) => o.block.startHour === gapEnd + 1) ??
      active.find((o) => o.block.startHour > gapEnd) ??
      null;

    if (previousEnd != null && nextClass) {
      gaps.push({
        date,
        startHour: gapStart,
        endHour: gapEnd,
        start: previousEnd,
        end: nextClass.start,
        nextOccurrence: nextClass,
      });
    }
    cursor = gapEnd + 1;
  }
  return gaps;
}

/* ------------------------------------------------------------------ */
/*  Formatting                                                        */
/* ------------------------------------------------------------------ */

export function formatClock(timestamp: number): string {
  const d = new Date(timestamp);
  return `${String(d.getHours()).padStart(2, '0')}:${String(d.getMinutes()).padStart(2, '0')}`;
}

/** "12:34" under an hour, "2h 05m" beyond, "1d 3h" past a day. */
export function countdownLabel(from: number, to: number): string {
  const seconds = Math.floor((to - from) / 1000);
  if (seconds <= 0) return 'now';

  const days = Math.floor(seconds / 86_400);
  const hours = Math.floor((seconds % 86_400) / 3_600);
  const minutes = Math.floor((seconds % 3_600) / 60);
  const secs = seconds % 60;

  if (days > 0) return `${days}d ${hours}h`;
  if (hours > 0) return `${hours}h ${String(minutes).padStart(2, '0')}m`;
  return `${minutes}:${String(secs).padStart(2, '0')}`;
}

export function durationLabel(minutes: number): string {
  if (minutes < 60) return `${minutes} min`;
  if (minutes % 60 === 0) return `${minutes / 60}h`;
  return `${Math.floor(minutes / 60)}h ${minutes % 60}m`;
}

const MONTHS = ['Jan', 'Feb', 'Mar', 'Apr', 'May', 'Jun', 'Jul', 'Aug', 'Sep', 'Oct', 'Nov', 'Dec'];

export function friendlyDate(date: Date): string {
  const day = dayOf(date);
  const short = day.charAt(0) + day.slice(1).toLowerCase();
  return `${short} ${date.getDate()} ${MONTHS[date.getMonth()]}`;
}
