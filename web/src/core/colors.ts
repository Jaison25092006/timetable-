/**
 * Subject accent colours — the same hue table and the same FNV-1a hash as the
 * Android app, so a subject is the same colour on the phone and in the browser.
 */

import { hashString } from './model.ts';

/** 12 stops around the wheel, skipping the muddy yellow-greens. */
const HUES = [4, 24, 42, 90, 140, 168, 190, 210, 232, 262, 292, 328];

export interface SubjectPalette {
  accent: string;
  container: string;
  onContainer: string;
  /** Raw hue, for CSS custom properties that want to build their own colours. */
  hue: number;
}

/**
 * Keyed on the leading course code so a typo fix in the title does not change
 * the colour: "23CS2046 Theory of Computation" -> "23cs2046".
 */
export function subjectKey(course: string): string {
  const trimmed = course.trim();
  const head = trimmed.split(' ')[0] ?? '';
  return (head || trimmed).toLowerCase();
}

function hueFor(course: string): number {
  const index = Math.abs(hashString(subjectKey(course)) % HUES.length);
  return HUES[index]!;
}

export function subjectPalette(course: string, dark: boolean): SubjectPalette {
  const hue = hueFor(course);
  return dark
    ? {
        hue,
        accent: `hsl(${hue} 62% 68%)`,
        container: `hsl(${hue} 30% 20%)`,
        onContainer: `hsl(${hue} 55% 88%)`,
      }
    : {
        hue,
        accent: `hsl(${hue} 58% 44%)`,
        container: `hsl(${hue} 62% 94%)`,
        onContainer: `hsl(${hue} 70% 24%)`,
      };
}

export function timetableAccent(seed: number, dark: boolean): string {
  const hue = HUES[Math.abs(seed % HUES.length)]!;
  return dark ? `hsl(${hue} 60% 70%)` : `hsl(${hue} 56% 46%)`;
}
