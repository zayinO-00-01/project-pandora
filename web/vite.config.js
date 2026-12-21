import { defineConfig } from 'vite';
import vue from '@vitejs/plugin-vue';
import { readFileSync, readdirSync } from 'node:fs';
import { resolve } from 'node:path';
import { fileURLToPath } from 'node:url';

// Keep the PDF character maps on this host; no third-party requests during onboarding.
const pdfMaps = {
  name: 'contract-pdf-maps',
  generateBundle() {
    const dir = fileURLToPath(new URL('./node_modules/pdfjs-dist/cmaps/', import.meta.url));
    for (const name of readdirSync(dir)) {
      this.emitFile({type: 'asset', fileName: `cmaps/${name}`, source: readFileSync(resolve(dir, name))});
    }
  },
};
export default defineConfig({
  plugins: [vue(), pdfMaps],
  server: { proxy: { '/api': { target: process.env.API_PROXY_TARGET || 'http://127.0.0.1:8080', changeOrigin: true } } },
});
