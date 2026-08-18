/**
 * Scan a photographed timetable.
 *
 * Uses Tesseract.js — WebAssembly OCR that runs entirely in the browser, no API
 * key and no upload. It is lazy-loaded so the main bundle stays small, and the
 * engine plus language data are cached by the service worker after first use.
 *
 * The review step is unskippable, for the same reason as on Android: OCR of a
 * dense grid *will* misread something, and these rows become alerts.
 */

import {
  HOURS,
  WEEKDAYS,
  type ClassSlot,
  type ClassType,
  type Day,
  type Timetable,
  DEFAULT_STARTS,
  dayShort,
  emptyTimetable,
  hashString,
  parseTime,
} from '../core/model.ts';
import { type Diagnostics, type OcrLine, reconstruct } from '../ocr/grid.ts';
import { ICONS, h, icon } from './dom.ts';
import {
  chip,
  emptyState,
  openDialog,
  sectionTitle,
  stagger,
  switchControl,
  tag,
  toast,
  withAccent,
} from './shared.ts';
import { go, isDark, state, upsertTimetable } from './state.ts';
import { subjectPalette } from '../core/colors.ts';

interface ScanRow {
  day: Day;
  hour: number;
  course: string;
  batch: string;
  room: string;
  type: ClassType;
  flagged: boolean;
  rawText: string;
}

type Stage =
  | { kind: 'choose' }
  | { kind: 'prepared'; file: File; url: string; rotation: number; boost: boolean }
  | { kind: 'working'; progress: number; label: string }
  | { kind: 'review'; rows: ScanRow[]; diagnostics: Diagnostics }
  | { kind: 'failed'; diagnostics: Diagnostics | null };

let stage: Stage = { kind: 'choose' };
let draftName = 'Scanned timetable';
let draftStarts: Record<number, string> = { ...DEFAULT_STARTS };
let draftAlarms = true;

/** Resets when leaving the tab, so a half-finished scan does not linger. */
export function resetScan(): void {
  if (stage.kind === 'prepared') URL.revokeObjectURL(stage.url);
  stage = { kind: 'choose' };
  draftName = 'Scanned timetable';
  draftStarts = { ...DEFAULT_STARTS };
  draftAlarms = true;
}

const rerender = () => go('scan');

export function renderScan(root: HTMLElement): void {
  root.appendChild(h('h1', {}, 'Scan timetable'));

  switch (stage.kind) {
    case 'choose':
      renderChoose(root);
      break;
    case 'prepared':
      renderPrepared(root, stage);
      break;
    case 'working':
      renderWorking(root, stage);
      break;
    case 'failed':
      renderFailed(root, stage);
      break;
    case 'review':
      renderReview(root, stage);
      break;
  }
}

/* ------------------------------------------------------------------ */

function renderChoose(root: HTMLElement): void {
  const pick = (capture: boolean) => {
    const input = h('input', { type: 'file' });
    input.accept = 'image/*';
    // `capture` asks a phone to open the camera directly; desktops ignore it.
    if (capture) input.setAttribute('capture', 'environment');
    input.addEventListener('change', () => {
      const file = input.files?.[0];
      if (!file) return;
      stage = { kind: 'prepared', file, url: URL.createObjectURL(file), rotation: 0, boost: false };
      rerender();
    });
    input.click();
  };

  root.appendChild(
    emptyState(
      ICONS.scan,
      'Scan a timetable',
      'Photograph the printed grid, or pick a screenshot. Everything is read in your browser — ' +
      'no upload, no account.',
    ),
  );

  root.appendChild(
    h('div', { class: 'stack', style: 'max-width:420px;margin:0 auto' },
      h('button', { class: 'btn btn--block', onclick: () => pick(true) },
        icon(ICONS.camera, 20), 'Take a photo'),
      h('button', { class: 'btn btn--ghost btn--block', onclick: () => pick(false) },
        icon(ICONS.image, 20), 'Choose an image'),
      h('button', { class: 'btn btn--text btn--block', onclick: () => { resetScan(); go('timetables'); } },
        'Enter it manually instead')),
  );
}

