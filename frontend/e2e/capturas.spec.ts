import { expect, type Page } from '@playwright/test'
import { blankPdf, deliveryNotePdf, doubtfulInvoicePdf, invoicePdf, unknownPdf } from './pdfs'
import { currentStep, test, uploadWithApi } from './web'

/** Capturas para mirar la web, en `e2e/capturas/`, fuera de git. Solo con `scripts/e2e.sh --grep @capturas`. */
const formats = [
  { name: 'escritorio-es-claro', width: 1440, height: 900, language: 'es', colorScheme: 'light' },
  { name: 'escritorio-es-oscuro', width: 1440, height: 900, language: 'es', colorScheme: 'dark' },
  { name: 'escritorio-en-claro', width: 1440, height: 900, language: 'en', colorScheme: 'light' },
  { name: 'movil-es-claro', width: 390, height: 844, language: 'es', colorScheme: 'light' },
] as const

const texts = {
  es: {
    process: 'Procesar documento',
    name: 'Tu nombre',
    approve: 'Aprobar',
    reason: 'Motivo',
    correct: 'Corregir Total',
    total: '181,50',
    remove: 'Borrar Línea 1',
    reasonText: 'El papel está mal sumado',
  },
  en: {
    process: 'Process document',
    name: 'Your name',
    approve: 'Approve',
    reason: 'Reason',
    correct: 'Correct Total',
    total: '181.50',
    remove: 'Delete Line 1',
    reasonText: 'The paper adds up wrong',
  },
}

/** Documentos para que la lista tenga de todo. */
test.beforeAll(async ({ playwright, baseURL }) => {
  test.setTimeout(120_000)
  const request = await playwright.request.newContext(baseURL ? { baseURL } : {})
  const review = async (id: string, action: string, data: object) => {
    const response = await request.post(`/api/documents/${id}/review/${action}`, { data })
    expect(response.status()).toBe(200)
  }
  const approved = await uploadWithApi(request, 'levante-octubre.pdf', await invoicePdf())
  await review(approved.id, 'approval', { version: 0, reviewer: 'Ana López' })
  const rejected = await uploadWithApi(request, 'escaneo-vacio.pdf', await blankPdf())
  await review(rejected.id, 'rejection', { version: 0, reviewer: 'Ana López', reason: 'Está en blanco' })
  await uploadWithApi(request, 'albaran-0457.pdf', await deliveryNotePdf())
  await uploadWithApi(request, 'levante-noviembre.pdf', await invoicePdf())
  await request.dispose()
})

for (const { name: format, width, height, language, colorScheme } of formats) {
  test(`capturas ${format}`, { tag: '@capturas' }, async ({ page, request }) => {
    test.setTimeout(120_000)
    const t = texts[language]
    const button = (name: string) => page.getByRole('button', { name, exact: true })
    let count = 0
    const shoot = async (name: string) => {
      // Los subrayados y las entradas terminan antes de medio segundo.
      await page.waitForTimeout(700)
      const number = String(++count).padStart(2, '0')
      await page.screenshot({ path: `${import.meta.dirname}/capturas/${format}/${number}-${name}.png` })
    }
    const choose = async (file: string, buffer: Buffer) => {
      await page.goto('/')
      await page.locator('input[type=file]').setInputFiles({ name: file, mimeType: 'application/pdf', buffer })
      await expect(button(t.process)).toBeVisible()
    }
    await page.setViewportSize({ width, height })
    await page.emulateMedia({ colorScheme })
    await page.addInitScript((value) => localStorage.setItem('docintel.lang', value), language)

    await page.goto('/')
    await shoot('subida')
    await choose('factura.pdf', await invoicePdf())
    await shoot('fichero-elegido')
    await button(t.process).click()
    await expect(page.locator('[data-step=CLASSIFICATION]')).toBeVisible()
    await shoot('clasificacion')
    await expect(currentStep(page)).toHaveAttribute('data-step', 'EXTRACTION')
    await shoot('extraccion')
    await expect(page.locator('[data-slot=result]')).toBeVisible()
    await page.waitForTimeout(1500)
    await shoot('resultado')
    await choose('condiciones.pdf', await unknownPdf())
    await button(t.process).click()
    await expect(page.locator('[data-slot=result]')).toBeVisible()
    await shoot('error')

    const { id } = await uploadWithApi(request, 'levante-dudosa.pdf', await doubtfulInvoicePdf())
    await page.goto('/documents')
    await expect(page.locator(`a[href="/documents/${id}"]`).first()).toBeVisible()
    await shoot('lista')

    await openDetail(page, id)
    await page.locator('[data-field=total]').getByRole('button').first().click()
    await expect(page.locator('[data-slot=highlight]').first()).toBeVisible()
    await shoot('detalle-con-evidencia')

    await openDetail(page, id)
    await button(t.remove).click()
    await button(t.correct).click()
    await page.locator('[data-field=total] input').fill(t.total)
    await shoot('borrador')

    page.once('dialog', (dialog) => void dialog.accept())
    await openDetail(page, id)
    await page.getByLabel(t.name).fill('Ana López')
    await button(t.approve).click()
    await page.getByLabel(t.reason).fill(t.reasonText)
    await shoot('aprobacion')
  })
}

async function openDetail(page: Page, id: string) {
  await page.goto(`/documents/${id}`)
  await expect(page.locator('[data-field=total]')).toBeVisible()
}
