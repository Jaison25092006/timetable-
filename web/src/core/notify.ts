/**
 * Web notifications for class alerts.
 *
 * ## The honest limitation
 * A browser cannot wake itself to fire an alarm. The Notification Triggers API
 * was never shipped, and scheduled push requires a server — which this app does
 * not have and does not want. So:
 *
 *  - while a tab (or the installed PWA) is open, in-page `setTimeout` fires each
 *    alert exactly on time, even in the background on most platforms;
 *  - when the app is reopened, anything that came due while it was closed is
 *    reported once as a catch-up summary rather than silently swallowed.
 *
 * The Android build remains the reliable alarm. The UI says so plainly instead
 * of pretending otherwise.
 */

import type { Occurrence } from './schedule.ts';
import { formatClock, notifyAt } from './schedule.ts';

const LAST_SEEN_KEY = 'classbell.lastSeen';

/** setTimeout clamps beyond ~24.8 days; we never schedule past this anyway. */
const MAX_TIMEOUT_MS = 2_000_000_000;

export type PermissionState = 'unsupported' | 'default' | 'granted' | 'denied';

export function permissionState(): PermissionState {
  if (typeof Notification === 'undefined') return 'unsupported';
  return Notification.permission as PermissionState;
}

export async function requestPermission(): Promise<PermissionState> {
  if (typeof Notification === 'undefined') return 'unsupported';
  try {
    return (await Notification.requestPermission()) as PermissionState;
  } catch {
    return permissionState();
  }
}

/* ------------------------------------------------------------------ */
/*  Message text — identical wording to the Android notifications      */
/* ------------------------------------------------------------------ */

export const alertTitle = (hour: number, course: string): string => `Hour ${hour} · ${course}`;

export function alertBody(batch: string, room: string, leadMinutes: number): string {
  const lead = [batch, room].filter(Boolean).join(' · ');
  const tail =
    leadMinutes === 0
      ? 'starting now'
      : leadMinutes === 1
        ? 'starts in 1 min'
        : `starts in ${leadMinutes} min`;
  return lead ? `${lead} — ${tail}` : tail;
}

/* ------------------------------------------------------------------ */
/*  Scheduler                                                         */
/* ------------------------------------------------------------------ */

export class AlertScheduler {
  private timers: number[] = [];
  private enabled = true;

  /** Cancels everything currently pending. */
  cancelAll(): void {
    for (const id of this.timers) clearTimeout(id);
    this.timers = [];
  }

  setEnabled(enabled: boolean): void {
    this.enabled = enabled;
    if (!enabled) this.cancelAll();
  }

  /**
   * Re-arms every alert due in the next 24 hours. Called on load, whenever the
   * data changes, and when the tab becomes visible again.
   *
   * @returns how many alerts are armed.
   */
  reschedule(occurrences: Occurrence[], now = Date.now()): number {
    this.cancelAll();
    if (!this.enabled || permissionState() !== 'granted') return 0;

    let armed = 0;
    for (const occurrence of occurrences) {
      if (occurrence.muted) continue;
      const fireAt = notifyAt(occurrence);
      const delay = fireAt - now;
      if (delay <= 0 || delay > MAX_TIMEOUT_MS) continue;

      const id = window.setTimeout(() => this.fire(occurrence), delay);
      this.timers.push(id);
      armed++;
    }
    return armed;
  }

  private fire(occurrence: Occurrence): void {
    show(
      alertTitle(occurrence.block.startHour, occurrence.block.course),
      alertBody(occurrence.block.batch, occurrence.block.room, occurrence.leadMinutes),
      `class-${occurrence.timetableId}-${occurrence.start}`,
    );
  }

  get armedCount(): number {
    return this.timers.length;
  }
}

/** Posts through the service worker when possible so it survives a tab close. */
export function show(title: string, body: string, tag: string): void {
  if (permissionState() !== 'granted') return;
  const options: NotificationOptions = {
    body,
    tag,
    icon: './icons/icon.svg',
    badge: './icons/icon.svg',
    requireInteraction: false,
  };

  navigator.serviceWorker?.ready
    .then((registration) => registration.showNotification(title, options))
    .catch(() => {
      try {
        new Notification(title, options);
      } catch {
        /* Some browsers forbid the constructor entirely; nothing else to try. */
      }
    });
}

export function sendTestNotification(): void {
  show(
    alertTitle(4, '23CS2014 Database Management Systems Lab'),
    alertBody('Batch 4 CTC II', 'Lab 12', 2),
    'classbell-test',
  );
}

/* ------------------------------------------------------------------ */
/*  Catch-up                                                          */
/* ------------------------------------------------------------------ */

export interface MissedSummary {
  count: number;
  first: Occurrence;
}

/**
 * Anything that came due while the app was closed. Reported once, so the user
 * knows the app was shut rather than believing it simply failed.
 */
export function collectMissed(occurrences: Occurrence[], now = Date.now()): MissedSummary | null {
  const lastSeenRaw = localStorage.getItem(LAST_SEEN_KEY);
  const lastSeen = lastSeenRaw ? Number(lastSeenRaw) : now;
  localStorage.setItem(LAST_SEEN_KEY, String(now));

  if (!Number.isFinite(lastSeen) || lastSeen >= now) return null;
  // A gap under two minutes is a page refresh, not an absence.
  if (now - lastSeen < 120_000) return null;

  const missed = occurrences
    .filter((o) => !o.muted)
    .filter((o) => {
      const fire = notifyAt(o);
      return fire > lastSeen && fire <= now;
    })
    .sort((a, b) => a.start - b.start);

  const first = missed[0];
  if (!first) return null;
  return { count: missed.length, first };
}

export function missedMessage(summary: MissedSummary): string {
  const when = formatClock(summary.first.start);
  const name = summary.first.block.course;
  return summary.count === 1
    ? `Missed while closed: ${name} at ${when}.`
    : `Missed while closed: ${summary.count} alerts, from ${name} at ${when}.`;
}

export function touchLastSeen(): void {
  localStorage.setItem(LAST_SEEN_KEY, String(Date.now()));
}
