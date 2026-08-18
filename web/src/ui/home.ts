/** Home: the Now/Next hero, free-period card, mute control and today's timeline. */

import { isMultiHour } from '../core/model.ts';
import {
  type FreeGap,
  type Occurrence,
  classMuteKey,
  countdownLabel,
  formatClock,
  freeGaps,
  friendlyDate,
  isDayMuted,
  liveAt,
  nextAfter,
  nextOccurrence,
  notifyAt,
  occurrencesOn,
  remainingAfter,
  durationLabel,
} from '../core/schedule.ts';
import { ICONS, h, icon } from './dom.ts';
import {
  emptyState,
  makeTiltable,
  palette,
  sectionTitle,
  stagger,
  switchControl,
  tag,
  toast,
  withAccent,
} from './shared.ts';
import { enabledTimetables, go, state, toggleClassMute, toggleDayMute } from './state.ts';
import { shareOccurrence, shareToday } from './share-ui.ts';

export function renderHome(root: HTMLElement): void {
  const enabled = enabledTimetables();
  const now = Date.now();
  const today = new Date();

  if (enabled.length === 0) {
    root.appendChild(
      emptyState(
        ICONS.bell,
        'No alerts armed',
        'Turn on the switch for a timetable and ClassBell will alert you before every class.',
        h('button', { class: 'btn', onclick: () => go('timetables') }, 'Open timetables'),
      ),
    );
    return;
  }

  const todays = occurrencesOn(enabled, today, state.settings.defaultLeadMinutes, state.mutes);
  const gaps = freeGaps(todays);
  const dayMuted = isDayMuted(state.mutes, today);

  const live = liveAt(todays, now);
  const next =
    nextAfter(todays, now) ??
    nextOccurrence(enabled, now, state.settings.defaultLeadMinutes, state.mutes);
  const remaining = remainingAfter(todays, now);
  const liveGap = gaps.find((g) => now >= g.start && now < g.end) ?? null;
  const nextGap = gaps.find((g) => g.start > now) ?? null;

  root.appendChild(h('p', { class: 'muted small', style: 'margin:4px 4px 12px' }, friendlyDate(today)));

  if (dayMuted) root.appendChild(mutedBanner());

  root.appendChild(heroCard(live, next, now, enabled.length > 1, dayMuted));

  // Drive the backdrop blob from the focused subject.
  const focus = live ?? next;
  if (focus) {
    document.documentElement.style.setProperty('--blob', palette(focus.block.course).accent);
  }

  if (!dayMuted && (liveGap || nextGap)) {
    root.appendChild(freeCard(liveGap, nextGap, now));
  }

  root.appendChild(muteRow(dayMuted, today));

  const shareDay = todays.length
    ? h(
        'button',
        { class: 'btn btn--text', onclick: () => shareToday(todays, today) },
        icon(ICONS.share, 16),
        'Share day',
      )
    : undefined;

  root.appendChild(
    sectionTitle(
      remaining.length === 0 ? 'Today' : 'Rest of today',
      h(
        'span',
        { class: 'row', style: 'gap:6px' },
        remaining.length
          ? h('span', { class: 'muted tiny' }, `${remaining.filter((o) => !o.muted).length} left`)
          : null,
        shareDay ?? null,
      ),
    ),
  );

  if (remaining.length === 0) {
    root.appendChild(
      h(
        'div',
        { class: 'card banner--info enter' },
        h('div', { class: 'row' },
          icon(todays.length ? ICONS.check : ICONS.coffee, 26),
          h('div', { class: 'col' },
            h('h3', {}, todays.length ? 'All done for today' : 'No classes today'),
            h('p', { class: 'small', style: 'opacity:.85' },
              todays.length ? 'Enjoy the rest of your day.' : 'The next one is on the card above.'),
          ),
        ),
      ),
    );
    return;
  }

  // Interleave classes with the gaps between them so the day reads continuously.
  type Item = { start: number; node: (index: number, last: boolean) => HTMLElement };
  const items: Item[] = [
    ...remaining.map((occurrence) => ({
      start: occurrence.start,
      node: (index: number, last: boolean) => classRow(occurrence, now, index, last, dayMuted, enabled.length > 1),
    })),
    ...gaps
      .filter((gap) => gap.end > now)
      .map((gap) => ({
        start: gap.start,
        node: (index: number, last: boolean) => gapRow(gap, now, index, last),
      })),
  ].sort((a, b) => a.start - b.start);

  items.forEach((item, index) => {
    root.appendChild(item.node(index, index === items.length - 1));
  });
}

/* ------------------------------------------------------------------ */

