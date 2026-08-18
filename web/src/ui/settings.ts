/** Settings: alerts, appearance, mutes, import, and an honest note about limits. */

import { LEAD_CHOICES, MAX_LEAD_MINUTES, MIN_LEAD_MINUTES } from '../core/model.ts';
import { parseShared } from '../core/share.ts';
import { friendlyDate } from '../core/schedule.ts';
import {
  permissionState,
  requestPermission,
  sendTestNotification,
} from '../core/notify.ts';
import { ICONS, h, icon } from './dom.ts';
import { chip, openDialog, sectionTitle, stagger, switchControl, tag, toast } from './shared.ts';
import {
  go,
  scheduler,
  setMutes,
  state,
  updateSettings,
  upsertTimetable,
} from './state.ts';

export function renderSettings(root: HTMLElement): void {
  root.appendChild(h('h1', {}, 'Settings'));

  /* ---------------- notifications ---------------- */

  root.appendChild(sectionTitle('Alerts'));
  root.appendChild(notificationCard());
  root.appendChild(leadCard());

  /* ---------------- appearance ---------------- */

  root.appendChild(sectionTitle('Appearance'));
  root.appendChild(appearanceCard());

  /* ---------------- mutes ---------------- */

  root.appendChild(sectionTitle('Muted days'));
  root.appendChild(mutesCard());

  /* ---------------- import ---------------- */

  root.appendChild(sectionTitle('Import a timetable'));
  root.appendChild(importCard());

  /* ---------------- about ---------------- */

  root.appendChild(sectionTitle('About'));
  root.appendChild(
    stagger(
      h(
        'div',
        { class: 'card' },
        h('p', { class: 'muted small' },
          'ClassBell works entirely in your browser. No account, no server, no analytics — ' +
          'your timetables are stored on this device and never leave it unless you share them.'),
      ),
      6,
    ),
  );
}

/* ------------------------------------------------------------------ */

function notificationCard(): HTMLElement {
  const permission = permissionState();
  const armed = scheduler.armedCount;

  const card = h('div', { class: 'card' });

  card.appendChild(
    h('div', { class: 'row' },
      icon(ICONS.bell, 22),
      h('div', { class: 'col grow' },
        h('h3', {}, 'Browser notifications'),
        h('p', { class: 'muted small' },
          permission === 'granted'
            ? `Allowed · ${armed} alert${armed === 1 ? '' : 's'} armed for the next 24h`
            : permission === 'denied'
              ? 'Blocked — allow notifications for this site in your browser settings'
              : permission === 'unsupported'
                ? 'This browser does not support notifications'
                : 'Not yet allowed')),
      permission === 'default'
        ? h('button', {
            class: 'btn',
            onclick: async () => {
              await requestPermission();
              toast(permissionState() === 'granted' ? 'Notifications allowed' : 'Not allowed');
              go('settings');
            },
          }, 'Allow')
        : switchControl(state.settings.notificationsEnabled, (value) => {
            updateSettings({ notificationsEnabled: value });
            toast(value ? 'Alerts on' : 'Alerts paused');
          }, 'Enable alerts')),
  );

  // The constraint is stated plainly rather than discovered by the user at 8:43am.
  card.appendChild(
    h('div', { class: 'banner banner--info', style: 'margin-top:12px' },
      h('p', { class: 'small' },
        'A web page cannot wake itself up. Alerts fire on time while ClassBell is open ' +
        '(including as an installed app in the background), and anything missed while it was ' +
        'closed is reported when you come back. For alarms that always fire, use the Android app.')),
  );

  if (permission === 'granted') {
    card.appendChild(
      h('div', { style: 'margin-top:12px' },
        h('button', {
          class: 'btn btn--ghost',
          onclick: () => { sendTestNotification(); toast('Test notification sent'); },
        }, 'Send a test notification')),
    );
  }

  return stagger(card, 0);
}

function leadCard(): HTMLElement {
  const current = state.settings.defaultLeadMinutes;
  const row = h('div', { class: 'row wrap', style: 'gap:6px;margin-top:12px' });

  for (const minutes of LEAD_CHOICES) {
    row.appendChild(chip(`${minutes} min`, current === minutes, () => {
      updateSettings({ defaultLeadMinutes: minutes });
      toast(`Default lead time is now ${minutes} min`);
    }));
  }
  row.appendChild(
    chip(LEAD_CHOICES.includes(current) ? 'Custom…' : `${current} min`,
      !LEAD_CHOICES.includes(current),
      () => customLead(current)),
  );

  return stagger(
    h('div', { class: 'card' },
      h('div', { class: 'row' },
        icon(ICONS.clock, 22),
        h('div', { class: 'col grow' },
          h('h3', {}, 'Default lead time'),
          h('p', { class: 'muted small' },
            'How long before a class the alert fires. Any timetable can override this.'))),
      row),
    1,
  );
}

