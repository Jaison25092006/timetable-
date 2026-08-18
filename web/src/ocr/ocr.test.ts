import { describe, expect, it } from 'vitest';
import { parseCell, repairCodeDigits } from './cellParser.ts';
import { type OcrLine, type OcrResult, mergeWrappedHourHeaders, reconstruct } from './grid.ts';

/** Mirrors the Kotlin OcrGridTest fixture so both ports are held to one standard. */
function line(text: string, cx: number, cy: number, w = 120, h = 30): OcrLine {
  return { text, left: cx - w / 2, top: cy - h / 2, right: cx + w / 2, bottom: cy + h / 2 };
}

const header = (hour: number, cx: number) => line(`HOUR ${hour}`, cx, 100, 90);

function sampleGrid(): OcrResult {
  return {
    imageWidth: 900,
    imageHeight: 520,
    lines: [
      header(1, 150),
      header(2, 350),
      header(3, 550),
      header(4, 750),
      line('MON', 40, 200, 70),
      line('TUE', 40, 320, 70),
      line('WED', 40, 440, 70),
      line('Assembly', 150, 200),
      line('23CS2046 Theory of Computation', 350, 195, 180),
      line('Batch 6 - CSE - CSLH007', 350, 215, 180),
      line('23CS2013 Database Management Systems', 350, 315, 180),
      line('Batch 2 - CSLH401', 350, 335, 180),
      line('23CS2049 Web Technology Lab', 550, 435, 180),
      line('Batch 4 - IOT Lab', 550, 455, 180),
      line('23CS2049 Web Technology Lab', 750, 435, 180),
      line('Batch 4 - IOT Lab', 750, 455, 180),
    ],
  };
}

describe('grid reconstruction', () => {
  it('detects columns and rows from headers and day labels', () => {
    const { diagnostics } = reconstruct(sampleGrid());
    expect(diagnostics.hoursDetected).toEqual([1, 2, 3, 4]);
    expect(diagnostics.daysDetected).toEqual(['MON', 'TUE', 'WED']);
    expect(diagnostics.quality).toBe('GOOD');
  });

  it('assigns each cell to the right day and hour', () => {
    const { cells } = reconstruct(sampleGrid());
    const at = (day: string, hour: number) => cells.find((c) => c.day === day && c.hour === hour);

    expect(at('MON', 1)!.parsed.course).toBe('Assembly');
    expect(at('MON', 2)!.parsed.courseCode).toBe('23CS2046');
    expect(at('MON', 2)!.parsed.room).toBe('CSLH007');
    expect(at('TUE', 2)!.parsed.courseCode).toBe('23CS2013');
    expect(at('TUE', 2)!.parsed.room).toBe('CSLH401');
  });

  it('groups multiple lines from the same cell', () => {
    const { cells } = reconstruct(sampleGrid());
    const toc = cells.find((c) => c.day === 'MON' && c.hour === 2)!;
    expect(toc.parsed.course).toContain('Theory of Computation');
    expect(toc.parsed.batch).toContain('Batch 6');
  });

  it('emits a two-hour lab in both hours so block collapsing can merge it', () => {
    const { cells } = reconstruct(sampleGrid());
    const h3 = cells.find((c) => c.day === 'WED' && c.hour === 3)!;
    const h4 = cells.find((c) => c.day === 'WED' && c.hour === 4)!;
    expect(h3.parsed.course).toBe(h4.parsed.course);
    expect(h3.parsed.room).toBe('IOT Lab');
  });

  it('ignores content above the header row', () => {
    const base = sampleGrid();
    const withTitle: OcrResult = {
      ...base,
      lines: [...base.lines, line('Class Time Table List', 450, 30, 300)],
    };
    const { cells } = reconstruct(withTitle);
    expect(cells.some((c) => c.parsed.course.includes('Time Table List'))).toBe(false);
  });

  it('leaves empty cells absent', () => {
    const { cells } = reconstruct(sampleGrid());
    expect(cells.some((c) => c.day === 'MON' && c.hour === 3)).toBe(false);
  });

  it('fails cleanly on a photo with no grid', () => {
    const junk: OcrResult = {
      imageWidth: 400,
      imageHeight: 400,
      lines: [line('shopping list', 100, 100), line('milk', 100, 140)],
    };
    const result = reconstruct(junk);
    expect(result.diagnostics.quality).toBe('FAILED');
    expect(result.cells).toHaveLength(0);
  });

  it('does not crash on empty OCR output', () => {
    expect(reconstruct({ lines: [], imageWidth: 0, imageHeight: 0 }).diagnostics.quality).toBe(
      'FAILED',
    );
  });
});

