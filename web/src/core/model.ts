/**
 * Domain model, ported 1:1 from the Android app's `data/model/Models.kt`.
 *
 * Keeping the two in step matters: the CBELL1 share codes are exchanged between
 * the phone and the browser, so the shapes and the block-collapsing rule must
 * agree exactly or a timetable would mean different things on each.
 */

export const DAYS = ['MON', 'TUE', 'WED', 'THU', 'FRI', 'SAT', 'SUN'] as const;
export type Day = (typeof DAYS)[number];

export const WEEKDAYS: Day[] = ['MON', 'TUE', 'WED', 'THU', 'FRI'];

const DAY_LABELS: Record<Day, string> = {
  MON: 'Monday',
  TUE: 'Tuesday',
  WED: 'Wednesday',
  THU: 'Thursday',
  FRI: 'Friday',
  SAT: 'Saturday',
  SUN: 'Sunday',
};

export const dayLabel = (day: Day): string => DAY_LABELS[day];
export const dayShort = (day: Day): string => day.charAt(0) + day.slice(1).toLowerCase();

/** JS `getDay()` is 0 = Sunday; the model is Monday-first like java.time. */
export function dayOf(date: Date): Day {
  const jsDay = date.getDay();
  return DAYS[(jsDay + 6) % 7]!;
}

export type ClassType = 'AUTO' | 'LECTURE' | 'LAB';
export type AlertKind = 'LECTURE' | 'LAB';

/** A course is a lab when its name says so — same rule as the Android app. */
export function detectKind(course: string): AlertKind {
  return /lab/i.test(course) ? 'LAB' : 'LECTURE';
}

export function resolveKind(type: ClassType, course: string): AlertKind {
  if (type === 'AUTO') return detectKind(course);
  return type;
}

export interface ClassSlot {
  day: Day;
  hour: number;
  course: string;
  batch: string;
  room: string;
  type: ClassType;
}

export interface ClassBlock {
  day: Day;
  startHour: number;
  endHour: number;
  course: string;
  batch: string;
  room: string;
  type: ClassType;
}

export const isMultiHour = (block: ClassBlock): boolean => block.endHour > block.startHour;

export function blockHours(block: ClassBlock): number[] {
  const hours: number[] = [];
  for (let h = block.startHour; h <= block.endHour; h++) hours.push(h);
  return hours;
}

export interface Timetable {
  id: string;
  name: string;
  ownerLabel: string;
  colorSeed: number;
  alarmsEnabled: boolean;
  createdAt: number;
  /** hour -> "HH:mm" */
  periodStarts: Record<number, string>;
  /** null = follow the global default */
  leadMinutesOverride: number | null;
  slots: ClassSlot[];
}

/* ------------------------------------------------------------------ */
/*  Periods                                                           */
/* ------------------------------------------------------------------ */

export const HOURS: number[] = [1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11];

export const DEFAULT_STARTS: Record<number, string> = {
  1: '08:45',
  2: '09:00',
  3: '10:00',
  4: '11:00',
  5: '12:00',
  6: '13:00',
  7: '14:00',
  8: '15:00',
  9: '16:00',
  10: '17:00',
  11: '18:00',
};

export const DEFAULT_LEAD_MINUTES = 2;
export const LEAD_CHOICES = [2, 5, 10, 15];
export const MIN_LEAD_MINUTES = 0;
export const MAX_LEAD_MINUTES = 120;

export function effectiveLead(timetable: Timetable, globalDefault: number): number {
  return timetable.leadMinutesOverride ?? globalDefault;
}

/** "HH:mm" -> minutes since midnight, or null when unparseable. */
export function parseTime(text: string): number | null {
  const match = /^(\d{1,2}):(\d{2})$/.exec(text.trim());
  if (!match) return null;
  const h = Number(match[1]);
  const m = Number(match[2]);
  if (h < 0 || h > 23 || m < 0 || m > 59) return null;
  return h * 60 + m;
}

export function formatMinutes(minutes: number): string {
  const h = Math.floor(minutes / 60) % 24;
  const m = minutes % 60;
  return `${String(h).padStart(2, '0')}:${String(m).padStart(2, '0')}`;
}

/** Start of an hour as minutes since midnight, falling back to the default. */
export function startMinutes(timetable: Timetable, hour: number): number | null {
  const raw = timetable.periodStarts[hour] ?? DEFAULT_STARTS[hour];
  return raw ? parseTime(raw) : null;
}

/* ------------------------------------------------------------------ */
/*  Block collapsing — BLOCK START ONLY                               */
/* ------------------------------------------------------------------ */

const sameCourse = (a: string, b: string): boolean =>
  a.trim().toLowerCase() === b.trim().toLowerCase();

/**
 * Collapses consecutive same-course hours on the same day into one block, so a
 * two-hour lab produces a single alert before its first hour.
 *
 * Matching is trimmed and case-insensitive because these strings are typed by
 * humans (or read by OCR) and are rarely byte-identical between two cells.
 */
export function collapseToBlocks(slots: ClassSlot[]): ClassBlock[] {
  if (slots.length === 0) return [];

  const byDay = new Map<Day, ClassSlot[]>();
  for (const slot of slots) {
    const list = byDay.get(slot.day);
    if (list) list.push(slot);
    else byDay.set(slot.day, [slot]);
  }

  const blocks: ClassBlock[] = [];
  for (const day of DAYS) {
    const daySlots = byDay.get(day);
    if (!daySlots) continue;
    const sorted = [...daySlots].sort((a, b) => a.hour - b.hour);

    let i = 0;
    while (i < sorted.length) {
      const start = sorted[i]!;
      let end = start;
      while (
        i + 1 < sorted.length &&
        sorted[i + 1]!.hour === end.hour + 1 &&
        sameCourse(sorted[i + 1]!.course, start.course)
      ) {
        end = sorted[i + 1]!;
        i++;
      }
      blocks.push({
        day,
        startHour: start.hour,
        endHour: end.hour,
        course: start.course,
        batch: start.batch,
        room: start.room,
        type: start.type,
      });
      i++;
    }
  }
  return blocks;
}

/* ------------------------------------------------------------------ */
/*  Ids                                                               */
/* ------------------------------------------------------------------ */

export function newId(): string {
  if (typeof crypto !== 'undefined' && 'randomUUID' in crypto) return crypto.randomUUID();
  return `tt-${Date.now()}-${Math.random().toString(36).slice(2, 10)}`;
}

export function emptyTimetable(name: string): Timetable {
  return {
    id: newId(),
    name,
    ownerLabel: '',
    colorSeed: hashString(name),
    alarmsEnabled: false,
    createdAt: Date.now(),
    periodStarts: { ...DEFAULT_STARTS },
    leadMinutesOverride: null,
    slots: [],
  };
}

/** FNV-1a — the same hash the Android app uses for subject colours. */
export function hashString(text: string): number {
  let hash = -2128831035;
  for (let i = 0; i < text.length; i++) {
    hash ^= text.charCodeAt(i);
    hash = Math.imul(hash, 16777619);
  }
  return hash | 0;
}
