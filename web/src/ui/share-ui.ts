/**
 * Sharing from the web app.
 *
 * Same message format and the same wa.me / sms: deep links as the Android build,
 * so a class shared from either lands identically. The browser cannot silently
 * send anything — every route opens another app with the text pre-filled.
 */

import { dayLabel, isMultiHour } from '../core/model.ts';
import { type Occurrence, formatClock } from '../core/schedule.ts';
import { dayOf } from '../core/model.ts';
import { shareText, smsLink, whatsAppLink } from '../core/share.ts';
import { ICONS, h, icon } from './dom.ts';
import { openDialog, palette, toast } from './shared.ts';

/** "Hour 4 · Course\nBatch · Room\nStarts 11:00" — the Android format exactly. */
export function classMessage(occurrence: Occurrence): string {
  const lines = [`Hour ${occurrence.block.startHour} · ${occurrence.block.course}`];
  const detail = [occurrence.block.batch, occurrence.block.room].filter(Boolean).join(' · ');
  if (detail) lines.push(detail);
  lines.push(`Starts ${formatClock(occurrence.start)}`);
  return lines.join('\n');
}

export function dayMessage(occurrences: Occurrence[], date: Date): string {
  const label = dayLabel(dayOf(date));
  if (occurrences.length === 0) return `${label}: no classes.`;

  const lines = [...occurrences]
    .sort((a, b) => a.start - b.start)
    .map((o) => {
      const hours = isMultiHour(o.block)
        ? `H${o.block.startHour}–H${o.block.endHour}`
        : `H${o.block.startHour}`;
      const parts = [hours, formatClock(o.start), o.block.course];
      if (o.block.room) parts.push(o.block.room);
      return parts.join(' · ') + (o.muted ? ' (cancelled)' : '');
    });

  return [`${label} classes:`, ...lines].join('\n');
}

/* ------------------------------------------------------------------ */

export const shareOccurrence = (occurrence: Occurrence): void =>
  openShareSheet(occurrence.block.course, classMessage(occurrence), palette(occurrence.block.course).accent);

export const shareToday = (occurrences: Occurrence[], date: Date): void =>
  openShareSheet(`${dayLabel(dayOf(date))} classes`, dayMessage(occurrences, date));

export function openShareSheet(title: string, message: string, accent?: string): void {
  const preview = h('pre', {
    class: 'mono small',
    style:
      'white-space:pre-wrap;margin:0;padding:14px;border-radius:14px;' +
      'background:var(--surface-2);max-height:180px;overflow:auto',
  }, message);

  const open = (url: string) => {
    // A user-gesture-initiated navigation; the target app takes it from here.
    window.open(url, '_blank', 'noopener');
  };

  const body = h(
    'div',
    { class: 'stack' },
    preview,
    h(
      'div',
      { class: 'stack' },
      h('button', { class: 'btn btn--wa btn--block', onclick: () => open(whatsAppLink(message)) },
        icon(ICONS.share, 18), 'WhatsApp'),
      h('button', { class: 'btn btn--ghost btn--block', onclick: () => open(smsLink(message)) },
        'SMS'),
      h('button', {
        class: 'btn btn--ghost btn--block',
        onclick: async () => {
          const result = await shareText(message, title);
          toast(
            result === 'shared' ? 'Shared' :
            result === 'copied' ? 'Copied to clipboard' :
            'Could not share',
          );
        },
      }, icon(ICONS.copy, 18), 'Share / copy'),
    ),
    h('p', { class: 'muted tiny' },
      "You'll tap send in WhatsApp/Messages — ClassBell only opens the app with the message ready."),
  );

  if (accent) body.style.setProperty('--accent', accent);
  openDialog(title, body, [{ label: 'Close', onClick: () => undefined }]);
}