function renderPrepared(root: HTMLElement, current: Extract<Stage, { kind: 'prepared' }>): void {
  const img = h('img', { class: 'preview-img', src: current.url, alt: 'Selected timetable' });
  img.style.transform = `rotate(${current.rotation}deg)`;
  if (current.boost) img.style.filter = 'grayscale(1) contrast(1.7)';

  root.appendChild(stagger(h('div', { class: 'card card--raised' }, img), 0));

  root.appendChild(
    h('p', { class: 'muted small', style: 'margin:14px 4px' },
      'Straighten it if needed. High contrast helps faint printing, but can crush a shadowed corner.'),
  );

  root.appendChild(
    h('div', { class: 'row wrap', style: 'gap:8px' },
      chip('Rotate', false, () => {
        stage = { ...current, rotation: (current.rotation + 90) % 360 };
        rerender();
      }),
      chip('High contrast', current.boost, () => {
        stage = { ...current, boost: !current.boost };
        rerender();
      })),
  );

  root.appendChild(
    h('div', { class: 'stack', style: 'margin-top:18px' },
      h('button', { class: 'btn btn--block', onclick: () => void runOcr(current) },
        icon(ICONS.scan, 20), 'Read the timetable'),
      h('button', { class: 'btn btn--text btn--block', onclick: () => { resetScan(); rerender(); } },
        'Choose a different image')),
  );
}

function renderWorking(root: HTMLElement, current: Extract<Stage, { kind: 'working' }>): void {
  root.appendChild(
    h('div', { class: 'card', style: 'text-align:center;padding:40px 20px' },
      h('div', { class: 'spinner' }),
      h('h3', { style: 'margin-top:18px' }, current.label),
      h('p', { class: 'muted small', style: 'margin-top:6px' },
        `${Math.round(current.progress * 100)}% · running in your browser, nothing is uploaded`)),
  );
}

function renderFailed(root: HTMLElement, current: Extract<Stage, { kind: 'failed' }>): void {
  root.appendChild(
    emptyState(
      ICONS.warn,
      "Couldn't read that grid",
      (current.diagnostics?.message ?? 'No text was recognised in that image.') +
      '\n\nTry again with the sheet flat and evenly lit, the whole table in frame, and the ' +
      'camera square on rather than at an angle.',
    ),
  );
  root.appendChild(
    h('div', { class: 'stack', style: 'max-width:420px;margin:0 auto' },
      h('button', { class: 'btn btn--block', onclick: () => { resetScan(); rerender(); } },
        'Try another photo'),
      h('button', { class: 'btn btn--ghost btn--block', onclick: () => { resetScan(); go('timetables'); } },
        'Enter it manually')),
  );
}

/* ------------------------------------------------------------------ */
/*  OCR                                                               */
/* ------------------------------------------------------------------ */

async function runOcr(current: Extract<Stage, { kind: 'prepared' }>): Promise<void> {
  stage = { kind: 'working', progress: 0, label: 'Loading the OCR engine…' };
  rerender();

  try {
    const bitmap = await prepareBitmap(current);

    // Lazy: the engine is ~2 MB of wasm and only ever needed here.
    const { createWorker } = await import('tesseract.js');
    const worker = await createWorker('eng', 1, {
      logger: (message: { status: string; progress: number }) => {
        if (stage.kind !== 'working') return;
        stage = {
          kind: 'working',
          progress: message.progress ?? 0,
          label: message.status === 'recognizing text' ? 'Reading the grid…' : 'Preparing…',
        };
        rerender();
      },
    });

    const { data } = await worker.recognize(bitmap, {}, { blocks: true });
    await worker.terminate();

    const lines = extractLines(data);
    const result = reconstruct({
      lines,
      imageWidth: bitmap.width,
      imageHeight: bitmap.height,
    });

    if (result.cells.length === 0) {
      stage = { kind: 'failed', diagnostics: result.diagnostics };
    } else {
      draftName = 'Scanned timetable';
      stage = {
        kind: 'review',
        diagnostics: result.diagnostics,
        rows: result.cells.map((cell) => ({
          day: cell.day,
          hour: cell.hour,
          course: cell.parsed.course,
          batch: cell.parsed.batch,
          room: cell.parsed.room,
          type: 'AUTO' as ClassType,
          flagged: cell.parsed.needsReview,
          rawText: cell.parsed.rawText,
        })),
      };
    }
  } catch (error) {
    console.error('OCR failed', error);
    stage = { kind: 'failed', diagnostics: null };
  }
  rerender();
}

/**
 * Decodes, rotates and optionally flattens the image to high-contrast greyscale
 * on a canvas — the browser equivalent of ImagePrep.kt.
 */
