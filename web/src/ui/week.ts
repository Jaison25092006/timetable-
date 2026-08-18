/** Week: a colour-coded grid, horizontally scrollable so columns stay readable. */

import { subjectPalette } from '../core/colors.ts';
import {
  DEFAULT_STARTS,
  HOURS,
  WEEKDAYS,
  type ClassBlock,
  type Day,
  type Timetable,
  collapseToBlocks,
  dayOf,
  dayShort,
} from '../core/model.ts';
import { ICONS, h } from './dom.ts';
import { chip, emptyState, stagger, withAccent } from './shared.ts';
import { go, isDark, state } from './state.ts';
import { openShareSheet } from './share-ui.ts';

export function renderWeek(root: HTMLElement): void {
  if (state.timetables.length === 0) {
    root.appendChild(
      emptyState(
        ICONS.week,
        'Nothing to show yet',
        'Create a timetable and its week appears here, colour-coded by subject.',
        h('button', { class: 'btn', onclick: () => go('timetables') }, 'Create one'),
      ),
    );
    return;
  }

  const active =
    state.timetables.find((t) => t.id === state.weekId) ??
    state.timetables.find((t) => t.alarmsEnabled) ??
    state.timetables[0]!;

  root.appendChild(h('h1', {}, active.name));

  if (state.timetables.length > 1) {
    root.appendChild(
      h(
        'div',
        { class: 'row wrap', style: 'gap:6px;margin:10px 0 4px' },
        ...state.timetables.map((timetable) =>
          chip(timetable.name, timetable.id === active.id, () => {
            state.weekId = timetable.id;
            go('week');
          }),
        ),
      ),
    );
  }

  const blocks = collapseToBlocks(active.slots);
  const byDay = new Map<Day, ClassBlock[]>();
  for (const block of blocks) {
    const list = byDay.get(block.day);
    if (list) list.push(block);
    else byDay.set(block.day, [block]);
  }

  const showSaturday = (byDay.get('SAT')?.length ?? 0) > 0;
  const days: Day[] = showSaturday ? [...WEEKDAYS, 'SAT'] : [...WEEKDAYS];
  const today = dayOf(new Date());

  const grid = h('div', {
    class: 'week-grid',
    style: `grid-template-columns: 52px repeat(${days.length}, 148px)`,
  });

  // Header row
  grid.appendChild(h('div', {}));
  for (const day of days) {
    grid.appendChild(
      h('div', { class: `week-head ${day === today ? 'week-head--today' : ''}` }, dayShort(day)),
    );
  }

  // Hour rows
  for (const hour of HOURS) {
    grid.appendChild(
      h('div', { class: 'week-gutter col' },
        h('span', { class: 'bold' }, active.periodStarts[hour] ?? DEFAULT_STARTS[hour] ?? '--:--'),
        h('span', {}, `H${hour}`)),
    );

    for (const day of days) {
      const block = (byDay.get(day) ?? []).find(
        (b) => hour >= b.startHour && hour <= b.endHour,
      );
      grid.appendChild(cell(block, hour, active));
    }
  }

  root.appendChild(stagger(h('div', { class: 'week-scroll' }, grid), 0));
}

function cell(block: ClassBlock | undefined, hour: number, timetable: Timetable): HTMLElement {
  if (!block) return h('div', { class: 'week-cell week-cell--empty' });

  const colors = subjectPalette(block.course, isDark());
  const isContinuation = hour > block.startHour;

  const node = withAccent(
    h('button', {
      class: `week-cell ${isContinuation ? 'week-cell--cont' : ''}`,
      style: `background:${colors.container};color:${colors.onContainer}`,
      onclick: () => shareBlock(block, timetable),
      'aria-label': `Share ${block.course}`,
    }),
    colors.accent,
  );

  if (isContinuation) {
    node.appendChild(h('span', { class: 'tiny', style: 'opacity:.75' }, '↑ continues'));
    return node;
  }

  node.appendChild(h('div', { class: 'bold' }, block.course));
  const detail = [block.batch, block.room].filter(Boolean).join(' · ');
  if (detail) node.appendChild(h('div', { class: 'tiny', style: 'opacity:.8' }, detail));
  return node;
}

function shareBlock(block: ClassBlock, timetable: Timetable): void {
  const start = timetable.periodStarts[block.startHour] ?? DEFAULT_STARTS[block.startHour] ?? '--:--';
  const lines = [`Hour ${block.startHour} · ${block.course}`];
  const detail = [block.batch, block.room].filter(Boolean).join(' · ');
  if (detail) lines.push(detail);
  lines.push(`Starts ${start}`);

  openShareSheet(block.course, lines.join('\n'), subjectPalette(block.course, isDark()).accent);
}
