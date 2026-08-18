/**
 * Persistence. IndexedDB for timetables (they can get large and are the thing
 * you would hate to lose), localStorage for small settings and mutes.
 *
 * Everything is local. There is no network call anywhere in this app.
 */

import {
  DEFAULT_LEAD_MINUTES,
  type Timetable,
  emptyTimetable,
  hashString,
} from './model.ts';
import { type MuteState, emptyMutes } from './schedule.ts';

const DB_NAME = 'classbell';
const DB_VERSION = 1;
const STORE = 'timetables';

const SETTINGS_KEY = 'classbell.settings';
const MUTES_KEY = 'classbell.mutes';
const SEEDED_KEY = 'classbell.seeded';

/* ------------------------------------------------------------------ */
/*  IndexedDB                                                         */
/* ------------------------------------------------------------------ */

function openDb(): Promise<IDBDatabase> {
  return new Promise((resolve, reject) => {
    const request = indexedDB.open(DB_NAME, DB_VERSION);
    request.onupgradeneeded = () => {
      const db = request.result;
      if (!db.objectStoreNames.contains(STORE)) {
        db.createObjectStore(STORE, { keyPath: 'id' });
      }
    };
    request.onsuccess = () => resolve(request.result);
    request.onerror = () => reject(request.error);
  });
}

function tx<T>(mode: IDBTransactionMode, run: (store: IDBObjectStore) => IDBRequest<T>): Promise<T> {
  return openDb().then(
    (db) =>
      new Promise<T>((resolve, reject) => {
        const transaction = db.transaction(STORE, mode);
        const request = run(transaction.objectStore(STORE));
        request.onsuccess = () => resolve(request.result);
        request.onerror = () => reject(request.error);
        transaction.oncomplete = () => db.close();
      }),
  );
}

/**
 * IndexedDB is unavailable in some private-browsing modes and can be blocked
 * outright by storage settings. Rather than letting that reject and leave the
 * app spinning forever, the first failure flips this flag and everything falls
 * back to localStorage — smaller, but the app stays completely usable.
 */
let idbUnavailable = false;
const FALLBACK_KEY = 'classbell.timetables';

function readFallback(): Timetable[] {
  try {
    const raw = localStorage.getItem(FALLBACK_KEY);
    return raw ? (JSON.parse(raw) as Timetable[]) : [];
  } catch {
    return [];
  }
}

function writeFallback(timetables: Timetable[]): void {
  try {
    localStorage.setItem(FALLBACK_KEY, JSON.stringify(timetables));
  } catch {
    /* Storage is full or blocked entirely; nothing further we can do. */
  }
}

export function storageIsDegraded(): boolean {
  return idbUnavailable;
}

export async function loadTimetables(): Promise<Timetable[]> {
  if (!idbUnavailable) {
    try {
      const all = await tx<Timetable[]>('readonly', (store) =>
        store.getAll() as IDBRequest<Timetable[]>,
      );
      return all.sort((a, b) => a.createdAt - b.createdAt);
    } catch {
      idbUnavailable = true;
    }
  }
  return readFallback().sort((a, b) => a.createdAt - b.createdAt);
}

export async function saveTimetable(timetable: Timetable): Promise<void> {
  if (!idbUnavailable) {
    try {
      await tx('readwrite', (store) => store.put(timetable) as IDBRequest<IDBValidKey>);
      return;
    } catch {
      idbUnavailable = true;
    }
  }
  const all = readFallback().filter((t) => t.id !== timetable.id);
  all.push(timetable);
  writeFallback(all);
}

export async function deleteTimetable(id: string): Promise<void> {
  if (!idbUnavailable) {
    try {
      await tx('readwrite', (store) => store.delete(id) as unknown as IDBRequest<undefined>);
      return;
    } catch {
      idbUnavailable = true;
    }
  }
  writeFallback(readFallback().filter((t) => t.id !== id));
}

/* ------------------------------------------------------------------ */
/*  Settings                                                          */
/* ------------------------------------------------------------------ */

export interface Settings {
  defaultLeadMinutes: number;
  reduceMotion: boolean;
  /** Explicit theme choice; 'system' follows the OS. */
  theme: 'system' | 'light' | 'dark';
  /** Muted for the whole app while a tab is open. */
  notificationsEnabled: boolean;
}

const DEFAULT_SETTINGS: Settings = {
  defaultLeadMinutes: DEFAULT_LEAD_MINUTES,
  reduceMotion: false,
  theme: 'system',
  notificationsEnabled: true,
};

export function loadSettings(): Settings {
  try {
    const raw = localStorage.getItem(SETTINGS_KEY);
    if (!raw) return { ...DEFAULT_SETTINGS };
    return { ...DEFAULT_SETTINGS, ...(JSON.parse(raw) as Partial<Settings>) };
  } catch {
    return { ...DEFAULT_SETTINGS };
  }
}

export function saveSettings(settings: Settings): void {
  localStorage.setItem(SETTINGS_KEY, JSON.stringify(settings));
}

/* ------------------------------------------------------------------ */
/*  Mutes                                                             */
/* ------------------------------------------------------------------ */

