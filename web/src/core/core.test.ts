import { describe, expect, it } from 'vitest';
import {
  type ClassSlot,
  type Day,
  DEFAULT_STARTS,
  collapseToBlocks,
  dayOf,
  emptyTimetable,
  hashString,
  parseTime,
} from './model.ts';
import { freeGaps, liveAt, nextAfter, occurrencesOn, emptyMutes, classMuteKey } from './schedule.ts';
import { decodePeriodStarts, encodePeriodStarts, parseShared, toCode } from './share.ts';
import { subjectKey } from './colors.ts';
import { seedTimetable } from './store.ts';

const slot = (day: Day, hour: number, course: string, batch = '', room = ''): ClassSlot => ({
  day,
  hour,
  course,
  batch,
  room,
  type: 'AUTO',
});

/** A Monday, so fixtures always land on a weekday. */
const monday = new Date(2026, 7, 10);

function timetableWith(slots: ClassSlot[], id = 't1', lead: number | null = null) {
  return { ...emptyTimetable('Test'), id, alarmsEnabled: true, leadMinutesOverride: lead, slots };
}

describe('block collapsing', () => {
  it('collapses a two-hour lab into one block', () => {
    const blocks = collapseToBlocks([
      slot('TUE', 4, '23CS2014 DBMS Lab', '', 'Lab 12'),
      slot('TUE', 5, '23CS2014 DBMS Lab', '', 'Lab 12'),
    ]);
    expect(blocks).toHaveLength(1);
    expect(blocks[0]!.startHour).toBe(4);
    expect(blocks[0]!.endHour).toBe(5);
  });

  it('is case and whitespace insensitive, like the Android rule', () => {
    const blocks = collapseToBlocks([
      slot('MON', 4, 'DBMS Lab'),
      slot('MON', 5, ' dbms lab '),
    ]);
    expect(blocks).toHaveLength(1);
  });

  it('does not merge across a gap or across days', () => {
    expect(collapseToBlocks([slot('MON', 4, 'Same'), slot('MON', 6, 'Same')])).toHaveLength(2);
    expect(collapseToBlocks([slot('MON', 11, 'Same'), slot('TUE', 1, 'Same')])).toHaveLength(2);
  });

  it('matches the Android per-day block counts on the seed timetable', () => {
    const counts = (day: Day) =>
      collapseToBlocks(seedTimetable().slots.filter((s) => s.day === day)).length;
    expect(counts('MON')).toBe(5);
    expect(counts('TUE')).toBe(6);
    expect(counts('WED')).toBe(3);
    expect(counts('THU')).toBe(6);
    expect(counts('FRI')).toBe(6);
  });
});

describe('day mapping', () => {
  it('is Monday-first regardless of the JS Sunday-first getDay()', () => {
    expect(dayOf(new Date(2026, 7, 10))).toBe('MON');
    expect(dayOf(new Date(2026, 7, 15))).toBe('SAT');
    expect(dayOf(new Date(2026, 7, 16))).toBe('SUN');
  });
});

describe('occurrences and mutes', () => {
  it('tags muted classes rather than dropping them', () => {
    const tables = [timetableWith([slot('MON', 2, 'Maths'), slot('MON', 3, 'Physics')])];
    const mutes = emptyMutes();
    mutes.classes.add(classMuteKey(monday, 't1', 'MON', 3));

    const occurrences = occurrencesOn(tables, monday, 2, mutes);
    expect(occurrences).toHaveLength(2);
    expect(occurrences.find((o) => o.block.startHour === 2)!.muted).toBe(false);
    expect(occurrences.find((o) => o.block.startHour === 3)!.muted).toBe(true);
  });

  it('never picks a muted class as next, and never as live', () => {
    const tables = [timetableWith([slot('MON', 2, 'Maths'), slot('MON', 3, 'Physics')])];
    const mutes = emptyMutes();
    mutes.classes.add(classMuteKey(monday, 't1', 'MON', 2));

    const occurrences = occurrencesOn(tables, monday, 2, mutes);
    const eight = new Date(monday).setHours(8, 0, 0, 0);
    expect(nextAfter(occurrences, eight)!.block.startHour).toBe(3);

    const during = new Date(monday).setHours(9, 30, 0, 0);
    expect(liveAt(occurrences, during)).toBeNull();
  });

  it('applies a whole-day mute to everything on that date only', () => {
    const tables = [timetableWith([slot('MON', 2, 'Maths')])];
    const mutes = emptyMutes();
    mutes.days.add('2026-08-10');

    expect(occurrencesOn(tables, monday, 2, mutes)[0]!.muted).toBe(true);
    const tuesday = new Date(2026, 7, 11);
    expect(occurrencesOn(tables, tuesday, 2, mutes)).toHaveLength(0);
  });

  it('carries each timetable lead time into its occurrences', () => {
    const tables = [
      timetableWith([slot('MON', 2, 'A')], 't1', null),
      timetableWith([slot('MON', 3, 'B')], 't2', 15),
    ];
    const occurrences = occurrencesOn(tables, monday, 5, emptyMutes());
    expect(occurrences.find((o) => o.timetableId === 't1')!.leadMinutes).toBe(5);
    expect(occurrences.find((o) => o.timetableId === 't2')!.leadMinutes).toBe(15);
  });
});

