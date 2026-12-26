import { defineConfig } from 'vite';
import react from '@vitejs/plugin-react';

// In dev the UI talks to the Spring backend through this proxy (same origin => no CORS/WS issues).
const BACKEND = process.env.GW_BACKEND || 'http://localhost:8080';

export default defineConfig({
  plugins: [react()],
  server: {
    port: 5173,
    proxy: {
      '/api': BACKEND,
      '/ws': { target: BACKEND, ws: true },
    },
  },
});