interface StoredMutes {
  days: string[];
  classes: string[];
}

export function loadMutes(): MuteState {
  try {
    const raw = localStorage.getItem(MUTES_KEY);
    if (!raw) return emptyMutes();
    const parsed = JSON.parse(raw) as StoredMutes;
    return {
      days: new Set(parsed.days ?? []),
      classes: new Set(parsed.classes ?? []),
    };
  } catch {
    return emptyMutes();
  }
}

export function saveMutes(mutes: MuteState): void {
  const payload: StoredMutes = {
    days: [...mutes.days],
    classes: [...mutes.classes],
  };
  localStorage.setItem(MUTES_KEY, JSON.stringify(payload));
}

/** Mutes only apply to a date, so past ones are dead weight. */
export function pruneMutes(mutes: MuteState, todayIso: string): MuteState {
  const days = new Set([...mutes.days].filter((d) => d >= todayIso));
  const classes = new Set([...mutes.classes].filter((k) => (k.split('|')[0] ?? '') >= todayIso));
  return { days, classes };
}

/* ------------------------------------------------------------------ */
/*  First-run seed                                                    */
/* ------------------------------------------------------------------ */

/** The same starter timetable the Android app seeds, so the two match. */
export function seedTimetable(): Timetable {
  const base = emptyTimetable('My Timetable');
  const s = (day: Timetable['slots'][number]['day'], hour: number, course: string, batch = '', room = '') => ({
    day,
    hour,
    course,
    batch,
    room,
    type: 'AUTO' as const,
  });

  const TOC = '23CS2046 Theory of Computation';
  const DSE = '23CS2024 Data Science Ecosystem';
  const DBMS = '23CS2013 Database Management Systems';
  const DBMS_LAB = '23CS2014 Database Management Systems Lab';
  const DSE_LAB = '23CS2025 Data Science Ecosystem Lab';
  const QC = '23CS2037 Quantum Computing';
  const WT = '23CS2048 Web Technology';
  const WT_LAB = '23CS2049 Web Technology Lab';

  return {
    ...base,
    ownerLabel: 'Me',
    alarmsEnabled: true,
    colorSeed: hashString('My Timetable'),
    slots: [
      s('MON', 1, 'Assembly'),
      s('MON', 2, TOC, 'Batch 6 CSE', 'CSLH007'),
      s('MON', 3, DSE, 'Batch 4', 'CSLH007'),
      s('MON', 7, DBMS, 'Batch 2', 'CSLH401'),
      s('MON', 11, 'SIP2912 Summer Internship Program', 'Batch 8', 'Lecture Hall I'),

      s('TUE', 1, 'Assembly'),
      s('TUE', 2, DBMS, 'Batch 2', 'CSLH401'),
      s('TUE', 3, QC, 'Batch 1', 'CSLH006'),
      s('TUE', 4, DBMS_LAB, 'Batch 4 CTC II', 'Lab 12'),
      s('TUE', 5, DBMS_LAB, 'Batch 4 CTC II', 'Lab 12'),
      s('TUE', 7, TOC, 'Batch 6 CSE', 'CSLH007'),
      s('TUE', 8, WT, 'Batch 1', 'CSLH006'),

      s('WED', 1, 'Assembly'),
      s('WED', 2, DSE, 'Batch 4', 'CSLH007'),
      s('WED', 4, WT_LAB, 'Batch 4', 'IOT Lab'),
      s('WED', 5, WT_LAB, 'Batch 4', 'IOT Lab'),

      s('THU', 1, 'Assembly'),
      s('THU', 2, TOC, 'Batch 6 CSE', 'CSLH007'),
      s('THU', 3, DBMS, 'Batch 2', 'CSLH401'),
      s('THU', 4, DSE_LAB, 'Batch 4 CTC II', 'Lab 10'),
      s('THU', 5, DSE_LAB, 'Batch 4 CTC II', 'Lab 10'),
      s('THU', 7, QC, 'Batch 1', 'CSLH006'),
      s('THU', 8, WT, 'Batch 1', 'CSLH006'),

      s('FRI', 1, 'Assembly'),
      s('FRI', 2, WT, 'Batch 1', 'CSLH006'),
      s('FRI', 3, QC, 'Batch 1', 'CSLH006'),
      s('FRI', 7, DSE, 'Batch 4', 'CSLH007'),
      s('FRI', 8, '21SE2008 Skill Development (Combined Class)', 'Batch 33', 'CSLH007'),
      s('FRI', 9, '21SE2010 Mentor (Combined Class)', 'Batch 128', 'Lecture Hall I'),
    ],
  };
}

/** Runs once, guarded by a flag, exactly like the Android first-launch seed. */
export async function seedIfNeeded(): Promise<Timetable[]> {
  // loadTimetables already degrades to localStorage, so this cannot reject.
  const existing = await loadTimetables();
  if (localStorage.getItem(SEEDED_KEY) === '1' || existing.length > 0) {
    localStorage.setItem(SEEDED_KEY, '1');
    return existing;
  }
  const seeded = seedTimetable();
  await saveTimetable(seeded);
  localStorage.setItem(SEEDED_KEY, '1');
  return [seeded];
}