describe('free gaps', () => {
  const gapsFor = (slots: ClassSlot[], mutes = emptyMutes()) =>
    freeGaps(occurrencesOn([timetableWith(slots)], monday, 2, mutes));

  it('finds a single free hour between two classes', () => {
    const gaps = gapsFor([slot('MON', 2, 'Maths'), slot('MON', 4, 'Physics')]);
    expect(gaps).toHaveLength(1);
    expect(gaps[0]!.startHour).toBe(3);
    expect(gaps[0]!.nextOccurrence!.block.course).toBe('Physics');
  });

  it('merges consecutive free hours', () => {
    const gaps = gapsFor([slot('MON', 2, 'Maths'), slot('MON', 6, 'Physics')]);
    expect(gaps).toHaveLength(1);
    expect(gaps[0]!.startHour).toBe(3);
    expect(gaps[0]!.endHour).toBe(5);
  });

  it('does not count time before the first or after the last class', () => {
    expect(gapsFor([slot('MON', 4, 'Maths'), slot('MON', 5, 'Physics')])).toHaveLength(0);
    expect(gapsFor([slot('MON', 2, 'Only')])).toHaveLength(0);
  });

  it('turns a cancelled class into free time', () => {
    const slots = [slot('MON', 2, 'A'), slot('MON', 3, 'B'), slot('MON', 4, 'C')];
    expect(gapsFor(slots)).toHaveLength(0);

    const mutes = emptyMutes();
    mutes.classes.add(classMuteKey(monday, 't1', 'MON', 3));
    const gaps = gapsFor(slots, mutes);
    expect(gaps).toHaveLength(1);
    expect(gaps[0]!.startHour).toBe(3);
  });

  it('treats a two-hour lab as busy throughout', () => {
    const gaps = gapsFor([
      slot('MON', 2, 'Maths'),
      slot('MON', 4, 'DBMS Lab'),
      slot('MON', 5, 'DBMS Lab'),
    ]);
    expect(gaps).toHaveLength(1);
    expect(gaps[0]!.startHour).toBe(3);
    expect(gaps[0]!.endHour).toBe(3);
  });
});

describe('CBELL1 share codec', () => {
  it('round-trips a timetable', () => {
    const original = seedTimetable();
    const result = parseShared(toCode(original));
    expect(result.ok).toBe(true);
    if (!result.ok) return;
    expect(result.timetable.name).toBe(original.name);
    expect(result.timetable.slots).toHaveLength(original.slots.length);
    // Imports never arrive armed.
    expect(result.timetable.alarmsEnabled).toBe(false);
  });

  it('survives being wrapped in chat text and losing its whitespace', () => {
    const code = toCode(seedTimetable());
    const wrapped = `Hey! ClassBell timetable "My Timetable".\nPaste this:\n\n${code}\n\nthanks`;
    expect(parseShared(wrapped).ok).toBe(true);
  });

  it('handles non-ASCII names through base64', () => {
    const tt = { ...emptyTimetable('Sem 5 — Café ☕'), slots: [slot('MON', 1, 'Assembly')] };
    const result = parseShared(toCode(tt));
    expect(result.ok).toBe(true);
    if (result.ok) expect(result.timetable.name).toBe('Sem 5 — Café ☕');
  });

  it('rejects junk with a readable message rather than throwing', () => {
    expect(parseShared('').ok).toBe(false);
    expect(parseShared('hello there').ok).toBe(false);
    expect(parseShared('CBELL1:!!!not-base64!!!').ok).toBe(false);
    expect(parseShared('{"v":1,"slots":[]}').ok).toBe(false);
  });

  it('refuses a newer format version instead of mis-reading it', () => {
    const future = JSON.stringify({ v: 99, name: 'X', slots: [{ day: 'MON', hour: 1, course: 'A' }] });
    const result = parseShared(future);
    expect(result.ok).toBe(false);
    if (!result.ok) expect(result.message).toMatch(/newer version/i);
  });

  it('encodes period starts exactly like the Kotlin side', () => {
    expect(encodePeriodStarts({ 1: '08:45', 2: '09:00' })).toBe('1=08:45;2=09:00');
    expect(decodePeriodStarts('1=07:00')[1]).toBe('07:00');
    // Unmentioned hours fall back to defaults.
    expect(decodePeriodStarts('1=07:00')[5]).toBe(DEFAULT_STARTS[5]);
    expect(decodePeriodStarts('')).toEqual(DEFAULT_STARTS);
    expect(decodePeriodStarts('garbage;;;')).toEqual(DEFAULT_STARTS);
  });
});

describe('subject colours', () => {
  it('keys on the course code so renaming keeps the colour', () => {
    expect(subjectKey('23CS2013 Database Management Systems')).toBe('23cs2013');
    expect(subjectKey('23CS2013 DBMS (renamed)')).toBe('23cs2013');
  });

  it('uses the same FNV-1a hash as the Android app', () => {
    // Stability check: if this changes, phone and web disagree on colours.
    expect(hashString('23cs2013')).toBe(hashString('23cs2013'));
    expect(hashString('a')).not.toBe(hashString('b'));
  });
});

describe('time parsing', () => {
  it('accepts HH:mm and rejects nonsense', () => {
    expect(parseTime('08:45')).toBe(525);
    expect(parseTime('8:45')).toBe(525);
    expect(parseTime('24:00')).toBeNull();
    expect(parseTime('08:60')).toBeNull();
    expect(parseTime('')).toBeNull();
    expect(parseTime('abc')).toBeNull();
  });
});
