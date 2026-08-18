/**
 * Cell parsing, ported from `ocr/CellParser.kt`.
 *
 * Every field is optional and nothing here throws. A cell that cannot be parsed
 * comes back blank with `needsReview`, which the review screen surfaces — the
 * user fixes it there rather than the app guessing.
 */

export interface ParsedCell {
  rawText: string;
  course: string;
  courseCode: string | null;
  batch: string;
  room: string;
  needsReview: boolean;
}

/**
 * `23CS2046`, `21SE2008`, `SIP2912`. Note this also matches `CSLH007`, which is
 * a room — which is exactly why rooms are extracted and removed first.
 */
const COURSE_CODE = /\b(\d{2}[A-Z]{2,4}\d{3,4}|[A-Z]{2,4}\d{3,4})\b/;
const COURSE_CODE_EXACT = /^(\d{2}[A-Z]{2,4}\d{3,4}|[A-Z]{2,4}\d{3,4})$/;

/** Most specific first; add a line for an unfamiliar campus. */
const ROOM_PATTERNS: RegExp[] = [
  /\bIOT\s*Lab\b/gi,
  /\bLecture\s+Hall\s+[IVXLC]+\b/gi,
  /\bCSLH\s*\d{2,4}\b/gi,
  /\bLab\s*\d{1,3}\b/gi,
  /\bLH\s*\d{2,4}\b/gi,
  /\bRoom\s*\d{1,4}\b/gi,
];

/** Cells that are legitimately just a word — not parse failures. */
const KNOWN_LABELS = new Set([
  'assembly',
  'lunch',
  'break',
  'free',
  'library',
  'sports',
  'mentor',
]);

/** Letters OCR confuses for digits, applied only inside code-shaped tokens. */
const DIGIT_REPAIRS: Record<string, string> = { O: '0', o: '0', I: '1', l: '1', S: '5' };

const trimSeparators = (text: string): string =>
  text.replace(/^[\s\-·,:;]+/, '').replace(/[\s\-·,:;]+$/, '').trim();

export function parseCell(rawLines: string[]): ParsedCell {
  const raw = rawLines.join('\n');

  // Collapse the assorted separators OCR emits into one form.
  let working = rawLines
    .join(' ')
    .replace(/[·|–—]/g, '-')
    .replace(/\s+/g, ' ')
    .trim();

  if (!working) {
    return { rawText: raw, course: '', courseCode: null, batch: '', room: '', needsReview: false };
  }

  // 1. Room first, taking the LAST match: the room sits at the tail of a cell,
  //    and an early false positive would otherwise win.
  let room = '';
  for (const pattern of ROOM_PATTERNS) {
    pattern.lastIndex = 0;
    const matches = [...working.matchAll(pattern)];
    const last = matches.at(-1);
    if (last) {
      room = last[0].trim();
      break;
    }
  }

  // 2. Remove it so it cannot be mistaken for the course code.
  if (room) working = working.replace(room, ' ').replace(/\s+/g, ' ').trim();

  // 3. "Batch ..." runs to the end of what is left.
  const batchAt = working.toLowerCase().indexOf('batch');
  const batch = batchAt >= 0 ? trimSeparators(working.slice(batchAt)) : '';
  const courseSegment = batchAt >= 0 ? trimSeparators(working.slice(0, batchAt)) : trimSeparators(working);

  // 4. Course code, after repairing the usual O/0 and I/1 confusions.
  const repaired = repairCodeDigits(courseSegment);
  const code = COURSE_CODE.exec(repaired)?.[0] ?? null;

  // 5. Whatever remains is the title.
  const title = trimSeparators(code ? repaired.replace(code, '') : repaired);
  const course = [code, title].filter(Boolean).join(' ').trim();

  const isKnownLabel = KNOWN_LABELS.has(course.trim().toLowerCase());
  const needsReview = (!code && !isKnownLabel && course.length > 0) || course.length === 0;

  return {
    rawText: raw,
    course: course || working,
    courseCode: code,
    batch,
    room,
    needsReview,
  };
}

/**
 * Repairs letter-for-digit confusions inside code-shaped tokens only.
 *
 * The walk goes inward from each end over runs that *should* be digits (at most
 * 4 trailing, 2 leading) rather than trying to find the letter run — the
 * misread character is itself a letter and any such attempt swallows it.
 *
 * The result is kept only if it now matches the code shape, which is what makes
 * this safe over arbitrary words: "SCHOOL" repairs to nothing valid, so the
 * original survives.
 */
export function repairCodeDigits(text: string): string {
  return text
    .split(' ')
    .map((token) => repairToken(token))
    .join(' ');
}

function repairToken(token: string): string {
  if (!token) return token;
  if (COURSE_CODE_EXACT.test(token)) return token;
  if (!looksLikeCourseCode(token)) return token;

  const chars = [...token];

  // Trailing digit run (3-4 characters in a real code).
  let i = chars.length - 1;
  let tail = 0;
  while (i >= 0 && tail < 4) {
    const c = chars[i]!;
    if (/\d/.test(c)) {
      i--;
      tail++;
      continue;
    }
    const fix = DIGIT_REPAIRS[c];
    if (!fix) break;
    chars[i] = fix;
    i--;
    tail++;
  }

  // Leading digit run (the "23" of 23CS2046).
  let j = 0;
  let head = 0;
  while (j < chars.length && head < 2) {
    const c = chars[j]!;
    if (/\d/.test(c)) {
      j++;
      head++;
      continue;
    }
    const fix = DIGIT_REPAIRS[c];
    if (!fix) break;
    chars[j] = fix;
    j++;
    head++;
  }

  const repaired = chars.join('');
  return COURSE_CODE_EXACT.test(repaired) ? repaired : token;
}

/** Cheap shape test, good enough to avoid touching ordinary words. */
function looksLikeCourseCode(token: string): boolean {
  if (token.length < 5 || token.length > 10) return false;
  if (!/^[A-Za-z0-9]+$/.test(token)) return false;
  let digits = 0;
  let letters = 0;
  for (const c of token) {
    if (/\d/.test(c) || c in DIGIT_REPAIRS) digits++;
    if (/[A-Za-z]/.test(c)) letters++;
  }
  return digits >= 2 && letters >= 2;
}
