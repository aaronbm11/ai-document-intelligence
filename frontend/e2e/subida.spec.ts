import { expect, type Page } from '@playwright/test'
import { invoicePdf, threePageInvoicePdf } from './pdfs'
import { currentStep, highlightsOver, processPdf, test, uniqueReference } from './web'

const sheet = (page: Page) => page.locator('[data-slot=sheet]')
const result = (page: Page) => page.locator('[data-slot=result]')

// Spec: web-upload / Requirement: Pasos reales en el tique / Scenario: Eventos en directo a través del servidor web
test('eventos en directo a través del servidor web', async ({ page }) => {
  await processPdf(page, 'tres.pdf', await threePageInvoicePdf())

  await expect(currentStep(page)).toContainText('Decidiendo qué documento es', { timeout: 15_000 })
  await expect(result(page)).toHaveCount(0)
  await expect(currentStep(page)).toContainText('Extrayendo los datos')
  await expect(result(page)).toHaveCount(0)

  await expect(result(page)).toContainText('Factura')
  await expect(page.getByRole('list', { name: 'Pasos del procesado' })).toContainText('Reconociendo texto · página 2 de 3')
  await expect(page.locator('[data-step=OCR]')).toHaveCount(1)
})

// Spec: web-upload / Requirement: Salir durante el procesado / Scenario: Recargar a mitad
test('recargar a mitad', async ({ page }) => {
  const name = `recargada-${uniqueReference()}.pdf`
  const pdf = await invoicePdf()
  await processPdf(page, name, pdf)
  await expect(currentStep(page)).toContainText('Decidiendo qué documento es')

  await page.reload()

  await expect(async () => {
    await page.goto('/documents')
    await expect(page.getByRole('link', { name })).toBeVisible({ timeout: 1000 })
  }).toPass({ timeout: 15_000 })
  await processPdf(page, name, pdf)
  await expect(result(page)).toContainText('Ya estaba guardado. No se ha vuelto a usar la IA.')
})

// Spec: web-upload / Requirement: Páginas del PDF en la pantalla de carga / Scenario: Citas reales al terminar
test('citas reales al terminar', async ({ page }) => {
  await processPdf(page, 'factura.pdf', await invoicePdf())

  for (const step of ['Decidiendo qué documento es', 'Extrayendo los datos']) {
    await expect(currentStep(page)).toContainText(step)
    await expect(sheet(page).locator('[data-slot=pdf-page]')).toHaveAttribute('data-page', '1')
    await expect(sheet(page).locator('[data-slot=highlight]')).toHaveCount(0)
  }

  await expect(result(page)).toContainText('Datos coherentes')
  // Cada subrayado crece de izquierda a derecha: cuenta cuando ya ha llegado a su sitio.
  await expect.poll(() => highlightsOver(sheet(page), 'TOTAL 181,50')).toBe(1)
})

// Spec: web-upload / Requirement: Páginas del PDF en la pantalla de carga / Scenario: PDF dañado
test('PDF dañado', async ({ page }) => {
  await processPdf(page, 'roto.pdf', Buffer.concat([Buffer.from('%PDF-1.7\n'), Buffer.alloc(1000)]))

  await expect(result(page).getByRole('heading')).toHaveText('PDF ilegible')
  await expect(result(page).getByRole('paragraph')).not.toBeEmpty()
  await expect(sheet(page).locator('[data-slot=silhouette]')).toBeVisible()
})

// Spec: web-app / Requirement: Accesibilidad / Scenario: Movimiento reducido
test('movimiento reducido', async ({ page }) => {
  const endless = () =>
    page.evaluate(
      () => document.getAnimations().filter((animation) => animation.effect?.getTiming().iterations === Infinity).length,
    )
  const pdf = await invoicePdf()
  // Sin la preferencia sí hay bucles: así se sabe que la comprobación los ve.
  await processPdf(page, 'factura.pdf', pdf)
  await expect(currentStep(page)).toContainText('Decidiendo qué documento es')
  expect(await endless()).toBeGreaterThan(0)

  await page.emulateMedia({ reducedMotion: 'reduce' })
  await processPdf(page, 'factura.pdf', await invoicePdf())
  for (const step of ['Decidiendo qué documento es', 'Extrayendo los datos']) {
    await expect(currentStep(page)).toContainText(step)
    expect(await endless()).toBe(0)
    const running = currentStep(page).getByText('En curso')
    await expect(running).toBeVisible()
    // Escrito en la línea, y no solo para los lectores de pantalla.
    expect((await running.boundingBox())?.width).toBeGreaterThan(20)
  }
  await expect(result(page)).toBeVisible()
})
