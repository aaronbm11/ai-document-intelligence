import { defineConfig, devices } from '@playwright/test'

/** Solo se usa desde `scripts/e2e.sh`, que arranca antes «la web real» en este puerto y comprueba que el LLM es el falso. */
export default defineConfig({
  testDir: '.',
  testMatch: '*.spec.ts',
  outputDir: '../test-results',
  // Todos los tests comparten la base de datos y el LLM falso.
  workers: 1,
  // Las capturas no comprueban nada: solo se hacen al pedirlas, con `scripts/e2e.sh --grep @capturas`.
  ...(process.argv.some((argument) => argument.includes('@capturas')) ? {} : { grepInvert: /@capturas/ }),
  forbidOnly: Boolean(process.env.CI),
  reporter: [['list']],
  use: {
    baseURL: 'http://127.0.0.1:28081',
    locale: 'es-ES',
    timezoneId: 'Europe/Madrid',
    colorScheme: 'light',
    trace: 'retain-on-failure',
  },
  projects: [
    { name: 'chromium', use: devices['Desktop Chrome'] },
    { name: 'firefox', use: devices['Desktop Firefox'], grep: /@firefox/ },
  ],
})
