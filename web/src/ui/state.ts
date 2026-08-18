/**
 * The single mutable app state plus a subscribe/notify loop.
 *
 * Deliberately one object and one re-render: the screens are small, and a
 * predictable "state changed -> redraw the current tab" beats fine-grained
 * reactivity for something this size.
 */

import { type Timetable } from '../core/model.ts';
import { type MuteState } from '../core/schedule.ts';
import {
  type Settings,
  deleteTimetable,
  loadMutes,
  loadSettings,
  loadTimetables,
  pruneMutes,
  saveMutes,
  saveSettings,
  saveTimetable,
  seedIfNeeded,
} from '../core/store.ts';
import { isoDate } from '../core/schedule.ts';
import { AlertScheduler } from '../core/notify.ts';

export type Tab = 'home' | 'timetables' | 'week' | 'scan' | 'settings';

export interface AppState {
  tab: Tab;
  timetables: Timetable[];
  settings: Settings;
  mutes: MuteState;
  /** Timetable currently open in the editor, if any. */
  editingId: string | null;
  /** Week tab's selected timetable. */
  weekId: string | null;
  ready: boolean;
}

export const state: AppState = {
  tab: 'home',
  timetables: [],
  settings: loadSettings(),
  mutes: loadMutes(),
  editingId: null,
  weekId: null,
  ready: false,
};

export const scheduler = new AlertScheduler();

type Listener = () => void;
const listeners = new Set<Listener>();

export function subscribe(listener: Listener): () => void {
  listeners.add(listener);
  return () => listeners.delete(listener);
}

export function notify(): void {
  for (const listener of listeners) listener();
}

/* ------------------------------------------------------------------ */
/*  Bootstrapping                                                     */
/* ------------------------------------------------------------------ */

export async function init(): Promise<void> {
  // Whatever happens in here, `ready` must end up true. Leaving it false on a
  // storage failure is what turns a recoverable problem into a permanent
  // loading spinner.
  try {
    state.timetables = await seedIfNeeded();
    if (state.timetables.length === 0) state.timetables = await loadTimetables();
  } catch (error) {
    console.error('ClassBell: could not load stored timetables', error);
    state.timetables = [];
  }

  try {
    state.mutes = pruneMutes(state.mutes, isoDate(new Date()));
    saveMutes(state.mutes);
  } catch {
    /* Mutes are a nicety; never let them block startup. */
  }

  scheduler.setEnabled(state.settings.notificationsEnabled);
  state.ready = true;
  notify();
}

/* ------------------------------------------------------------------ */
/*  Mutations — every one persists then notifies                      */
/* ------------------------------------------------------------------ */

export async function upsertTimetable(timetable: Timetable): Promise<void> {
  const index = state.timetables.findIndex((t) => t.id === timetable.id);
  if (index >= 0) state.timetables[index] = timetable;
  else state.timetables.push(timetable);
  await saveTimetable(timetable);
  notify();
}

export async function removeTimetable(id: string): Promise<void> {
  state.timetables = state.timetables.filter((t) => t.id !== id);
  await deleteTimetable(id);
  notify();
}

export function updateSettings(patch: Partial<Settings>): void {
  state.settings = { ...state.settings, ...patch };
  saveSettings(state.settings);
  if (patch.notificationsEnabled !== undefined) {
    scheduler.setEnabled(patch.notificationsEnabled);
  }
  applyTheme();
  notify();
}

export function setMutes(mutes: MuteState): void {
  state.mutes = mutes;
  saveMutes(mutes);
  notify();
}

export function toggleDayMute(date: Date, muted: boolean): void {
  const key = isoDate(date);
  const days = new Set(state.mutes.days);
  if (muted) days.add(key);
  else days.delete(key);
  setMutes({ days, classes: state.mutes.classes });
}

export function toggleClassMute(key: string, muted: boolean): void {
  const classes = new Set(state.mutes.classes);
  if (muted) classes.add(key);
  else classes.delete(key);
  setMutes({ days: state.mutes.days, classes });
}

export function go(tab: Tab): void {
  state.tab = tab;
  notify();
}

/* ------------------------------------------------------------------ */
/*  Theme                                                             */
/* ------------------------------------------------------------------ */

export function isDark(): boolean {
  if (state.settings.theme === 'dark') return true;
  if (state.settings.theme === 'light') return false;
  return !window.matchMedia('(prefers-color-scheme: light)').matches;
}

export function applyTheme(): void {
  const root = document.documentElement;
  root.dataset.theme = isDark() ? 'dark' : 'light';
  root.dataset.reduceMotion = state.settings.reduceMotion ? '1' : '0';
}

/** Only the alarm-enabled timetables drive Home, the alerts and the widget-equivalent. */
export const enabledTimetables = (): Timetable[] =>
  state.timetables.filter((t) => t.alarmsEnabled);