async function prepareBitmap(
  current: Extract<Stage, { kind: 'prepared' }>,
): Promise<HTMLCanvasElement> {
  // createImageBitmap applies EXIF orientation for us with this option.
  const source = await createImageBitmap(current.file, { imageOrientation: 'from-image' });

  // Cap the long edge: more pixels than this buys no accuracy on a page-sized
  // subject and costs a lot of memory on a phone.
  const MAX = 2200;
  const scale = Math.min(1, MAX / Math.max(source.width, source.height));
  const w = Math.round(source.width * scale);
  const hgt = Math.round(source.height * scale);

  const swap = current.rotation === 90 || current.rotation === 270;
  const canvas = document.createElement('canvas');
  canvas.width = swap ? hgt : w;
  canvas.height = swap ? w : hgt;

  const ctx = canvas.getContext('2d');
  if (!ctx) throw new Error('Canvas unavailable');

  ctx.translate(canvas.width / 2, canvas.height / 2);
  ctx.rotate((current.rotation * Math.PI) / 180);
  ctx.drawImage(source, -w / 2, -hgt / 2, w, hgt);
  source.close();

  if (current.boost) {
    ctx.setTransform(1, 0, 0, 1, 0, 0);
    const image = ctx.getImageData(0, 0, canvas.width, canvas.height);
    const pixels = image.data;
    const contrast = 1.7;
    const intercept = 128 * (1 - contrast);
    for (let i = 0; i < pixels.length; i += 4) {
      const grey = 0.299 * pixels[i]! + 0.587 * pixels[i + 1]! + 0.114 * pixels[i + 2]!;
      const value = Math.max(0, Math.min(255, grey * contrast + intercept));
      pixels[i] = value;
      pixels[i + 1] = value;
      pixels[i + 2] = value;
    }
    ctx.putImageData(image, 0, 0);
  }

  return canvas;
}

/** Pulls positioned lines out of whatever shape this Tesseract build returns. */
function extractLines(data: unknown): OcrLine[] {
  const lines: OcrLine[] = [];
  const seen = new Set<unknown>();

  const visit = (node: unknown): void => {
    if (!node || typeof node !== 'object' || seen.has(node)) return;
    seen.add(node);
    const record = node as Record<string, unknown>;

    const bbox = record.bbox as { x0: number; y0: number; x1: number; y1: number } | undefined;
    const text = typeof record.text === 'string' ? record.text.trim() : '';
    const kids = record.lines ?? record.paragraphs ?? record.blocks ?? record.words;

    // A node with a box, text, and no line children of its own is a line.
    if (bbox && text && !Array.isArray(record.lines)) {
      const hasWords = Array.isArray(record.words);
      const isLineLike = hasWords || !Array.isArray(kids);
      if (isLineLike) {
        lines.push({ text, left: bbox.x0, top: bbox.y0, right: bbox.x1, bottom: bbox.y1 });
        return;
      }
    }

    for (const key of ['blocks', 'paragraphs', 'lines'] as const) {
      const child = record[key];
      if (Array.isArray(child)) child.forEach(visit);
    }
  };

  visit(data);
  return lines;
}

/* ------------------------------------------------------------------ */
/*  Review                                                            */
/* ------------------------------------------------------------------ */

function renderReview(root: HTMLElement, current: Extract<Stage, { kind: 'review' }>): void {
  const flagged = current.rows.filter((r) => r.flagged).length;

  const nameInput = h('input', { type: 'text', value: draftName });
  nameInput.addEventListener('input', () => { draftName = nameInput.value; });

  root.appendChild(
    stagger(
      h('div', { class: 'card card--raised' },
        h('h3', {}, 'Check before saving'),
        h('p', { class: 'muted small', style: 'margin-top:4px' },
          current.diagnostics.message +
          (flagged > 0
            ? ` ${flagged} cell${flagged === 1 ? '' : 's'} had no course code — marked below.`
            : '')),
        h('label', { class: 'field', style: 'margin-top:12px' },
          h('span', {}, 'Timetable name'), nameInput)),
      0,
    ),
  );

  root.appendChild(
    stagger(
      h('div', { class: 'card' },
        h('div', { class: 'row' },
          icon(ICONS.clock, 20),
          h('div', { class: 'col grow' },
            h('h3', {}, 'Period times'),
            h('p', { class: 'muted small' },
              `H1 ${draftStarts[1]} · H2 ${draftStarts[2]} · …`)),
          h('button', { class: 'btn btn--text', onclick: () => editPeriods() }, 'Edit')),
        h('div', { class: 'row', style: 'margin-top:12px' },
          h('div', { class: 'col grow' },
            h('h3', {}, 'Turn alerts on'),
            h('p', { class: 'muted small' }, 'Starts notifying as soon as you confirm')),
          switchControl(draftAlarms, (value) => { draftAlarms = value; }, 'Alerts on'))),
      1,
    ),
  );

  root.appendChild(
    sectionTitle(`${current.rows.length} classes found`,
      h('button', { class: 'btn btn--text', onclick: () => addRow(current) },
        icon(ICONS.add, 18), 'Add cell')),
  );

  current.rows.forEach((row, index) => {
    root.appendChild(reviewRow(current, row, index));
  });

  root.appendChild(
    h('div', { class: 'stack', style: 'margin-top:18px' },
      h('button', { class: 'btn btn--block', onclick: () => void confirmSave(current) },
        icon(ICONS.check, 20), 'Confirm and save'),
      h('button', { class: 'btn btn--ghost btn--block', onclick: () => { resetScan(); rerender(); } },
        'Scan a different photo')),
  );
}

