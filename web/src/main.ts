/** App shell: bootstrap, tab routing, the alert loop and the countdown ticker. */

import './style.css';

import { occurrencesOn } from './core/schedule.ts';
import { collectMissed, missedMessage, permissionState, touchLastSeen } from './core/notify.ts';
import { ICONS, h, icon } from './ui/dom.ts';
import { toast } from './ui/shared.ts';
import { renderHome, tickCountdowns } from './ui/home.ts';
import { renderTimetables } from './ui/timetables.ts';
import { renderWeek } from './ui/week.ts';
import { renderSettings } from './ui/settings.ts';
import { renderScan, resetScan } from './ui/scan.ts';
import {
  type Tab,
  applyTheme,
  enabledTimetables,
  go,
  init,
  scheduler,
  state,
  subscribe,
} from './ui/state.ts';

/* ------------------------------------------------------------------ */
/*  Tab bar                                                           */
/* ------------------------------------------------------------------ */

/**
 * Declared before the shell is built, not after. `buildTabBar` is hoisted but
 * this `const` is not, so calling it above this line threw a temporal-dead-zone
 * ReferenceError that killed the whole module — a blank page, with no compile
 * or build error to warn you. See boot.test.ts.
 */
const TABS: Array<{ tab: Tab; label: string; path: string }> = [
  { tab: 'home', label: 'Home', path: ICONS.home },
  { tab: 'timetables', label: 'Timetables', path: ICONS.list },
  { tab: 'week', label: 'Week', path: ICONS.week },
  { tab: 'scan', label: 'Scan', path: ICONS.scan },
  { tab: 'settings', label: 'Settings', path: ICONS.settings },
];

function buildTabBar(): HTMLElement {
  return h(
    'nav',
    { class: 'tabbar', 'aria-label': 'Main' },
    ...TABS.map(({ tab, label, path }) =>
      h('button', { 'data-tab': tab, onclick: () => go(tab) }, icon(path), h('span', {}, label)),
    ),
  );
}

function updateTabBar(): void {
  tabbar.querySelectorAll<HTMLButtonElement>('button').forEach((button) => {
    const isCurrent = button.dataset.tab === state.tab;
    if (isCurrent) button.setAttribute('aria-current', 'page');
    else button.removeAttribute('aria-current');
  });
}

/* ------------------------------------------------------------------ */
/*  Shell                                                             */
/* ------------------------------------------------------------------ */

const app = document.querySelector<HTMLDivElement>('#app');
if (!app) throw new Error('#app is missing from index.html');

const backdrop = h('div', { class: 'backdrop' });
const main = h('main', {});
const tabbar = buildTabBar();

app.append(backdrop, main, tabbar);

/* ------------------------------------------------------------------ */
/*  Rendering                                                         */
/* ------------------------------------------------------------------ */

let lastTab: Tab | null = null;

function render(): void {
  applyTheme();
  main.replaceChildren();

  if (!state.ready) {
    main.appendChild(h('div', { class: 'spinner', style: 'margin-top:40vh' }));
    return;
  }

  // Leaving Scan mid-flow discards the draft rather than silently keeping it.
  if (lastTab === 'scan' && state.tab !== 'scan') resetScan();
  lastTab = state.tab;

  switch (state.tab) {
    case 'home':
      renderHome(main);
      break;
    case 'timetables':
      renderTimetables(main);
      break;
    case 'week':
      renderWeek(main);
      break;
    case 'scan':
      renderScan(main);
      break;
    case 'settings':
      renderSettings(main);
      break;
  }

  updateTabBar();
  rearmAlerts();
}

subscribe(render);

/* ------------------------------------------------------------------ */
/*  Backdrop parallax                                                 */
/* ------------------------------------------------------------------ */

/**
 * The blurred blobs drift at a fraction of the scroll speed, which is what
 * sells them as being *behind* the cards rather than painted on them.
 * rAF-coalesced so a fling produces one write per frame, not one per event,
 * and skipped entirely when reduce-motion is on.
 */
let parallaxQueued = false;

window.addEventListener(
  'scroll',
  () => {
    if (parallaxQueued || state.settings.reduceMotion) return;
    parallaxQueued = true;
    requestAnimationFrame(() => {
      parallaxQueued = false;
      const offset = Math.min(window.scrollY * 0.18, 160);
      document.documentElement.style.setProperty('--parallax', `${offset.toFixed(1)}px`);
    });
  },
  { passive: true },
);

/* ------------------------------------------------------------------ */
/*  Alerts                                                            */
/* ------------------------------------------------------------------ */

/** Everything due in the next 24 hours, across the armed timetables. */
function upcomingWindow(): ReturnType<typeof occurrencesOn> {
  const enabled = enabledTimetables();
  const today = new Date();
  const tomorrow = new Date(today);
  tomorrow.setDate(tomorrow.getDate() + 1);

  return [
    ...occurrencesOn(enabled, today, state.settings.defaultLeadMinutes, state.mutes),
    ...occurrencesOn(enabled, tomorrow, state.settings.defaultLeadMinutes, state.mutes),
  ];
}

function rearmAlerts(): void {
  scheduler.reschedule(upcomingWindow());
}

/* ------------------------------------------------------------------ */
/*  Ticking and lifecycle                                             */
/* ------------------------------------------------------------------ */

// The hero countdown updates in place every second; the full screen re-renders
// once a minute so "next class" and the timeline stay correct without churn.
window.setInterval(tickCountdowns, 1000);
window.setInterval(() => {
  if (document.visibilityState === 'visible') render();
}, 60_000);

document.addEventListener('visibilitychange', () => {
  if (document.visibilityState !== 'visible') {
    touchLastSeen();
    return;
  }
  reportMissed();
  render();
});

/**
 * A browser cannot fire an alert while it is closed, so instead of pretending
 * nothing happened, anything that came due in the meantime is reported once.
 */
function reportMissed(): void {
  if (permissionState() !== 'granted') return;
  const missed = collectMissed(upcomingWindow());
  if (missed) toast(missedMessage(missed));
}

/* ------------------------------------------------------------------ */
/*  Boot                                                              */
/* ------------------------------------------------------------------ */

applyTheme();
render();

void init().then(() => {
  reportMissed();
});

// Keep the theme in step with the OS when set to "system".
window.matchMedia('(prefers-color-scheme: dark)').addEventListener('change', () => {
  if (state.settings.theme === 'system') render();
});
