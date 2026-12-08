import { randomUUID } from 'node:crypto'
import { type APIRequestContext, test as base, expect, type Locator, type Page } from '@playwright/test'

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

/** Abre la subida, elige un PDF y lo envía. */
export async function processPdf(page: Page, name: string, pdf: Buffer) {
  await page.goto('/')
  await page.locator('input[type=file]').setInputFiles({ name, mimeType: 'application/pdf', buffer: pdf })
  await page.getByRole('button', { name: 'Procesar documento' }).click()
}

/** Línea en curso del tique. */
export const currentStep = (page: Page) => page.locator('[aria-current=step]')

/** Subrayados que se solapan con el texto, según la capa de texto del PDF. Espera a que haya alguno. */
export async function highlightsOver(container: Locator, text: string): Promise<number> {
  await expect(container.locator('[data-slot=highlight]').first()).toBeVisible()
  return container.evaluate((element, wanted) => {
    const texts = [...element.querySelectorAll('.pdf-text-content span')].filter((span) => span.textContent.includes(wanted))
    if (texts.length === 0) {
      throw new Error(`La página no tiene el texto «${wanted}»`)
    }
    return [...element.querySelectorAll('[data-slot=highlight]')].filter((highlight) => {
      const a = highlight.getBoundingClientRect()
      return texts.some((span) => {
        const b = span.getBoundingClientRect()
        const width = Math.min(a.right, b.right) - Math.max(a.left, b.left)
        const height = Math.min(a.bottom, b.bottom) - Math.max(a.top, b.top)
        // Dos renglones seguidos pueden rozarse: solaparse es cubrir al menos la mitad de la altura.
        return width > 1 && height > b.height / 2
      })
    }).length
  }, text)
}