function reviewRow(
  current: Extract<Stage, { kind: 'review' }>,
  row: ScanRow,
  index: number,
): HTMLElement {
  const colors = subjectPalette(row.course || 'unknown', isDark());

  const card = withAccent(
    h('div', {
      class: 'card card--accent pressable',
      style: `margin-bottom:8px;background:${colors.container};color:${colors.onContainer}`,
    }),
    colors.accent,
  );

  const detail = [row.batch, row.room].filter(Boolean).join(' · ');

  card.appendChild(
    h('div', { class: 'row' },
      h('div', { class: 'col', style: 'width:60px;flex:none' },
        h('span', { class: 'bold small' }, `${dayShort(row.day)} H${row.hour}`),
        h('span', { class: 'tiny', style: 'opacity:.75' }, draftStarts[row.hour] ?? '--:--')),
      h('div', { class: 'col grow' },
        h('span', {}, row.course || '(empty)'),
        detail ? h('span', { class: 'tiny', style: 'opacity:.8' }, detail) : null,
        row.flagged
          ? h('div', { style: 'margin-top:5px' }, tag('No course code — check this', 'chip--warn'))
          : null),
      h('button', { class: 'btn btn--text', onclick: () => editRow(current, row) },
        icon(ICONS.edit, 18)),
      h('button', {
        class: 'btn btn--text',
        'aria-label': 'Remove',
        onclick: () => {
          stage = { ...current, rows: current.rows.filter((r) => r !== row) };
          rerender();
        },
      }, icon(ICONS.trash, 18))),
  );

  return stagger(card, index);
}

function addRow(current: Extract<Stage, { kind: 'review' }>): void {
  const taken = new Set(current.rows.map((r) => `${r.day}-${r.hour}`));
  let day: Day = 'MON';
  let hour = 1;
  outer: for (const candidate of WEEKDAYS) {
    for (const h2 of HOURS) {
      if (!taken.has(`${candidate}-${h2}`)) {
        day = candidate;
        hour = h2;
        break outer;
      }
    }
  }
  editRow(current, { day, hour, course: '', batch: '', room: '', type: 'AUTO', flagged: false, rawText: '' }, true);
}

