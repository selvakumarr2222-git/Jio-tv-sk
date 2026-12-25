import { defineConfig } from 'vite';

export default defineConfig({
  base: './',
  server: {
    port: 5173,
    host: true,
  },
  build: {
    outDir: 'dist',
    target: 'chrome120',
    assetsInlineLimit: 8192,
    sourcemap: false,
    rollupOptions: {
      output: {
        manualChunks(id) {
          if (id.includes('shaka-player')) return 'shaka';
          if (id.includes('hls.js')) return 'hls';
          return undefined;
        },
      },
    },
  },
});
