// @vitest-environment node
import { fileURLToPath } from 'node:url'
import { loadConfigFromFile } from 'vite'
import { expect, test, vi } from 'vitest'

async function loadServer() {
  const path = fileURLToPath(new URL('./vite.config.ts', import.meta.url))
  const loaded = await loadConfigFromFile({ command: 'serve', mode: 'development' }, path)
  return loaded?.config.server
}

// Spec: web-app / Requirement: Servidor de desarrollo / Scenario: Destino del proxy
test.each([
  { api: undefined, target: 'http://127.0.0.1:8080' },
  { api: 'http://127.0.0.1:18080', target: 'http://127.0.0.1:18080' },
])('con DOCINTEL_API $api, /api va a $target', async ({ api, target }) => {
  vi.stubEnv('DOCINTEL_API', api)

  const server = await loadServer()

  expect(server?.host).toBe('127.0.0.1')
  expect(server?.proxy).toEqual({ '/api': target })
})
