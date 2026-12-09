import { fileURLToPath } from 'node:url'
import tailwindcss from '@tailwindcss/vite'
import react from '@vitejs/plugin-react'
import { defineConfig } from 'vitest/config'

export default defineConfig(() => ({
  plugins: [react(), tailwindcss()],
  resolve: { alias: { '@': fileURLToPath(new URL('./src', import.meta.url)) } },
  server: {
    host: '127.0.0.1',
    // Con la demo en marcha, el 8080 es la API con tus datos y tu clave. DOCINTEL_API apunta a otro backend.
    proxy: { '/api': process.env.DOCINTEL_API || 'http://127.0.0.1:8080' },
  },
  // Sin ficheros incrustados como data: la CSP solo admite fuentes del propio origen.
  build: { assetsInlineLimit: 0 },
  test: {
    environment: 'jsdom',
    include: ['src/**/*.test.{ts,tsx}', 'e2e/*.test.ts', 'vite.config.test.ts'],
    setupFiles: ['src/test/setup.ts'],
    restoreMocks: true,
    unstubEnvs: true,
    unstubGlobals: true,
  },
}))
