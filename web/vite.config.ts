import { defineConfig } from 'vite';
import { VitePWA } from 'vite-plugin-pwa';

export default defineConfig({
  // Relative base so the built app works from a subfolder, a file host, or
  // GitHub Pages without reconfiguration.
  base: './',
  plugins: [
    VitePWA({
      registerType: 'autoUpdate',
      includeAssets: ['icons/icon.svg', 'icons/maskable.svg'],
      manifest: {
        name: 'ClassBell',
        short_name: 'ClassBell',
        description: 'Offline class timetable with alerts before every period.',
        theme_color: '#4A55C7',
        background_color: '#0F0F14',
        display: 'standalone',
        orientation: 'portrait',
        start_url: './',
        scope: './',
        icons: [
          { src: 'icons/icon.svg', sizes: 'any', type: 'image/svg+xml' },
          {
            src: 'icons/maskable.svg',
            sizes: 'any',
            type: 'image/svg+xml',
            purpose: 'maskable',
          },
        ],
      },
      workbox: {
        // Tesseract's wasm + worker are large; precaching them would make the
        // first load enormous, so they are cached on first use instead.
        globPatterns: ['**/*.{js,css,html,svg,woff2}'],
        maximumFileSizeToCacheInBytes: 6 * 1024 * 1024,
        runtimeCaching: [
          {
            // OCR engine + language data, fetched only when Scan is first used.
            urlPattern: /tesseract|tessdata|\.traineddata(\.gz)?$|\.wasm$/i,
            handler: 'CacheFirst',
            options: {
              cacheName: 'classbell-ocr',
              expiration: { maxEntries: 12, maxAgeSeconds: 60 * 60 * 24 * 180 },
            },
          },
        ],
      },
      devOptions: { enabled: false },
    }),
  ],
  build: {
    target: 'es2022',
    rollupOptions: {
      output: {
        manualChunks(id) {
          // Keep the OCR engine out of the main bundle entirely.
          if (id.includes('tesseract.js')) return 'ocr';
          return undefined;
        },
      },
    },
  },
  test: {
    globals: true,
    environment: 'node',
    include: ['src/**/*.test.ts'],
  },
});
