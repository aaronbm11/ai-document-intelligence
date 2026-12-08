import { randomUUID } from 'node:crypto'
import { type APIRequestContext, test as base, expect } from '@playwright/test'

/** `test` de «la web real»: falla si la página se salta la CSP o lanza un error. */
export const test = base.extend<{ cleanPage: void }>({
  cleanPage: [
    async ({ page }, use) => {
      const problems: string[] = []
      page.on('pageerror', (error) => problems.push(String(error)))
      page.on('console', (message) => {
        if (/content.security.policy/i.test(message.text())) {
          problems.push(message.text())
        }
      })
      await use()
      expect(problems).toEqual([])
    },
    { auto: true },
  ],
})

/** Sube un PDF con la API, a través del servidor web, y devuelve la respuesta. */
export async function uploadWithApi(request: APIRequestContext, name: string, pdf: Buffer) {
  const response = await request.post('/api/documents', {
    headers: { Accept: 'application/json' },
    multipart: { file: { name, mimeType: 'application/pdf', buffer: pdf } },
  })
  expect(response.status(), await response.text()).toBe(201)
  return (await response.json()) as { id: string; status: string; outcome: string; documentType: string | null }
}

/** Trozo de texto distinto en cada llamada, para que dos PDF iguales a la vista no sean duplicados. */
export function uniqueReference(): string {
  return randomUUID().slice(0, 8)
}
