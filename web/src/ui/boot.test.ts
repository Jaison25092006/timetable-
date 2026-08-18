/**
 * Boot smoke test.
 *
 * The unit tests cover the pure logic, but they would never have caught a blank
 * screen: that comes from a *runtime* throw while the module graph evaluates, or
 * from the shell rendering nothing. This mounts the real app against a DOM and
 * asserts something actually appeared.
 *
 * @vitest-environment jsdom
 */

import { beforeEach, describe, expect, it, vi } from 'vitest';

/** jsdom lacks the handful of browser APIs the shell touches on boot. */
function installBrowserShims(): void {
  // Node 26 does not expose localStorage to jsdom without a flag.
  if (typeof globalThis.localStorage === 'undefined') {
    const store = new Map<string, string>();
    const shim: Storage = {
      get length() {
        return store.size;
      },
      clear: () => store.clear(),
      getItem: (key) => store.get(key) ?? null,
      key: (index) => [...store.keys()][index] ?? null,
      removeItem: (key) => void store.delete(key),
      setItem: (key, value) => void store.set(key, String(value)),
    };
    Object.defineProperty(globalThis, 'localStorage', { value: shim, configurable: true });
  }

  if (!window.matchMedia) {
    window.matchMedia = (query: string) => ({
      matches: false,
      media: query,
      onchange: null,
      addEventListener: () => {},
      removeEventListener: () => {},
      addListener: () => {},
      removeListener: () => {},
      dispatchEvent: () => false,
    });
  }

  if (!('indexedDB' in window)) {
    // The store falls back gracefully when IndexedDB rejects; the shell must
    // still paint. Simulating "unavailable" is the harshest realistic case.
    // @ts-expect-error - deliberately broken stand-in
    window.indexedDB = {
      open: () => {
        const request: Record<string, unknown> = { result: null, error: new Error('no idb') };
        queueMicrotask(() => (request.onerror as (() => void) | undefined)?.());
        return request;
      },
    };
  }

  if (!('Notification' in window)) {
    // @ts-expect-error - minimal stand-in
    window.Notification = { permission: 'default', requestPermission: async () => 'default' };
  }
}

describe('app boot', () => {
  beforeEach(() => {
    vi.resetModules();
    document.body.innerHTML = '<div id="app"></div>';
    installBrowserShims();
    localStorage.clear();
  });

  it('mounts the shell without throwing', async () => {
    await expect(import('../main.ts')).resolves.toBeDefined();

    const app = document.querySelector('#app');
    expect(app).not.toBeNull();
    // Backdrop, main and the tab bar must all exist, or the screen is blank.
    expect(app!.querySelector('.backdrop')).not.toBeNull();
    expect(app!.querySelector('main')).not.toBeNull();
    expect(app!.querySelector('nav.tabbar')).not.toBeNull();
  });

  it('renders five navigation tabs', async () => {
    await import('../main.ts');
    const buttons = document.querySelectorAll('nav.tabbar button');
    expect(buttons).toHaveLength(5);
  });

  it('paints something inside <main> on the very first frame', async () => {
    await import('../main.ts');
    const main = document.querySelector('main')!;
    // Before data loads this is the spinner; after, the Home screen. Either way
    // it must not be empty — an empty <main> is the blank screen.
    expect(main.childElementCount).toBeGreaterThan(0);
  });

  it('reaches the Home screen once storage settles', async () => {
    await import('../main.ts');
    // Let init()'s promise chain drain.
    await new Promise((resolve) => setTimeout(resolve, 50));
    const main = document.querySelector('main')!;
    expect(main.childElementCount).toBeGreaterThan(0);
  });

  it('renders the seeded timetable end to end, with IndexedDB unavailable', async () => {
    // The whole chain: seed -> localStorage fallback -> schedule -> Home.
    // Asserting real content is what distinguishes "it rendered" from
    // "it rendered a spinner forever".
    await import('../main.ts');
    await new Promise((resolve) => setTimeout(resolve, 80));

    const main = document.querySelector('main')!;
    const text = main.textContent ?? '';

    // The hero shows either the live class or the next one up.
    expect(text).toMatch(/HAPPENING NOW|UP NEXT|Nothing coming up/);
    // And a real course from the seed must be on screen somewhere.
    expect(text).toMatch(/Assembly|23CS20\d\d/);
    // The spinner must be gone.
    expect(main.querySelector('.spinner')).toBeNull();
  });

  it('never strands the user on a spinner when storage fails', async () => {
    await import('../main.ts');
    await new Promise((resolve) => setTimeout(resolve, 80));
    const { state } = await import('./state.ts');
    expect(state.ready).toBe(true);
  });
});
