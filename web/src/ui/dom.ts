/**
 * Tiny DOM helpers. No framework: the app is small enough that a typed `h()`
 * plus explicit re-render beats a runtime, and it keeps the bundle in the tens
 * of kilobytes so a cold load on college wifi is instant.
 */

type Child = Node | string | number | null | undefined | false;

interface Attrs {
  class?: string;
  id?: string;
  type?: string;
  value?: string;
  placeholder?: string;
  href?: string;
  src?: string;
  alt?: string;
  title?: string;
  disabled?: boolean;
  checked?: boolean;
  min?: string;
  max?: string;
  rows?: string;
  style?: string;
  html?: string;
  [key: `data-${string}`]: string | undefined;
  [key: `aria-${string}`]: string | undefined;
  onclick?: (event: MouseEvent) => void;
  oninput?: (event: Event) => void;
  onchange?: (event: Event) => void;
  onpointermove?: (event: PointerEvent) => void;
  onpointerleave?: (event: PointerEvent) => void;
  onpointerdown?: (event: PointerEvent) => void;
  onsubmit?: (event: SubmitEvent) => void;
}

export function h<K extends keyof HTMLElementTagNameMap>(
  tag: K,
  attrs: Attrs = {},
  ...children: Child[]
): HTMLElementTagNameMap[K] {
  const element = document.createElement(tag);

  for (const [key, value] of Object.entries(attrs)) {
    if (value == null || value === false) continue;

    if (key === 'class') element.className = String(value);
    else if (key === 'html') element.innerHTML = String(value);
    else if (key === 'checked') (element as HTMLInputElement).checked = Boolean(value);
    else if (key === 'disabled') (element as HTMLButtonElement).disabled = Boolean(value);
    else if (key === 'value') (element as HTMLInputElement).value = String(value);
    else if (key.startsWith('on') && typeof value === 'function') {
      element.addEventListener(key.slice(2), value as EventListener);
    } else element.setAttribute(key, String(value));
  }

  append(element, children);
  return element;
}

export function append(parent: Node, children: Child[]): void {
  for (const child of children) {
    if (child == null || child === false) continue;
    parent.appendChild(
      typeof child === 'string' || typeof child === 'number'
        ? document.createTextNode(String(child))
        : child,
    );
  }
}

/** Inline SVG icon from a path definition — avoids an icon-font download. */
export function icon(path: string, size = 22): SVGSVGElement {
  const svg = document.createElementNS('http://www.w3.org/2000/svg', 'svg');
  svg.setAttribute('viewBox', '0 0 24 24');
  svg.setAttribute('width', String(size));
  svg.setAttribute('height', String(size));
  svg.setAttribute('fill', 'currentColor');
  svg.setAttribute('aria-hidden', 'true');
  const node = document.createElementNS('http://www.w3.org/2000/svg', 'path');
  node.setAttribute('d', path);
  svg.appendChild(node);
  return svg;
}