function heroCard(
  live: Occurrence | null,
  next: Occurrence | null,
  now: number,
  showName: boolean,
  dayMuted: boolean,
): HTMLElement {
  if (!live && !next) {
    return h(
      'div',
      { class: 'card card--hero enter' },
      h('h2', {}, 'Nothing coming up'),
      h('p', { class: 'muted small', style: 'margin-top:6px' },
        'No classes in the next 7 days on your armed timetables.'),
    );
  }

  const focus = (live ?? next)!;
  const colors = palette(focus.block.course);
  const isLive = live != null;
  const target = isLive ? focus.end : focus.start;

  const card = withAccent(
    h('div', { class: 'card card--hero card--accent card--glow enter' }),
    colors.accent,
  );
  const inner = makeTiltable(card);

  const detail = [focus.block.batch, focus.block.room].filter(Boolean).join(' · ');

  inner.appendChild(
    h(
      'div',
      { class: 'row', style: 'align-items:flex-start' },
      h('span', { class: 'eyebrow grow' },
        h('span', { class: 'dot' }),
        isLive ? 'HAPPENING NOW' : 'UP NEXT'),
      showName ? tag(focus.timetableName) : null,
      h(
        'button',
        {
          class: 'btn btn--text',
          'aria-label': `Share ${focus.block.course}`,
          onclick: () => shareOccurrence(focus),
        },
        icon(ICONS.share, 18),
      ),
    ),
  );

  inner.appendChild(h('h1', { style: 'margin:10px 0 8px' }, focus.block.course));
  inner.appendChild(
    h(
      'div',
      { class: 'row wrap', style: 'gap:8px' },
      h('span', { class: 'bold' }, `${formatClock(focus.start)} – ${formatClock(focus.end)}`),
      tag(
        isMultiHour(focus.block)
          ? `H${focus.block.startHour}–H${focus.block.endHour}`
          : `H${focus.block.startHour}`,
      ),
    ),
  );

  if (detail) {
    inner.appendChild(h('p', { class: 'small', style: 'margin-top:8px;opacity:.85' }, detail));
  }

  inner.appendChild(
    h(
      'div',
      { class: 'row', style: 'align-items:flex-end;gap:8px;margin-top:16px' },
      h('span', { class: 'small', style: 'opacity:.8;padding-bottom:5px' },
        isLive ? 'ends in' : 'starts in'),
      h('span', { class: 'countdown', 'data-countdown': String(target) }, countdownLabel(now, target)),
    ),
  );

  if (!isLive) {
    const sameDay = new Date(focus.start).toDateString() === new Date(now).toDateString();
    inner.appendChild(
      h('p', { class: 'tiny', style: 'margin-top:6px;opacity:.72' },
        dayMuted && sameDay
          ? 'Today is muted — no alert for this one'
          : `Alert at ${formatClock(notifyAt(focus))} (${focus.leadMinutes} min before)` +
            (sameDay ? '' : ` · ${friendlyDate(focus.date)}`)),
    );
  }

  return card;
}

function freeCard(liveGap: FreeGap | null, nextGap: FreeGap | null, now: number): HTMLElement {
  const inGap = liveGap != null;
  const gap = (liveGap ?? nextGap)!;
  const nextName = gap.nextOccurrence?.block.course;

  return h(
    'div',
    { class: 'card banner--free enter', style: 'margin-top:12px' },
    h(
      'div',
      { class: 'row' },
      icon(ICONS.coffee, 24),
      h(
        'div',
        { class: 'col grow' },
        h('h3', {},
          inGap
            ? nextName
              ? `You're free until ${nextName} at ${formatClock(gap.end)}`
              : `You're free until ${formatClock(gap.end)}`
            : `Next free period at ${formatClock(gap.start)}`),
        h('p', { class: 'small', style: 'opacity:.85' },
          inGap
            ? `${countdownLabel(now, gap.end)} of free time left · H${gap.startHour}` +
              (gap.endHour > gap.startHour ? `–H${gap.endHour}` : '')
            : `In ${countdownLabel(now, gap.start)} · ` +
              `${durationLabel(Math.round((gap.end - gap.start) / 60000))} free`),
      ),
    ),
  );
}

function mutedBanner(): HTMLElement {
  return h(
    'div',
    { class: 'card banner--warn enter', style: 'margin-bottom:12px' },
    h(
      'div',
      { class: 'row' },
      icon(ICONS.bellOff, 22),
      h('div', { class: 'col grow' },
        h('h3', {}, 'Today is muted'),
        h('p', { class: 'small', style: 'opacity:.85' },
          'No class alerts today. Your timetable is untouched.')),
      h('button', { class: 'btn btn--text', onclick: () => toggleDayMute(new Date(), false) }, 'Un-mute'),
    ),
  );
}

function muteRow(dayMuted: boolean, today: Date): HTMLElement {
  return h(
    'div',
    { class: 'card enter', style: 'margin-top:12px' },
    h(
      'div',
      { class: 'row' },
      icon(dayMuted ? ICONS.bellOff : ICONS.bell, 22),
      h('div', { class: 'col grow' },
        h('h3', {}, 'Mute today'),
        h('p', { class: 'muted small' },
          'Holiday or a day off — silence every alert without deleting anything')),
      switchControl(dayMuted, (value) => {
        toggleDayMute(today, value);
        toast(value ? 'Today muted' : 'Today un-muted');
      }, 'Mute today'),
    ),
  );
}

