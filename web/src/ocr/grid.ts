/**
 * Grid reconstruction, ported from `ocr/GridReconstructor.kt`.
 *
 * ## Why this is geometric
 * OCR returns text in reading order, which on a table is meaningless — it will
 * emit "Monday Assembly 23CS2046 Theory Tuesday…" with no indication of which
 * cell anything belonged to. The only reliable structure is where the ink
 * physically sits, so every step works from bounding boxes:
 *
 *   1. find the `HOUR n` headers   -> they define the **column** x-ranges
 *   2. find the `MON`..`SAT` labels -> they define the **row** y-ranges
 *   3. drop every other line into the (column, row) its centre lands in
 *   4. parse each cell's lines into course / batch / room
 *
 * Bands come from the *midpoints between adjacent headers*, not the header boxes
 * themselves: "HOUR 4" is a narrow word, its column is wide.
 */

import { DAYS, HOURS, type Day } from '../core/model.ts';
import { type ParsedCell, parseCell } from './cellParser.ts';

export interface OcrLine {
  text: string;
  left: number;
  top: number;
  right: number;
  bottom: number;
}

export const centerX = (line: OcrLine): number => (line.left + line.right) / 2;
export const centerY = (line: OcrLine): number => (line.top + line.bottom) / 2;
export const lineWidth = (line: OcrLine): number => line.right - line.left;
export const lineHeight = (line: OcrLine): number => line.bottom - line.top;

export interface OcrResult {
  lines: OcrLine[];
  imageWidth: number;
  imageHeight: number;
}

export type Quality = 'GOOD' | 'PARTIAL' | 'FAILED';

export interface Diagnostics {
  hoursDetected: number[];
  daysDetected: Day[];
  linesTotal: number;
  linesPlaced: number;
  cellsFound: number;
  cellsNeedingReview: number;
  quality: Quality;
  message: string;
}

export interface GridCell {
  day: Day;
  hour: number;
  parsed: ParsedCell;
}

export interface GridResult {
  cells: GridCell[];
  diagnostics: Diagnostics;
}

/* ------------------------------------------------------------------ */
/*  Header / label recognition                                        */
/* ------------------------------------------------------------------ */

const HOUR_HEADER = /^(?:HOUR|HR|H)\s*[.:]?\s*(\d{1,2})$/i;
const HOUR_WORD = /^(?:HOUR|HR)$/i;
const BARE_NUMBER = /^(\d{1,2})$/;

const DAY_TOKENS: Record<string, Day> = {
  mon: 'MON',
  monday: 'MON',
  tue: 'TUE',
  tues: 'TUE',
  tuesday: 'TUE',
  wed: 'WED',
  weds: 'WED',
  wednesday: 'WED',
  thu: 'THU',
  thur: 'THU',
  thurs: 'THU',
  thursday: 'THU',
  fri: 'FRI',
  friday: 'FRI',
  sat: 'SAT',
  saturday: 'SAT',
};

function dayToken(text: string): Day | null {
  const key = text.trim().replace(/^[.:-]+|[.:-]+$/g, '').toLowerCase();
  return DAY_TOKENS[key] ?? null;
}

/* ------------------------------------------------------------------ */
/*  Main entry point                                                  */
/* ------------------------------------------------------------------ */