function customLead(current: number): void {
  const input = h('input', {
    type: 'number',
    value: String(current),
    min: String(MIN_LEAD_MINUTES),
    max: String(MAX_LEAD_MINUTES),
  });
  openDialog(
    'Custom lead time',
    h('div', { class: 'stack' },
      h('p', { class: 'muted small' },
        `Minutes before the class starts (${MIN_LEAD_MINUTES}–${MAX_LEAD_MINUTES}).`),
      input),
    [
      { label: 'Cancel', onClick: () => undefined },
      {
        label: 'Save',
        primary: true,
        onClick: () => {
          const value = Number(input.value);
          if (!Number.isFinite(value) || value < MIN_LEAD_MINUTES || value > MAX_LEAD_MINUTES) {
            return false;
          }
          updateSettings({ defaultLeadMinutes: value });
          return undefined;
        },
      },
    ],
  );
}

function appearanceCard(): HTMLElement {
  const themeRow = h('div', { class: 'row wrap', style: 'gap:6px;margin-top:10px' },
    ...(['system', 'light', 'dark'] as const).map((theme) =>
      chip(theme[0]!.toUpperCase() + theme.slice(1), state.settings.theme === theme, () => {
        updateSettings({ theme });
      })),
  );

  return stagger(
    h('div', { class: 'card' },
      h('div', { class: 'row' },
        h('div', { class: 'col grow' },
          h('h3', {}, 'Reduce motion'),
          h('p', { class: 'muted small' },
            'Turns off card tilt, parallax, entrance animations and the background blur. ' +
            'Nothing moves or disappears — it just stops animating.')),
        switchControl(state.settings.reduceMotion, (value) => {
          updateSettings({ reduceMotion: value });
        }, 'Reduce motion')),
      h('div', { style: 'margin-top:14px' },
        h('h3', {}, 'Theme'),
        themeRow)),
    2,
  );
}

function mutesCard(): HTMLElement {
  const days = [...state.mutes.days].sort();
  const card = h('div', { class: 'card' });

  if (days.length === 0 && state.mutes.classes.size === 0) {
    card.appendChild(
      h('div', { class: 'row' },
        icon(ICONS.bellOff, 20),
        h('p', { class: 'muted small' },
          'Nothing is muted. Use "Mute today" on Home for a holiday, or the bell on a single ' +
          'class to cancel just that one.')),
    );
    return stagger(card, 3);
  }

  if (days.length) {
    card.appendChild(h('h3', {}, 'Whole days muted'));
    for (const iso of days) {
      const parts = iso.split('-').map(Number);
      const date = new Date(parts[0]!, (parts[1] ?? 1) - 1, parts[2] ?? 1);
      card.appendChild(
        h('div', { class: 'row', style: 'margin-top:8px' },
          h('span', { class: 'grow' }, friendlyDate(date)),
          h('button', {
            class: 'btn btn--text',
            onclick: () => {
              const next = new Set(state.mutes.days);
              next.delete(iso);
              setMutes({ days: next, classes: state.mutes.classes });
              toast('Un-muted');
            },
          }, 'Un-mute')),
      );
    }
  }

  if (state.mutes.classes.size) {
    card.appendChild(
      h('p', { class: 'muted small', style: 'margin-top:12px' },
        `${state.mutes.classes.size} individual ` +
        `${state.mutes.classes.size === 1 ? 'class' : 'classes'} cancelled — restore them from ` +
        'the Today list on Home.'),
    );
  }

  return stagger(card, 3);
}

function importCard(): HTMLElement {
  return stagger(
    h('div', { class: 'card' },
      h('p', { class: 'muted small' },
        'Paste a ClassBell code from the Android app or a friend. Imported timetables arrive ' +
        'with alerts off.'),
      h('div', { class: 'row wrap', style: 'gap:8px;margin-top:12px' },
        h('button', { class: 'btn', onclick: () => importDialog() }, 'Paste code'),
        h('button', { class: 'btn btn--ghost', onclick: () => importFile() },
          icon(ICONS.download, 18), 'Open .json'))),
    4,
  );
}

function importDialog(prefill = ''): void {
  const area = h('textarea', { rows: '6', placeholder: 'CBELL1:…' });
  area.value = prefill;

  openDialog(
    'Import timetable',
    h('div', { class: 'stack' },
      h('p', { class: 'muted small' }, 'Paste the code (it starts with CBELL1:) or the whole JSON.'),
      area),
    [
      { label: 'Cancel', onClick: () => undefined },
      {
        label: 'Import',
        primary: true,
        onClick: () => {
          const result = parseShared(area.value);
          if (!result.ok) {
            toast(result.message);
            return false;
          }
          void upsertTimetable(result.timetable).then(() => {
            toast(`Imported "${result.timetable.name}" — ${result.timetable.slots.length} classes`);
            state.editingId = result.timetable.id;
            go('timetables');
          });
          return undefined;
        },
      },
    ],
  );
}

function importFile(): void {
  const input = h('input', { type: 'file' });
  input.accept = 'application/json,.json,text/plain';
  input.addEventListener('change', async () => {
    const file = input.files?.[0];
    if (!file) return;
    importDialog(await file.text());
  });
  input.click();
}

export { tag };
