import { expect, type Page } from '@playwright/test'
import { HTML_ISSUER } from './llm-falso'
import { htmlIssuerInvoicePdf, invoicePdf, scannedInvoicePdf, threePageInvoicePdf, wrongPageInvoicePdf } from './pdfs'
import { highlightsOver, test, uploadWithApi } from './web'

const viewer = (page: Page) => page.getByRole('region', { name: 'PDF original' })
const field = (page: Page, path: string) => page.locator(`[data-field="${path}"]`)
const evidence = (page: Page, path: string) => field(page, path).getByRole('button', { name: /^pág\. / })
const drawnPage = (page: Page, number: number) => viewer(page).locator(`[data-slot=pdf-page][data-page="${number}"]`)
const highlights = (page: Page) => viewer(page).locator('[data-slot=highlight]')

// Spec: web-review / Requirement: PDF junto a los datos / Scenario: Escritorio y teléfono
test('escritorio y teléfono', async ({ page, request }) => {
  const { id } = await uploadWithApi(request, 'factura.pdf', await invoicePdf())

  await page.setViewportSize({ width: 1280, height: 800 })
  await page.goto(`/documents/${id}`)
  await expect(field(page, 'number')).toContainText('F-2026/001')
  await expect(field(page, 'number')).toBeInViewport()
  await expect(drawnPage(page, 1)).toBeInViewport()

  await page.setViewportSize({ width: 360, height: 640 })
  await page.reload()
  await expect(field(page, 'number')).toBeVisible()
  await expect(viewer(page)).toBeHidden()
  await page.getByRole('tab', { name: 'PDF' }).click()
  await expect(drawnPage(page, 1)).toBeInViewport()
  await expect(field(page, 'number')).toBeHidden()
})

// Spec: web-review / Requirement: PDF junto a los datos / Scenario: Recorrer un PDF de 3 páginas
test('recorrer un PDF de 3 páginas', async ({ page, request }) => {
  const { id } = await uploadWithApi(request, 'tres.pdf', await threePageInvoicePdf())
  await page.goto(`/documents/${id}`)
  const next = viewer(page).getByRole('button', { name: 'Página siguiente' })
  await expect(viewer(page)).toContainText('1 de 3')

  await next.click()
  await next.click()

  await expect(viewer(page)).toContainText('3 de 3')
  await expect(drawnPage(page, 3).locator('.pdf-text')).toContainText('Condiciones de venta')
  await expect(drawnPage(page, 3).locator('.pdf-text')).not.toContainText('FACTURA')
  await expect(next).toBeDisabled()
})

// Spec: web-review / Requirement: PDF junto a los datos / Scenario: PDF que no llega
test('PDF que no llega', async ({ page, request }) => {
  const { id } = await uploadWithApi(request, 'factura.pdf', await invoicePdf())
  await page.route('**/content', (route) => route.fulfill({ status: 502, body: 'Bad Gateway' }))

  await page.goto(`/documents/${id}`)

  await expect(viewer(page)).toContainText('No se puede mostrar el PDF')
  for (const [path, value] of [['number', 'F-2026/001'], ['issuer.name', 'Suministros Levante SL'], ['total', '181,50']] as const) {
    await expect(field(page, path)).toContainText(value)
  }
  await expect(field(page, 'lines[1].description')).toContainText('Tuercas M6')

  await page.unroute('**/content')
  await viewer(page).getByRole('button', { name: 'Reintentar' }).click()
  await expect(drawnPage(page, 1)).toBeVisible()
})

// Spec: web-review / Requirement: Ir a la evidencia / Scenario: Cita señalada sobre el PDF
test('cita señalada sobre el PDF', { tag: '@firefox' }, async ({ page, request }) => {
  const { id } = await uploadWithApi(request, 'factura.pdf', await invoicePdf())
  await page.goto(`/documents/${id}`)

  await evidence(page, 'total').click()

  expect(await highlightsOver(viewer(page), 'TOTAL 181,50')).toBe(1)
  expect(await highlightsOver(viewer(page), 'Base imponible')).toBe(0)
  await expect(highlights(page)).toBeInViewport()
})

// Spec: web-review / Requirement: Ir a la evidencia / Scenario: Ida y vuelta en el teléfono
test('ida y vuelta en el teléfono', async ({ page, request }) => {
  await page.setViewportSize({ width: 360, height: 640 })
  const { id } = await uploadWithApi(request, 'factura.pdf', await invoicePdf())
  await page.goto(`/documents/${id}`)

  await evidence(page, 'total').click()
  expect(await highlightsOver(viewer(page), 'TOTAL 181,50')).toBe(1)
  await expect(highlights(page)).toBeInViewport()
  await expect(field(page, 'total')).toBeHidden()

  await page.getByRole('button', { name: 'Volver al campo' }).click()
  await expect(viewer(page)).toBeHidden()
  await expect(evidence(page, 'total')).toBeFocused()
  await expect(evidence(page, 'total')).toBeInViewport()
})

// Spec: web-review / Requirement: Cita que no se puede señalar / Scenario: Página escaneada
test('página escaneada', async ({ page, request }) => {
  const { id } = await uploadWithApi(request, 'escaneada.pdf', await scannedInvoicePdf())
  await page.goto(`/documents/${id}`)

  await evidence(page, 'number').click()

  await expect(viewer(page)).toContainText('No se puede señalar la cita en esta página.')
  await expect(viewer(page)).toContainText('FACTURA Nº F-2026/001')
  await expect(highlights(page)).toHaveCount(0)
})

// Spec: web-review / Requirement: Cita que no se puede señalar / Scenario: Página inexistente
test('página inexistente', async ({ page, request }) => {
  const { id } = await uploadWithApi(request, 'pagina-9.pdf', await wrongPageInvoicePdf())
  await page.goto(`/documents/${id}`)
  await expect(field(page, 'number')).toHaveAttribute('data-state', 'unsupported')

  await evidence(page, 'number').click()

  await expect(viewer(page)).toContainText('El PDF no tiene página 9.')
  await expect(viewer(page)).toContainText('1 de 1')
  await expect(highlights(page)).toHaveCount(0)
})

// Spec: web-app / Requirement: Contenido que no es de confianza / Scenario: HTML dentro de una factura
test('HTML dentro de una factura', async ({ page, request }) => {
  const { id } = await uploadWithApi(request, '<b>factura.pdf', await htmlIssuerInvoicePdf())
  const expectOnlyText = async () => {
    await expect(page.locator('img[src=x]')).toHaveCount(0)
    expect(await page.evaluate('window.__xss')).toBeUndefined()
  }

  await page.goto('/documents')
  const row = page.getByRole('row').filter({ has: page.locator(`a[href="/documents/${id}"]`) })
  await expect(row).toContainText('<b>factura.pdf')
  await expectOnlyText()

  await row.getByRole('link').click()
  await expect(page.getByRole('heading', { level: 1 })).toHaveText('<b>factura.pdf')
  await expect(field(page, 'issuer.name')).toContainText(HTML_ISSUER)
  await evidence(page, 'issuer.name').click()
  await expect(highlights(page).first()).toBeVisible()
  await expectOnlyText()
})
