import { defineConfig } from 'vite';
import react from '@vitejs/plugin-react';

export default defineConfig({
  plugins: [react()],
  build: {
    outDir: 'dist',
    sourcemap: false,
    chunkSizeWarningLimit: 900,
    rollupOptions: {
      output: {
        manualChunks(id) {
          if (id.includes('node_modules/firebase')) return 'firebase-vendor';
          if (id.includes('node_modules/pdfjs-dist')) return 'pdfjs-vendor';
          if (id.includes('node_modules/tesseract.js')) return 'tesseract-vendor';
          if (
            id.includes('node_modules/react') ||
            id.includes('node_modules/lucide-react')
          ) {
            return 'ui-vendor';
          }
          return undefined;
        },
      },
    },
  },
  test: {
    environment: 'node',
    include: ['src/**/*.test.ts'],
  },
});
