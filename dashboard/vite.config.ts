/// <reference types="vitest/config" />
import { defineConfig } from 'vite';
import react from '@vitejs/plugin-react';

export default defineConfig({
  plugins: [react()],
  server: {
    // Mock local (npm run mock) escuta em 8080; o backend real tambem. API_TARGET sobrescreve.
    proxy: { '/api': { target: process.env.API_TARGET ?? 'http://127.0.0.1:8080' } },
  },
  test: {
    environment: 'jsdom',
    globals: true,
    setupFiles: ['src/test/setup.ts'],
    coverage: { provider: 'v8', include: ['src/**/*.{ts,tsx}'], exclude: ['src/test/**', 'src/main.tsx', 'src/**/*.test.*'],
      thresholds: { lines: 90, statements: 90, functions: 90, branches: 90 } },
  },
});