export function reconstruct(result: OcrResult): GridResult {
  if (result.lines.length === 0) {
    return { cells: [], diagnostics: diagnostics([], [], 0, 0, 0, 0, 'FAILED') };
  }

  const lines = mergeWrappedHourHeaders(result.lines);

  // --- 1. Column anchors: the hour headers --------------------------
  const hourMatches: Array<{ hour: number; line: OcrLine }> = [];
  for (const line of lines) {
    const match = HOUR_HEADER.exec(line.text.trim());
    if (!match) continue;
    const hour = Number(match[1]);
    if (!HOURS.includes(hour)) continue;
    hourMatches.push({ hour, line });
  }
  // A header can appear twice (a repeated footer row); keep the topmost.
  const hourAnchors = dedupeBy(hourMatches, (m) => m.hour, (a, b) =>
    a.line.top <= b.line.top ? a : b,
  ).sort((a, b) => centerX(a.line) - centerX(b.line));

  // --- 2. Row anchors: the day labels -------------------------------
  const dayMatches: Array<{ day: Day; line: OcrLine }> = [];
  for (const line of lines) {
    const day = dayToken(line.text);
    if (day) dayMatches.push({ day, line });
  }
  const dayAnchors = dedupeBy(dayMatches, (m) => m.day, (a, b) =>
    a.line.left <= b.line.left ? a : b,
  ).sort((a, b) => centerY(a.line) - centerY(b.line));

  let quality: Quality;
  if (hourAnchors.length >= 3 && dayAnchors.length >= 3) quality = 'GOOD';
  else if (hourAnchors.length >= 2 && dayAnchors.length >= 2) quality = 'PARTIAL';
  else quality = 'FAILED';

  const hoursDetected = hourAnchors.map((a) => a.hour).sort((a, b) => a - b);
  const daysDetected = dayAnchors.map((a) => a.day);

  if (quality === 'FAILED') {
    return {
      cells: [],
      diagnostics: diagnostics(hoursDetected, daysDetected, lines.length, 0, 0, 0, 'FAILED'),
    };
  }

  // --- 3. Bands ------------------------------------------------------
  const columns = buildColumnBands(hourAnchors, result.imageWidth);
  const rows = buildRowBands(dayAnchors, result.imageHeight, hourAnchors);

  // --- 4. Drop every remaining line into a cell ----------------------
  const anchorLines = new Set<OcrLine>([
    ...hourAnchors.map((a) => a.line),
    ...dayAnchors.map((a) => a.line),
  ]);
  const buckets = new Map<string, { day: Day; hour: number; lines: OcrLine[] }>();
  let placed = 0;

  for (const line of lines) {
    if (anchorLines.has(line)) continue;
    const cx = centerX(line);
    const cy = centerY(line);

    const column = columns.find((c) => cx >= c.left && cx <= c.right);
    if (!column) continue;
    const row = rows.find((r) => cy >= r.top && cy <= r.bottom);
    if (!row) continue;

    const key = `${row.day}-${column.hour}`;
    const bucket = buckets.get(key);
    if (bucket) bucket.lines.push(line);
    else buckets.set(key, { day: row.day, hour: column.hour, lines: [line] });
    placed++;
  }

  // --- 5. Parse ------------------------------------------------------
  const cells: GridCell[] = [];
  for (const bucket of buckets.values()) {
    // Reading order within a cell: top to bottom, then left to right.
    const ordered = [...bucket.lines].sort((a, b) => a.top - b.top || a.left - b.left);
    const parsed = parseCell(ordered.map((l) => l.text));
    if (!parsed.course.trim()) continue;
    cells.push({ day: bucket.day, hour: bucket.hour, parsed });
  }
  cells.sort((a, b) => DAYS.indexOf(a.day) - DAYS.indexOf(b.day) || a.hour - b.hour);

  return {
    cells,
    diagnostics: diagnostics(
      hoursDetected,
      daysDetected,
      lines.length,
      placed,
      cells.length,
      cells.filter((c) => c.parsed.needsReview).length,
      cells.length < 3 ? 'PARTIAL' : quality,
    ),
  };
}

function dedupeBy<T, K>(items: T[], keyOf: (item: T) => K, pick: (a: T, b: T) => T): T[] {
  const map = new Map<K, T>();
  for (const item of items) {
    const key = keyOf(item);
    const existing = map.get(key);
    map.set(key, existing ? pick(existing, item) : item);
  }
  return [...map.values()];
}

function diagnostics(
  hoursDetected: number[],
  daysDetected: Day[],
  linesTotal: number,
  linesPlaced: number,
  cellsFound: number,
  cellsNeedingReview: number,
  quality: Quality,
): Diagnostics {
  let message: string;
  if (quality === 'GOOD') {
    message = `Found ${daysDetected.length} days and ${hoursDetected.length} hour columns.`;
  } else if (quality === 'PARTIAL') {
    message =
      `Only found ${daysDetected.length} day rows and ${hoursDetected.length} hour ` +
      'columns — check the result carefully.';
  } else {
    message = "Couldn't find the timetable grid in that image.";
  }
  return {
    hoursDetected,
    daysDetected,
    linesTotal,
    linesPlaced,
    cellsFound,
    cellsNeedingReview,
    quality,
    message,
  };
}

