/** Shared building blocks used by more than one screen. */

import { subjectPalette } from '../core/colors.ts';
import { ICONS, h, icon } from './dom.ts';
import { isDark } from './state.ts';

let toastTimer: number | undefined;

export function toast(message: string): void {
  document.querySelector('.toast')?.remove();
  const node = h('div', { class: 'toast', 'aria-live': 'polite' }, message);
  document.body.appendChild(node);
  if (toastTimer) clearTimeout(toastTimer);
  toastTimer = window.setTimeout(() => node.remove(), 3200);
}

export const palette = (course: string) => subjectPalette(course, isDark());

/** Sets the CSS custom property the accent strip, glow and chips all read. */
export function withAccent<T extends HTMLElement>(element: T, accent: string): T {
  element.style.setProperty('--accent', accent);
  return element;
}

export function sectionTitle(text: string, trailing?: Node): HTMLElement {
  return h(
    'div',
    { class: 'section-title' },
    text,
    h('span', { class: 'spacer' }),
    trailing ?? null,
  );
}

export function emptyState(
  iconPath: string,
  title: string,
  message: string,
  action?: Node,
): HTMLElement {
  return h(
    'div',
    { class: 'empty enter' },
    h('div', { class: 'bubble' }, icon(iconPath, 40)),
    h('h2', {}, title),
    h('p', { class: 'muted', style: 'margin-top:8px' }, message),
    action ? h('div', { style: 'margin-top:20px' }, action) : null,
  );
}

export function switchControl(checked: boolean, onChange: (value: boolean) => void, label: string) {
  const input = h('input', {
    type: 'checkbox',
    checked,
    'aria-label': label,
    onchange: (event) => onChange((event.target as HTMLInputElement).checked),
  });
  return h('span', { class: 'switch' }, input, h('span', { class: 'track' }), h('span', { class: 'thumb' }));
}

export function iconButton(
  path: string,
  label: string,
  onClick: () => void,
  extraClass = '',
): HTMLElement {
  return h(
    'button',
    {
      class: `btn btn--text ${extraClass}`,
      'aria-label': label,
      title: label,
      onclick: onClick,
    },
    icon(path, 20),
  );
}

export function chip(
  label: string,
  pressed: boolean,
  onClick: () => void,
  extraClass = '',
): HTMLElement {
  return h(
    'button',
    {
      class: `chip ${extraClass}`,
      'aria-pressed': pressed ? 'true' : 'false',
      onclick: onClick,
    },
    label,
  );
}

export const tag = (text: string, extraClass = ''): HTMLElement =>
  h('span', { class: `chip chip--tag ${extraClass}` }, text);

/**
 * Pointer-driven tilt for the hero card, capped low so the text stays crisp.
 * A no-op when reduce-motion is on, because the CSS neutralises the transform.
 */
export function makeTiltable(card: HTMLElement, maxDegrees = 8): HTMLElement {
  const inner = h('div', { class: 'tilt-inner' });
  card.classList.add('tiltable');

  const reset = () => {
    inner.style.setProperty('--tilt-x', '0deg');
    inner.style.setProperty('--tilt-y', '0deg');
  };

  card.addEventListener('pointermove', (event) => {
    const rect = card.getBoundingClientRect();
    const nx = ((event.clientX - rect.left) / rect.width) * 2 - 1;
    const ny = ((event.clientY - rect.top) / rect.height) * 2 - 1;
    inner.style.setProperty('--tilt-y', `${(nx * maxDegrees).toFixed(2)}deg`);
    inner.style.setProperty('--tilt-x', `${(-ny * maxDegrees).toFixed(2)}deg`);
  });
  card.addEventListener('pointerleave', reset);
  card.addEventListener('pointercancel', reset);

  card.appendChild(inner);
  return inner;
}

/** Staggered entrance delay, capped so a long list does not crawl in. */
export function stagger<T extends HTMLElement>(element: T, index: number): T {
  element.classList.add('enter');
  element.style.setProperty('--delay', `${Math.min(index, 8) * 45}ms`);
  return element;
}

export const backButton = (onClick: () => void): HTMLElement =>
  iconButton(ICONS.back, 'Back', onClick);

/** A <dialog> with consistent chrome; resolves when it closes. */
export function openDialog(
  title: string,
  body: Node,
  actions: { label: string; primary?: boolean; danger?: boolean; onClick: () => boolean | void }[],
): void {
  const dialog = h('dialog', {});
  const close = () => {
    dialog.close();
    dialog.remove();
  };

  dialog.appendChild(h('h2', {}, title));
  dialog.appendChild(h('div', { style: 'margin:14px 0' }, body));
  dialog.appendChild(
    h(
      'div',
      { class: 'row', style: 'justify-content:flex-end;flex-wrap:wrap;gap:8px' },
      ...actions.map((action) =>
        h(
          'button',
          {
            class: `btn ${action.primary ? '' : action.danger ? 'btn--danger' : 'btn--ghost'}`,
            onclick: () => {
              // Returning false keeps the dialog open (failed validation).
              if (action.onClick() !== false) close();
            },
          },
          action.label,
        ),
      ),
    ),
  );

  dialog.addEventListener('cancel', close);
  document.body.appendChild(dialog);
  dialog.showModal();
}