describe('wrapped header repair', () => {
  it('stitches "HOUR" and "6" back together', () => {
    const merged = mergeWrappedHourHeaders([
      line('HOUR', 550, 90, 70, 24),
      line('6', 550, 118, 20, 24),
    ]);
    expect(merged).toHaveLength(1);
    expect(merged[0]!.text).toBe('HOUR 6');
  });

  it('leaves a distant number alone', () => {
    const merged = mergeWrappedHourHeaders([
      line('HOUR', 550, 90, 70, 24),
      line('6', 550, 400, 20, 24),
    ]);
    expect(merged).toHaveLength(2);
  });

  it('still yields a usable column after stitching', () => {
    const base = sampleGrid();
    const split: OcrResult = {
      ...base,
      lines: [
        ...base.lines.filter((l) => l.text !== 'HOUR 3'),
        line('HOUR', 550, 88, 70, 22),
        line('3', 550, 112, 20, 22),
      ],
    };
    const result = reconstruct(split);
    expect(result.diagnostics.hoursDetected).toContain(3);
    expect(result.cells.some((c) => c.day === 'WED' && c.hour === 3)).toBe(true);
  });
});

describe('cell parsing', () => {
  it('parses the full course / batch / room shape', () => {
    const cell = parseCell([
      '23CS2014 Database Management Systems Lab',
      'Batch 4 CTC II - Lab 12',
    ]);
    expect(cell.courseCode).toBe('23CS2014');
    expect(cell.room).toBe('Lab 12');
    expect(cell.batch).toBe('Batch 4 CTC II');
    expect(cell.needsReview).toBe(false);
  });

  it('extracts the room before the code, so rooms are not read as codes', () => {
    const cell = parseCell(['23CS2046 Theory of Computation Batch 6 - CSE - CSLH007']);
    expect(cell.room).toBe('CSLH007');
    expect(cell.courseCode).toBe('23CS2046');
    expect(cell.batch).toBe('Batch 6 - CSE');
  });

  it('handles letter-prefixed codes', () => {
    const cell = parseCell(['SIP2912 Summer Internship Program Batch 8 - Lecture Hall I']);
    expect(cell.courseCode).toBe('SIP2912');
    expect(cell.room).toBe('Lecture Hall I');
  });

  it('does not flag Assembly despite having no code', () => {
    const cell = parseCell(['Assembly']);
    expect(cell.course).toBe('Assembly');
    expect(cell.needsReview).toBe(false);
  });

  it('flags an unrecognisable cell rather than guessing', () => {
    expect(parseCell(['smudged blur']).needsReview).toBe(true);
  });

  it('returns blanks, not nulls, for missing fields', () => {
    const cell = parseCell(['23CS2037 Quantum Computing']);
    expect(cell.room).toBe('');
    expect(cell.batch).toBe('');
    expect(cell.courseCode).toBe('23CS2037');
  });

  it('repairs the classic O/0 and I/1 confusions', () => {
    expect(repairCodeDigits('23CS2O46')).toBe('23CS2046');
    expect(repairCodeDigits('21SE2O1O')).toBe('21SE2010');
    // Ordinary words are untouched.
    expect(repairCodeDigits('Theory of Computation')).toBe('Theory of Computation');
    expect(repairCodeDigits('IOT Lab')).toBe('IOT Lab');
    expect(repairCodeDigits('SCHOOL')).toBe('SCHOOL');
  });

  it('parses a repaired code end to end', () => {
    const cell = parseCell(['23CS2O46 Theory of Computation Batch 6 - CSLH007']);
    expect(cell.courseCode).toBe('23CS2046');
    expect(cell.needsReview).toBe(false);
  });

  it('recognises the room formats this campus uses', () => {
    const roomOf = (text: string) => parseCell([text]).room;
    expect(roomOf('23CS2013 DBMS Batch 2 - CSLH401')).toBe('CSLH401');
    expect(roomOf('23CS2014 DBMS Lab Batch 4 - Lab 12')).toBe('Lab 12');
    expect(roomOf('23CS2049 WT Lab Batch 4 - IOT Lab')).toBe('IOT Lab');
    expect(roomOf('21SE2010 Mentor Batch 128 - Lecture Hall I')).toBe('Lecture Hall I');
  });

  it('normalises the separators OCR emits', () => {
    const dots = parseCell(['23CS2013 DBMS · Batch 2 · CSLH401']);
    const pipes = parseCell(['23CS2013 DBMS | Batch 2 | CSLH401']);
    expect(dots.room).toBe(pipes.room);
    expect(dots.batch).toBe('Batch 2');
  });

  it('handles an empty cell without flagging it', () => {
    const cell = parseCell([]);
    expect(cell.course).toBe('');
    expect(cell.needsReview).toBe(false);
  });
});
