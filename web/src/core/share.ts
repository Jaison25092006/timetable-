/**
 * The CBELL1 share format — byte-compatible with the Android app's
 * `share/TimetableShare.kt`, so a code produced on either side opens on the other.
 *
 * Wire format: `CBELL1:` + URL-safe base64 (no padding stripping) of the JSON.
 */

import {
  DAYS,
  DEFAULT_STARTS,
  HOURS,
  type ClassSlot,
  type ClassType,
  type Day,
  type Timetable,
  hashString,
  newId,
  parseTime,
} from './model.ts';

const PREFIX = 'CBELL1:';
const FORMAT_VERSION = 1;

/* ------------------------------------------------------------------ */
/*  base64 (URL-safe, UTF-8 aware)                                    */
/* ------------------------------------------------------------------ */

function toUrlSafeBase64(text: string): string {
  const bytes = new TextEncoder().encode(text);
  let binary = '';
  for (const byte of bytes) binary += String.fromCharCode(byte);
  // Android uses Base64.URL_SAFE | NO_WRAP, which keeps '=' padding.
  return btoa(binary).replace(/\+/g, '-').replace(/\//g, '_');
}

function fromUrlSafeBase64(encoded: string): string {
  let normalised = encoded.replace(/-/g, '+').replace(/_/g, '/');
  // Tolerate codes that lost their padding in transit through a chat app.
  while (normalised.length % 4 !== 0) normalised += '=';
  const binary = atob(normalised);
  const bytes = new Uint8Array(binary.length);
  for (let i = 0; i < binary.length; i++) bytes[i] = binary.charCodeAt(i);
  return new TextDecoder().decode(bytes);
}

/* ------------------------------------------------------------------ */
/*  Period-start encoding (mirrors encodePeriodStarts in Kotlin)      */
/* ------------------------------------------------------------------ */

export function encodePeriodStarts(starts: Record<number, string>): string {
  return Object.keys(starts)
    .map(Number)
    .sort((a, b) => a - b)
    .map((hour) => `${hour}=${starts[hour]}`)
    .join(';');
}

export function decodePeriodStarts(raw: string): Record<number, string> {
  if (!raw.trim()) return { ...DEFAULT_STARTS };
  const parsed: Record<number, string> = {};
  for (const part of raw.split(';')) {
    const [hourText, timeText] = part.split('=');
    if (hourText == null || timeText == null) continue;
    const hour = Number(hourText.trim());
    if (!Number.isInteger(hour)) continue;
    if (parseTime(timeText.trim()) == null) continue;
    parsed[hour] = timeText.trim();
  }
  // Missing hours fall back to the defaults, same as the Android decoder.
  return { ...DEFAULT_STARTS, ...parsed };
}

/* ------------------------------------------------------------------ */
/*  Export                                                            */
/* ------------------------------------------------------------------ */

export function toJson(timetable: Timetable): string {
  const slots = [...timetable.slots]
    .sort((a, b) => DAYS.indexOf(a.day) - DAYS.indexOf(b.day) || a.hour - b.hour)
    .map((slot) => ({
      day: slot.day,
      hour: slot.hour,
      course: slot.course,
      batch: slot.batch,
      room: slot.room,
      type: slot.type,
    }));

  return JSON.stringify(
    {
      v: FORMAT_VERSION,
      name: timetable.name,
      owner: timetable.ownerLabel,
      colorSeed: timetable.colorSeed,
      periodStarts: encodePeriodStarts(timetable.periodStarts),
      slots,
    },
    null,
    2,
  );
}

export const toCode = (timetable: Timetable): string =>
  PREFIX + toUrlSafeBase64(toJson(timetable));

/* ------------------------------------------------------------------ */
/*  Import                                                            */
/* ------------------------------------------------------------------ */

export type ImportResult =
  | { ok: true; timetable: Timetable }
  | { ok: false; message: string };

/** Accepts a CBELL1 code (even wrapped in chat text) or raw JSON. */
export function parseShared(raw: string): ImportResult {
  const trimmed = raw.trim();
  if (!trimmed) return { ok: false, message: 'Nothing to import.' };

  const prefixAt = trimmed.indexOf(PREFIX);

  if (prefixAt < 0) {
    if (!trimmed.startsWith('{')) {
      return { ok: false, message: `Unrecognised code. It should start with "${PREFIX}".` };
    }
    try {
      return fromJson(trimmed);
    } catch (error) {
      return { ok: false, message: `Could not read that timetable: ${describe(error)}` };
    }
  }

  // The share sheet wraps the code in a sentence, so the prefix is usually
  // mid-string — and there is often prose *after* the code too ("thanks!").
  // Strict first: take only the run of base64 characters that follows the
  // prefix, which stops dead at the newline before any trailing text.
  const rest = trimmed.slice(prefixAt + PREFIX.length);
  const strict = /^[A-Za-z0-9\-_=]+/.exec(rest)?.[0] ?? '';
  // Lenient fallback: some clients hard-wrap long tokens, which the strict scan
  // would truncate. Only tried if the strict read failed.
  const lenient = rest.replace(/\s+/g, '');

  let lastError: unknown = null;
  for (const candidate of strict === lenient ? [strict] : [strict, lenient]) {
    if (!candidate) continue;
    try {
      return fromJson(fromUrlSafeBase64(candidate));
    } catch (error) {
      lastError = error;
    }
  }

  return {
    ok: false,
    message: lastError
      ? 'That code is damaged or incomplete.'
      : `Unrecognised code. It should start with "${PREFIX}".`,
  };
}

const describe = (error: unknown): string =>
  error instanceof Error ? error.message : String(error);

function fromJson(json: string): ImportResult {
  const root = JSON.parse(json) as Record<string, unknown>;

  const version = typeof root.v === 'number' ? root.v : 1;
  if (version > FORMAT_VERSION) {
    return { ok: false, message: 'That timetable was made by a newer version of ClassBell.' };
  }

  const name = typeof root.name === 'string' && root.name.trim() ? root.name : 'Imported timetable';
  const rawSlots = Array.isArray(root.slots) ? root.slots : [];

  const slots: ClassSlot[] = [];
  for (const entry of rawSlots) {
    if (typeof entry !== 'object' || entry === null) continue;
    const item = entry as Record<string, unknown>;

    const day = item.day;
    if (typeof day !== 'string' || !DAYS.includes(day as Day)) continue;

    const hour = Number(item.hour);
    if (!HOURS.includes(hour)) continue;

    const course = typeof item.course === 'string' ? item.course.trim() : '';
    if (!course) continue;

    const type = item.type;
    slots.push({
      day: day as Day,
      hour,
      course,
      batch: typeof item.batch === 'string' ? item.batch.trim() : '',
      room: typeof item.room === 'string' ? item.room.trim() : '',
      // Older exports carry no type; AUTO reproduces the old lab detection.
      type: type === 'LECTURE' || type === 'LAB' ? (type as ClassType) : 'AUTO',
    });
  }

  if (slots.length === 0) {
    return { ok: false, message: 'That timetable has no classes in it.' };
  }

  return {
    ok: true,
    timetable: {
      id: newId(),
      name,
      ownerLabel: typeof root.owner === 'string' ? root.owner : '',
      colorSeed: typeof root.colorSeed === 'number' ? root.colorSeed : hashString(name),
      // Imported timetables never start alerting on their own.
      alarmsEnabled: false,
      createdAt: Date.now(),
      periodStarts: decodePeriodStarts(
        typeof root.periodStarts === 'string' ? root.periodStarts : '',
      ),
      leadMinutesOverride: null,
      slots,
    },
  };
}

/* ------------------------------------------------------------------ */
/*  Sharing out of the browser                                        */
/* ------------------------------------------------------------------ */

/** Web Share where available, clipboard otherwise. */
export async function shareText(text: string, title: string): Promise<'shared' | 'copied' | 'failed'> {
  if (typeof navigator !== 'undefined' && 'share' in navigator) {
    try {
      await navigator.share({ title, text });
      return 'shared';
    } catch (error) {
      // A user-cancelled share is not a failure worth falling back from.
      if (error instanceof DOMException && error.name === 'AbortError') return 'shared';
    }
  }
  try {
    await navigator.clipboard.writeText(text);
    return 'copied';
  } catch {
    return 'failed';
  }
}

/** wa.me deep link — identical contract to the Android build. */
export const whatsAppLink = (message: string, phone?: string): string =>
  `https://wa.me/${phone ?? ''}?text=${encodeURIComponent(message)}`;

export const smsLink = (message: string, phone?: string): string =>
  `sms:${phone ?? ''}?body=${encodeURIComponent(message)}`;