/* ------------------------------------------------------------------ */
/*  Band construction                                                 */
/* ------------------------------------------------------------------ */

export interface ColumnBand {
  hour: number;
  left: number;
  right: number;
}

export interface RowBand {
  day: Day;
  top: number;
  bottom: number;
}

export function buildColumnBands(
  anchors: Array<{ hour: number; line: OcrLine }>,
  imageWidth: number,
): ColumnBand[] {
  return anchors.map((anchor, index) => {
    const previous = anchors[index - 1]?.line;
    const next = anchors[index + 1]?.line;
    const cx = centerX(anchor.line);

    const left = previous
      ? (centerX(previous) + cx) / 2
      : Math.max(0, cx - (next ? (centerX(next) - cx) / 2 : lineWidth(anchor.line)));

    const right = next ? (cx + centerX(next)) / 2 : Math.max(imageWidth, anchor.line.right);

    return { hour: anchor.hour, left, right };
  });
}

/**
 * Rows work the same way vertically, with two adjustments: the first row starts
 * below the header line so column titles are not swept into Monday, and the last
 * row runs to the bottom of the image since its content extends past its label.
 */
export function buildRowBands(
  anchors: Array<{ day: Day; line: OcrLine }>,
  imageHeight: number,
  hourAnchors: Array<{ hour: number; line: OcrLine }>,
): RowBand[] {
  const headerBottom = hourAnchors.reduce((max, a) => Math.max(max, a.line.bottom), 0);

  return anchors.map((anchor, index) => {
    const previous = anchors[index - 1]?.line;
    const next = anchors[index + 1]?.line;
    const cy = centerY(anchor.line);

    const top = previous
      ? (centerY(previous) + cy) / 2
      : Math.max(headerBottom + 1, anchor.line.top - lineHeight(anchor.line) * 2);

    const bottom = next ? (cy + centerY(next)) / 2 : Math.max(imageHeight, anchor.line.bottom);

    return { day: anchor.day, top, bottom };
  });
}

/* ------------------------------------------------------------------ */
/*  Wrapped-header repair                                             */
/* ------------------------------------------------------------------ */

/**
 * OCR often splits a narrow header cell into "HOUR" and "6" on separate lines.
 * Left alone that column has no anchor and every class in it is dropped, so a
 * bare "HOUR" is paired with a bare number directly beneath and overlapping it.
 */
export function mergeWrappedHourHeaders(lines: OcrLine[]): OcrLine[] {
  const wordIndices = lines
    .map((line, index) => ({ line, index }))
    .filter(({ line }) => HOUR_WORD.test(line.text.trim()));
  if (wordIndices.length === 0) return lines;

  const consumed = new Set<number>();
  const merged: OcrLine[] = [];

  for (const { line: word, index: wordIndex } of wordIndices) {
    const partner = lines
      .map((line, index) => ({ line, index }))
      .find(
        ({ line, index }) =>
          !consumed.has(index) &&
          index !== wordIndex &&
          BARE_NUMBER.test(line.text.trim()) &&
          // Directly beneath, within about two line heights...
          line.top >= word.top &&
          line.top - word.bottom < lineHeight(word) * 2 &&
          // ...and horizontally overlapping the word.
          centerX(line) >= word.left - lineWidth(word) &&
          centerX(line) <= word.right + lineWidth(word),
      );
    if (!partner) continue;

    consumed.add(wordIndex);
    consumed.add(partner.index);
    merged.push({
      text: `HOUR ${partner.line.text.trim()}`,
      left: Math.min(word.left, partner.line.left),
      top: word.top,
      right: Math.max(word.right, partner.line.right),
      bottom: partner.line.bottom,
    });
  }

  if (merged.length === 0) return lines;
  return [...lines.filter((_, index) => !consumed.has(index)), ...merged];
}
