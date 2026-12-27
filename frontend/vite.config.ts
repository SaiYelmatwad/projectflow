import react from '@vitejs/plugin-react'
import { defineConfig } from 'vitest/config'

export default defineConfig({
  plugins: [react()],
  server: {
    port: 5173,
    proxy: {
      // Same origin for the browser, so no CORS and the SameSite=Strict cookie works.
      // changeOrigin must stay false: the backend compares Origin with Host.
      '/api': { target: process.env.API_TARGET ?? 'http://localhost:8080', changeOrigin: false },
    },
  },
  test: { environment: 'jsdom', restoreMocks: true, unstubGlobals: true },
})