/* ------------------------------------------------------------------ */

function classRow(
  occurrence: Occurrence,
  now: number,
  index: number,
  isLast: boolean,
  dayMuted: boolean,
  showName: boolean,
): HTMLElement {
  const colors = palette(occurrence.block.course);
  const isLive = !occurrence.muted && now >= occurrence.start && now < occurrence.end;
  const key = classMuteKey(occurrence.date, occurrence.timetableId, occurrence.block.day, occurrence.block.startHour);

  const card = withAccent(
    h('div', {
      class: `card timeline-card card--accent ${occurrence.muted ? '' : 'card--glow'} ${isLive ? 'card--raised' : ''} pressable`,
    }),
    occurrence.muted ? 'var(--outline)' : colors.accent,
  );

  const detail = [
    occurrence.block.batch,
    occurrence.block.room,
    showName ? occurrence.timetableName : '',
  ].filter(Boolean).join(' · ');

  card.appendChild(
    h(
      'div',
      { class: 'row', style: 'align-items:flex-start' },
      h(
        'div',
        { class: 'col grow' },
        h('h3', { class: occurrence.muted ? 'struck' : '' }, occurrence.block.course),
        detail ? h('p', { class: 'muted small' }, detail) : null,
        occurrence.muted && !dayMuted
          ? h('div', { style: 'margin-top:6px' }, tag('Cancelled today', 'chip--warn'))
          : null,
      ),
      h(
        'button',
        {
          class: 'btn btn--text',
          'aria-label': `Share ${occurrence.block.course}`,
          onclick: () => shareOccurrence(occurrence),
        },
        icon(ICONS.share, 18),
      ),
      h(
        'button',
        {
          class: 'btn btn--text',
          disabled: dayMuted,
          'aria-label': occurrence.muted ? 'Restore this class' : 'Cancel this class today',
          onclick: () => {
            toggleClassMute(key, !occurrence.muted);
            toast(occurrence.muted ? 'Class restored' : 'Cancelled for today');
          },
        },
        icon(occurrence.muted ? ICONS.bell : ICONS.bellOff, 18),
      ),
    ),
  );

  return stagger(
    h(
      'div',
      { class: 'timeline-row' },
      h('div', { class: 'timeline-time col' },
        h('span', { class: 'small bold' }, formatClock(occurrence.start)),
        h('span', { class: 'muted tiny' }, formatClock(occurrence.end))),
      railFor(isLive, occurrence.muted, index === 0, isLast, occurrence.muted ? 'var(--outline)' : colors.accent),
      card,
    ),
    index,
  );
}

function gapRow(gap: FreeGap, now: number, index: number, isLast: boolean): HTMLElement {
  const isNow = now >= gap.start && now < gap.end;
  const minutes = Math.round((gap.end - gap.start) / 60000);

  return stagger(
    h(
      'div',
      { class: 'timeline-row' },
      h('div', { class: 'timeline-time col' },
        h('span', { class: 'muted small' }, formatClock(gap.start))),
      railFor(false, true, index === 0, isLast, 'var(--outline)'),
      h(
        'div',
        { class: 'card timeline-card free-card' },
        h('div', { class: 'row' },
          icon(ICONS.coffee, 18),
          h('div', { class: 'col grow' },
            h('h3', { class: 'muted' }, isNow ? 'Free period — right now' : 'Free period'),
            h('p', { class: 'muted tiny' },
              `H${gap.startHour}${gap.endHour > gap.startHour ? `–H${gap.endHour}` : ''} · ` +
              `${durationLabel(minutes)} · until ${formatClock(gap.end)}`))),
      ),
    ),
    index,
  );
}

function railFor(
  isLive: boolean,
  muted: boolean,
  isFirst: boolean,
  isLast: boolean,
  accent: string,
): HTMLElement {
  const node = h('span', {
    class: `node ${isLive ? 'node--live' : ''} ${muted ? 'node--muted' : ''}`,
  });
  node.style.setProperty('--accent', accent);
  return h(
    'div',
    { class: 'timeline-rail' },
    h('span', { class: `stem ${isFirst ? 'stem--hidden' : ''}`, style: 'flex:0 0 14px' }),
    node,
    h('span', { class: `stem ${isLast ? 'stem--hidden' : ''}` }),
  );
}

/** Ticks the hero countdown in place, without re-rendering the screen. */
export function tickCountdowns(): void {
  const now = Date.now();
  document.querySelectorAll<HTMLElement>('[data-countdown]').forEach((element) => {
    const target = Number(element.dataset.countdown);
    if (Number.isFinite(target)) element.textContent = countdownLabel(now, target);
  });
}
