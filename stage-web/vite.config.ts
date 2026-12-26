import { defineConfig } from 'vite';
import react from '@vitejs/plugin-react';

// The built stage is served from the APK's assets/stage, loaded by ReactStageWebView via
// file:///android_asset/stage/index.html. It is built as one classic (IIFE) script rather than an ES
// module, because Android WebView blocks `type="module"` scripts loaded from file:// on CORS grounds.
export default defineConfig({
  base: './',
  plugins: [
    react(),
    {
      name: 'caramel-classic-script',
      transformIndexHtml(html: string) {
        return html.replace(/<script type="module" crossorigin/g, '<script').replace(/ crossorigin/g, '');
      },
    },
  ],
  build: {
    outDir: '../app/src/main/assets/stage',
    emptyOutDir: true,
    target: 'es2020',
    assetsInlineLimit: 0,
    modulePreload: false,
    rollupOptions: {
      output: {
        format: 'iife',
        inlineDynamicImports: true,
        entryFileNames: 'assets/stage.js',
        assetFileNames: 'assets/[name][extname]',
      },
    },
  },
});