/** Material-style path data for the handful of icons the app uses. */
export const ICONS = {
  home: 'M10 20v-6h4v6h5v-8h3L12 3 2 12h3v8z',
  list: 'M3 5h2v2H3zm4 0h14v2H7zM3 11h2v2H3zm4 0h14v2H7zM3 17h2v2H3zm4 0h14v2H7z',
  week: 'M4 4h3v16H4zm5.5 0h3v16h-3zM15 4h3v16h-3zM20.5 4h1.5v16h-1.5z',
  settings:
    'M19.14 12.94a7.07 7.07 0 000-1.88l2.03-1.58a.5.5 0 00.12-.64l-1.92-3.32a.5.5 0 00-.6-.22l-2.39.96a7 7 0 00-1.62-.94l-.36-2.54a.5.5 0 00-.5-.42h-3.84a.5.5 0 00-.5.42l-.36 2.54c-.58.24-1.12.56-1.62.94l-2.39-.96a.5.5 0 00-.6.22L2.67 8.84a.5.5 0 00.12.64l2.03 1.58a7.07 7.07 0 000 1.88l-2.03 1.58a.5.5 0 00-.12.64l1.92 3.32c.13.22.39.3.6.22l2.39-.96c.5.38 1.04.7 1.62.94l.36 2.54c.04.24.25.42.5.42h3.84c.25 0 .46-.18.5-.42l.36-2.54c.58-.24 1.12-.56 1.62-.94l2.39.96c.22.08.47 0 .6-.22l1.92-3.32a.5.5 0 00-.12-.64zM12 15.5A3.5 3.5 0 1112 8.5a3.5 3.5 0 010 7z',
  scan: 'M3 5V3h4v2H5v2H3zm14-2h4v4h-2V5h-2zM3 17h2v2h2v2H3zm16 0h2v4h-4v-2h2zM6 11h12v2H6z',
  bell: 'M12 22c1.1 0 2-.9 2-2h-4c0 1.1.89 2 2 2m6-6v-5c0-3.07-1.64-5.64-4.5-6.32V4c0-.83-.67-1.5-1.5-1.5s-1.5.67-1.5 1.5v.68C7.63 5.36 6 7.92 6 11v5l-2 2v1h16v-1z',
  bellOff:
    'M20 18.69 7.84 6.14 5.27 3.49 4 4.76l2.8 2.8v.01c-.52.99-.8 2.16-.8 3.42v5l-2 2v1h13.73l2 2L21 19.72zM12 22c1.11 0 2-.89 2-2h-4c0 1.11.89 2 2 2m6-7.32V11c0-3.08-1.64-5.64-4.5-6.32V4c0-.83-.67-1.5-1.5-1.5s-1.5.67-1.5 1.5v.68c-.15.03-.29.08-.42.12z',
  share: 'M18 16.08a2.9 2.9 0 00-1.96.77L8.91 12.7a3.3 3.3 0 000-1.4l7.05-4.11c.5.46 1.17.75 1.91.75a2.83 2.83 0 100-5.66 2.83 2.83 0 00-2.83 2.83c0 .24.04.47.09.7L8.04 9.81a2.83 2.83 0 100 4.38l7.12 4.16c-.05.21-.08.43-.08.65A2.75 2.75 0 1018 16.08',
  coffee: 'M18.5 3H6v10a4 4 0 004 4h4a4 4 0 004-4v-3h.5a2.5 2.5 0 000-5M20 7.5a1 1 0 01-1 1h-.5v-2h.5a1 1 0 011 1M4 19h16v2H4z',
  check: 'M9 16.17 4.83 12l-1.42 1.41L9 19 21 7l-1.41-1.41z',
  add: 'M19 13h-6v6h-2v-6H5v-2h6V5h2v6h6z',
  trash: 'M6 19a2 2 0 002 2h8a2 2 0 002-2V7H6zM19 4h-3.5l-1-1h-5l-1 1H5v2h14z',
  edit: 'M3 17.25V21h3.75L17.81 9.94l-3.75-3.75zM20.71 7.04a1 1 0 000-1.41l-2.34-2.34a1 1 0 00-1.41 0l-1.83 1.83 3.75 3.75z',
  back: 'M20 11H7.83l5.59-5.59L12 4l-8 8 8 8 1.41-1.41L7.83 13H20z',
  camera: 'M12 15.2A3.2 3.2 0 1112 8.8a3.2 3.2 0 010 6.4M9 2 7.17 4H4a2 2 0 00-2 2v12a2 2 0 002 2h16a2 2 0 002-2V6a2 2 0 00-2-2h-3.17L15 2z',
  image: 'M21 19V5a2 2 0 00-2-2H5a2 2 0 00-2 2v14a2 2 0 002 2h14a2 2 0 002-2M8.5 13.5l2.5 3 3.5-4.5 4.5 6H5z',
  warn: 'M1 21h22L12 2zm12-3h-2v-2h2zm0-4h-2v-4h2z',
  clock: 'M11.99 2A10 10 0 1022 12 10 10 0 0011.99 2M12 20a8 8 0 118-8 8 8 0 01-8 8m.5-13H11v6l5.25 3.15.75-1.23-4.5-2.67z',
  volume: 'M3 9v6h4l5 5V4L7 9zm13.5 3A4.5 4.5 0 0014 7.97v8.05A4.47 4.47 0 0016.5 12M14 3.23v2.06a7 7 0 010 13.42v2.06a9 9 0 000-17.54',
  download: 'M5 20h14v-2H5zM19 9h-4V3H9v6H5l7 7z',
  copy: 'M16 1H4a2 2 0 00-2 2v14h2V3h12zm3 4H8a2 2 0 00-2 2v14a2 2 0 002 2h11a2 2 0 002-2V7a2 2 0 00-2-2',
} as const;

export const clear = (element: Element): void => {
  element.replaceChildren();
};

/** Debounced write-through, so typing in a text field is not one save per key. */
export function debounce<Args extends unknown[]>(
  fn: (...args: Args) => void,
  delay = 350,
): (...args: Args) => void {
  let timer: number | undefined;
  return (...args: Args) => {
    if (timer) clearTimeout(timer);
    timer = window.setTimeout(() => fn(...args), delay);
  };
}
