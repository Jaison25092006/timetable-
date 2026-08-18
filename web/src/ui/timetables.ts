/** Timetable list and the per-timetable editor. */

import { subjectPalette, timetableAccent } from '../core/colors.ts';
import {
  DEFAULT_STARTS,
  HOURS,
  LEAD_CHOICES,
  MAX_LEAD_MINUTES,
  MIN_LEAD_MINUTES,
  WEEKDAYS,
  type ClassSlot,
  type ClassType,
  type Day,
  type Timetable,
  dayShort,
  emptyTimetable,
  hashString,
  newId,
  parseTime,
} from '../core/model.ts';
import { toCode } from '../core/share.ts';
import { ICONS, h, icon } from './dom.ts';
import {
  backButton,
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
import { go, isDark, removeTimetable, state, upsertTimetable } from './state.ts';
import { openShareSheet } from './share-ui.ts';

export function renderTimetables(root: HTMLElement): void {
  if (state.editingId) {
    const timetable = state.timetables.find((t) => t.id === state.editingId);
    if (timetable) {
      renderEditor(root, timetable);
      return;
    }
    state.editingId = null;
  }

  root.appendChild(
    h(
      'div',
      { class: 'row', style: 'margin-bottom:8px' },
      h('h1', { class: 'grow' }, 'Timetables'),
      h('button', { class: 'btn btn--ghost', onclick: () => go('scan') },
        icon(ICONS.scan, 18), 'Scan'),
      h('button', { class: 'btn', onclick: () => createTimetable() }, icon(ICONS.add, 18), 'New'),
    ),
  );

  if (state.timetables.length === 0) {
    root.appendChild(
      emptyState(
        ICONS.list,
        'No timetables yet',
        'Photograph your printed timetable and ClassBell will read it, or build one hour by hour.',
        h('button', { class: 'btn', onclick: () => go('scan') }, 'Scan a timetable'),
      ),
    );
    return;
  }

  state.timetables.forEach((timetable, index) => {
    root.appendChild(timetableCard(timetable, index));
  });
}

function timetableCard(timetable: Timetable, index: number): HTMLElement {
  const accent = timetableAccent(timetable.colorSeed, isDark());

  const card = withAccent(
    h('div', { class: 'card card--raised card--accent pressable', style: 'margin-bottom:12px' }),
    accent,
  );

  card.appendChild(
    h(
      'div',
      { class: 'row', style: 'align-items:flex-start' },
      h(
        'div',
        { class: 'col grow', onclick: () => { state.editingId = timetable.id; go('timetables'); } },
        h('h2', { style: 'cursor:pointer' }, timetable.name),
        h('div', { class: 'row wrap', style: 'gap:6px;margin-top:6px' },
          tag(`${timetable.slots.length} ${timetable.slots.length === 1 ? 'class' : 'classes'}`),
          timetable.ownerLabel ? tag(timetable.ownerLabel) : null),
        h('p', { class: 'small', style: `margin-top:10px;color:${timetable.alarmsEnabled ? accent : 'var(--on-surface-variant)'}` },
          timetable.alarmsEnabled ? 'Alerts on' : 'Alerts off'),
      ),
      switchControl(timetable.alarmsEnabled, async (value) => {
        await upsertTimetable({ ...timetable, alarmsEnabled: value });
        toast(value ? `Alerts on for ${timetable.name}` : `Alerts off for ${timetable.name}`);
      }, `Alerts for ${timetable.name}`),
    ),
  );

  card.appendChild(
    h(
      'div',
      { class: 'row wrap', style: 'gap:6px;margin-top:12px' },
      h('button', { class: 'btn btn--text', onclick: () => { state.editingId = timetable.id; go('timetables'); } },
        icon(ICONS.edit, 18), 'Edit'),
      h('button', { class: 'btn btn--text', onclick: () => openShareSheet(timetable.name, toCode(timetable), accent) },
        icon(ICONS.share, 18), 'Share'),
      h('button', { class: 'btn btn--text', onclick: () => duplicate(timetable) },
        icon(ICONS.copy, 18), 'Duplicate'),
      h('button', { class: 'btn btn--text', onclick: () => confirmDelete(timetable) },
        icon(ICONS.trash, 18), 'Delete'),
    ),
  );

  return stagger(card, index);
}

function createTimetable(): void {
  const nameInput = h('input', { type: 'text', placeholder: 'e.g. Semester 5' });
  const ownerInput = h('input', { type: 'text', placeholder: "e.g. Me, or a friend's name" });

  openDialog(
    'New timetable',
    h('div', { class: 'stack' },
      h('label', { class: 'field' }, h('span', {}, 'Name'), nameInput),
      h('label', { class: 'field' }, h('span', {}, 'Whose timetable? (optional)'), ownerInput)),
    [
      { label: 'Cancel', onClick: () => undefined },
      {
        label: 'Create',
        primary: true,
        onClick: () => {
          const name = nameInput.value.trim();
          if (!name) return false;
          const created: Timetable = {
            ...emptyTimetable(name),
            ownerLabel: ownerInput.value.trim(),
            colorSeed: hashString(name),
          };
          void upsertTimetable(created).then(() => {
            state.editingId = created.id;
            go('timetables');
          });
          return undefined;
        },
      },
    ],
  );
}

function duplicate(timetable: Timetable): void {
  void upsertTimetable({
    ...timetable,
    id: newId(),
    name: `${timetable.name} copy`,
    alarmsEnabled: false,
    createdAt: Date.now(),
  }).then(() => toast('Duplicated (alerts off)'));
}

function confirmDelete(timetable: Timetable): void {
  openDialog(
    `Delete "${timetable.name}"?`,
    h('p', { class: 'muted' },
      `Its ${timetable.slots.length} classes and any alerts will be removed. This cannot be undone.`),
    [
      { label: 'Cancel', onClick: () => undefined },
      {
        label: 'Delete',
        danger: true,
        onClick: () => {
          void removeTimetable(timetable.id).then(() => toast(`Deleted ${timetable.name}`));
          return undefined;
        },
      },
    ],
  );
}

/* ------------------------------------------------------------------ */
/*  Editor                                                            */
/* ------------------------------------------------------------------ */

let editorDay: Day = 'MON';
let showSaturday = false;

function renderEditor(root: HTMLElement, timetable: Timetable): void {
  const days: Day[] = showSaturday ? [...WEEKDAYS, 'SAT'] : [...WEEKDAYS];
  if (!days.includes(editorDay)) editorDay = 'MON';

  const globalLead = state.settings.defaultLeadMinutes;
  const lead = timetable.leadMinutesOverride ?? globalLead;

  root.appendChild(
    h(
      'div',
      { class: 'row', style: 'margin-bottom:10px' },
      backButton(() => { state.editingId = null; go('timetables'); }),
      h('div', { class: 'col grow' },
        h('h1', { style: 'margin:0' }, timetable.name),
        h('p', { class: 'muted small' }, `${timetable.slots.length} classes`)),
    ),
  );

  // Alerts + lead time
  root.appendChild(
    h(
      'div',
      { class: 'card enter' },
      h('div', { class: 'row' },
        h('div', { class: 'col grow' },
          h('h3', {}, timetable.alarmsEnabled ? 'Alerts on' : 'Alerts off'),
          h('p', { class: 'muted small' },
            timetable.alarmsEnabled
              ? `Notifying ${lead} min before each block`
              : 'Edits here will not fire any alerts')),
        switchControl(timetable.alarmsEnabled, (value) => {
          void upsertTimetable({ ...timetable, alarmsEnabled: value });
        }, 'Alerts')),
      h('div', { class: 'row', style: 'margin-top:12px' },
        icon(ICONS.clock, 16),
        h('span', { class: 'muted small grow' },
          `Lead time: ${lead} min` +
          (timetable.leadMinutesOverride == null ? ' (global default)' : ' (this timetable)')),
        h('button', { class: 'btn btn--text', onclick: () => editLead(timetable, globalLead) }, 'Change')),
      h('div', { class: 'row', style: 'margin-top:6px' },
        icon(ICONS.clock, 16),
        h('span', { class: 'muted small grow' }, 'Period start times'),
        h('button', { class: 'btn btn--text', onclick: () => editPeriods(timetable) }, 'Edit')),
    ),
  );

  // Day tabs
  root.appendChild(
    h(
      'div',
      { class: 'row wrap', style: 'gap:6px;margin-top:14px' },
      ...days.map((day) => {
        const count = timetable.slots.filter((s) => s.day === day).length;
        return chip(count ? `${dayShort(day)} ${count}` : dayShort(day), day === editorDay, () => {
          editorDay = day;
          go('timetables');
        });
      }),
      chip(showSaturday ? 'Hide Sat' : 'Show Sat', false, () => {
        showSaturday = !showSaturday;
        go('timetables');
      }),
    ),
  );

  root.appendChild(sectionTitle(`${dayShort(editorDay)} — tap an hour to edit`));

  const daySlots = timetable.slots.filter((s) => s.day === editorDay);

  HOURS.forEach((hour, index) => {
    const slot = daySlots.find((s) => s.hour === hour);
    const previous = daySlots.find((s) => s.hour === hour - 1);
    const isContinuation =
      slot != null &&
      previous != null &&
      previous.course.trim().toLowerCase() === slot.course.trim().toLowerCase();

    const colors = slot ? paletteFor(slot.course) : null;
    const card = h('div', {
      class: `card pressable ${slot ? 'card--accent' : ''}`,
      style: 'margin-bottom:8px;padding:12px 14px',
      onclick: () => editSlot(timetable, editorDay, hour, slot),
    });
    if (colors) card.style.setProperty('--accent', colors);

    card.appendChild(
      h(
        'div',
        { class: 'row' },
        h('div', { class: 'col', style: 'width:56px;flex:none' },
          h('span', { class: 'bold small' }, `H${hour}`),
          h('span', { class: 'muted tiny' }, timetable.periodStarts[hour] ?? DEFAULT_STARTS[hour] ?? '--:--')),
        h('div', { class: 'col grow' },
          slot
            ? h('span', {}, slot.course)
            : h('span', { class: 'muted small' }, 'Free — tap to add'),
          slot && [slot.batch, slot.room].filter(Boolean).length
            ? h('span', { class: 'muted tiny' }, [slot.batch, slot.room].filter(Boolean).join(' · '))
            : null,
          isContinuation ? h('div', { style: 'margin-top:5px' }, tag('2nd hour of block · no alert')) : null),
        slot
          ? h('button', {
              class: 'btn btn--text',
              'aria-label': `Delete H${hour}`,
              onclick: (event: MouseEvent) => {
                event.stopPropagation();
                void upsertTimetable({
                  ...timetable,
                  slots: timetable.slots.filter((s) => !(s.day === editorDay && s.hour === hour)),
                }).then(() => toast(`Removed H${hour}`));
              },
            }, icon(ICONS.trash, 18))
          : icon(ICONS.add, 18),
      ),
    );

    root.appendChild(stagger(card, index));
  });
}

const paletteFor = (course: string): string => subjectPalette(course, isDark()).accent;

function editSlot(timetable: Timetable, day: Day, hour: number, existing?: ClassSlot): void {
  const courseInput = h('input', { type: 'text', value: existing?.course ?? '', placeholder: 'e.g. 23CS2013 Database Management Systems' });
  const batchInput = h('input', { type: 'text', value: existing?.batch ?? '', placeholder: 'e.g. Batch 4 CTC II' });
  const roomInput = h('input', { type: 'text', value: existing?.room ?? '', placeholder: 'e.g. Lab 12' });

  let type: ClassType = existing?.type ?? 'AUTO';
  const typeRow = h('div', { class: 'row wrap', style: 'gap:6px' });
  const renderTypes = () => {
    typeRow.replaceChildren();
    (['AUTO', 'LECTURE', 'LAB'] as ClassType[]).forEach((candidate) => {
      typeRow.appendChild(
        chip(candidate === 'AUTO' ? 'Auto-detect' : candidate === 'LAB' ? 'Lab' : 'Lecture',
          candidate === type,
          () => { type = candidate; renderTypes(); }),
      );
    });
  };
  renderTypes();

  const save = (alsoNextHour: boolean) => {
    const course = courseInput.value.trim();
    if (!course) return false;

    const slot: ClassSlot = {
      day,
      hour,
      course,
      batch: batchInput.value.trim(),
      room: roomInput.value.trim(),
      type,
    };
    const others = timetable.slots.filter((s) => !(s.day === day && s.hour === hour));
    const slots = [...others, slot];

    if (alsoNextHour && hour + 1 <= 11) {
      const taken = slots.some((s) => s.day === day && s.hour === hour + 1);
      if (taken) toast(`H${hour + 1} already has a class`);
      else slots.push({ ...slot, hour: hour + 1 });
    }

    void upsertTimetable({ ...timetable, slots });
    return undefined;
  };

  openDialog(
    existing ? `Edit ${dayShort(day)} H${hour}` : `Add ${dayShort(day)} H${hour}`,
    h('div', { class: 'stack' },
      h('label', { class: 'field' }, h('span', {}, 'Course'), courseInput),
      h('label', { class: 'field' }, h('span', {}, 'Batch (optional)'), batchInput),
      h('label', { class: 'field' }, h('span', {}, 'Room (optional)'), roomInput),
      h('div', {}, h('span', { class: 'muted tiny' }, 'Alert profile'), typeRow)),
    [
      { label: 'Cancel', onClick: () => undefined },
      { label: `Save + copy to H${hour + 1}`, onClick: () => save(true) },
      { label: 'Save', primary: true, onClick: () => save(false) },
    ],
  );
}

function editLead(timetable: Timetable, globalLead: number): void {
  let value: number | null = timetable.leadMinutesOverride;
  const custom = h('input', {
    type: 'number',
    min: String(MIN_LEAD_MINUTES),
    max: String(MAX_LEAD_MINUTES),
    value: value != null && !LEAD_CHOICES.includes(value) ? String(value) : '',
    placeholder: 'Custom minutes',
  });

  const row = h('div', { class: 'row wrap', style: 'gap:6px' });
  const render = () => {
    row.replaceChildren();
    row.appendChild(chip(`Default (${globalLead} min)`, value == null, () => { value = null; custom.value = ''; render(); }));
    LEAD_CHOICES.forEach((minutes) => {
      row.appendChild(chip(`${minutes} min`, value === minutes, () => { value = minutes; custom.value = ''; render(); }));
    });
  };
  render();

  custom.addEventListener('input', () => {
    const parsed = Number(custom.value);
    if (Number.isFinite(parsed) && custom.value !== '') value = parsed;
    render();
  });

  openDialog(
    'Lead time for this timetable',
    h('div', { class: 'stack' },
      h('p', { class: 'muted small' }, 'How many minutes before each class this timetable alerts you.'),
      row,
      h('label', { class: 'field' }, h('span', {}, 'Or a custom number of minutes'), custom)),
    [
      { label: 'Cancel', onClick: () => undefined },
      {
        label: 'Save',
        primary: true,
        onClick: () => {
          if (value != null && (value < MIN_LEAD_MINUTES || value > MAX_LEAD_MINUTES)) return false;
          void upsertTimetable({ ...timetable, leadMinutesOverride: value });
          return undefined;
        },
      },
    ],
  );
}

function editPeriods(timetable: Timetable): void {
  const inputs = new Map<number, HTMLInputElement>();
  const body = h('div', { class: 'stack' },
    h('p', { class: 'muted small' },
      'These are rarely printed on a timetable, so they default to the usual values.'));

  HOURS.forEach((hour) => {
    const input = h('input', {
      type: 'text',
      value: timetable.periodStarts[hour] ?? DEFAULT_STARTS[hour] ?? '',
      placeholder: 'HH:mm',
    });
    inputs.set(hour, input);
    body.appendChild(
      h('label', { class: 'field row', style: 'gap:10px;align-items:center' },
        h('span', { style: 'width:38px;margin:0' }, `H${hour}`),
        input),
    );
  });

  openDialog('Period start times', body, [
    { label: 'Cancel', onClick: () => undefined },
    {
      label: 'Save',
      primary: true,
      onClick: () => {
        const starts: Record<number, string> = {};
        for (const [hour, input] of inputs) {
          const text = input.value.trim();
          if (parseTime(text) == null) {
            toast(`H${hour} is not a valid HH:mm time`);
            return false;
          }
          starts[hour] = text;
        }
        void upsertTimetable({ ...timetable, periodStarts: starts });
        return undefined;
      },
    },
  ]);
}