function editRow(
  current: Extract<Stage, { kind: 'review' }>,
  row: ScanRow,
  isNew = false,
): void {
  let day = row.day;
  let hour = row.hour;
  let type = row.type;

  const courseInput = h('input', { type: 'text', value: row.course });
  const batchInput = h('input', { type: 'text', value: row.batch });
  const roomInput = h('input', { type: 'text', value: row.room });

  const dayRow = h('div', { class: 'row wrap', style: 'gap:6px' });
  const hourRow = h('div', { class: 'row wrap', style: 'gap:6px' });
  const typeRow = h('div', { class: 'row wrap', style: 'gap:6px' });

  const redraw = () => {
    dayRow.replaceChildren();
    [...WEEKDAYS, 'SAT' as Day].forEach((candidate) => {
      dayRow.appendChild(chip(dayShort(candidate), candidate === day, () => { day = candidate; redraw(); }));
    });
    hourRow.replaceChildren();
    HOURS.forEach((candidate) => {
      hourRow.appendChild(chip(`H${candidate}`, candidate === hour, () => { hour = candidate; redraw(); }));
    });
    typeRow.replaceChildren();
    (['AUTO', 'LECTURE', 'LAB'] as ClassType[]).forEach((candidate) => {
      typeRow.appendChild(
        chip(candidate === 'AUTO' ? 'Auto' : candidate === 'LAB' ? 'Lab' : 'Lecture',
          candidate === type, () => { type = candidate; redraw(); }),
      );
    });
  };
  redraw();

  const body = h('div', { class: 'stack' },
    h('div', {}, h('span', { class: 'muted tiny' }, 'Day'), dayRow),
    h('div', {}, h('span', { class: 'muted tiny' }, 'Hour'), hourRow),
    h('label', { class: 'field' }, h('span', {}, 'Course'), courseInput),
    h('label', { class: 'field' }, h('span', {}, 'Batch'), batchInput),
    h('label', { class: 'field' }, h('span', {}, 'Room'), roomInput),
    h('div', {}, h('span', { class: 'muted tiny' }, 'Alert profile'), typeRow));

  if (row.rawText) {
    body.appendChild(
      h('div', {},
        h('span', { class: 'muted tiny' }, 'OCR read:'),
        h('pre', { class: 'mono tiny', style: 'white-space:pre-wrap;margin:4px 0 0' }, row.rawText)),
    );
  }

  openDialog(isNew ? 'Add class' : 'Edit class', body, [
    { label: 'Cancel', onClick: () => undefined },
    {
      label: 'Save',
      primary: true,
      onClick: () => {
        const course = courseInput.value.trim();
        if (!course) return false;
        const clash = current.rows.some((r) => r !== row && r.day === day && r.hour === hour);
        if (clash) {
          toast('That slot already has a class');
          return false;
        }
        const updated: ScanRow = {
          day,
          hour,
          course,
          batch: batchInput.value.trim(),
          room: roomInput.value.trim(),
          type,
          // Once a human has touched it, it is no longer suspect.
          flagged: false,
          rawText: row.rawText,
        };
        const rows = isNew
          ? [...current.rows, updated]
          : current.rows.map((r) => (r === row ? updated : r));
        rows.sort((a, b) => a.day.localeCompare(b.day) || a.hour - b.hour);
        stage = { ...current, rows };
        rerender();
        return undefined;
      },
    },
  ]);
}

function editPeriods(): void {
  const inputs = new Map<number, HTMLInputElement>();
  const body = h('div', { class: 'stack' },
    h('p', { class: 'muted small' },
      'These are rarely printed on a timetable, so they default to the usual values.'));

  for (const hour of HOURS) {
    const input = h('input', { type: 'text', value: draftStarts[hour] ?? '', placeholder: 'HH:mm' });
    inputs.set(hour, input);
    body.appendChild(
      h('label', { class: 'field row', style: 'gap:10px;align-items:center' },
        h('span', { style: 'width:38px;margin:0' }, `H${hour}`), input),
    );
  }

  openDialog('Period start times', body, [
    { label: 'Cancel', onClick: () => undefined },
    {
      label: 'Save',
      primary: true,
      onClick: () => {
        const next: Record<number, string> = {};
        for (const [hour, input] of inputs) {
          const text = input.value.trim();
          if (parseTime(text) == null) {
            toast(`H${hour} is not a valid HH:mm time`);
            return false;
          }
          next[hour] = text;
        }
        draftStarts = next;
        rerender();
        return undefined;
      },
    },
  ]);
}

async function confirmSave(current: Extract<Stage, { kind: 'review' }>): Promise<void> {
  const valid = current.rows.filter((r) => r.course.trim());
  if (valid.length === 0) {
    toast('Nothing to save yet');
    return;
  }

  const name = draftName.trim() || 'Scanned timetable';
  const slots: ClassSlot[] = valid.map((r) => ({
    day: r.day,
    hour: r.hour,
    course: r.course.trim(),
    batch: r.batch.trim(),
    room: r.room.trim(),
    type: r.type,
  }));

  const timetable: Timetable = {
    ...emptyTimetable(name),
    ownerLabel: 'Scanned',
    colorSeed: hashString(name),
    alarmsEnabled: draftAlarms,
    periodStarts: { ...draftStarts },
    slots,
  };

  await upsertTimetable(timetable);
  toast(`Saved ${slots.length} classes`);
  const id = timetable.id;
  resetScan();
  state.editingId = id;
  go('timetables');
}
