import { type APIRequestContext, expect, type Page } from '@playwright/test'
import { doubtfulInvoicePdf, twoLineInvoicePdf } from './pdfs'
import { processPdf, test, uniqueReference, uploadWithApi } from './web'

const button = (page: Page, name: string) => page.getByRole('button', { name, exact: true })

async function correct(page: Page, name: string, text: string) {
  await button(page, `Corregir ${name}`).click()
  await page.getByRole('textbox', { name, exact: true }).fill(text)
}

async function savedReview(request: APIRequestContext, id: string) {
  const { review } = await (await request.get(`/api/documents/${id}`)).json()
  return {
    status: review.status,
    version: review.version,
    total: review.extraction.fields.total.value,
    currency: review.extraction.fields.currency.value,
    lines: review.extraction.fields.lines.length,
  }
}

// Spec: web-review / Requirement: Revisión completa contra el backend real / Scenario: De la subida a la aprobación
// Spec: web-app / Requirement: Sin terceros ni datos guardados en el navegador / Scenario: Peticiones y almacenamiento del recorrido completo
test('de la subida a la aprobación, sin terceros', { tag: '@firefox' }, async ({ page, request, baseURL }) => {
  const origins = new Set<string>()
  const messages: string[] = []
  page.on('request', (sent) => origins.add(new URL(sent.url()).origin))
  page.on('console', (message) => {
    if (message.type() === 'error' || /content.security.policy/i.test(message.text())) {
      messages.push(message.text())
    }
  })
  const name = `revisada-${uniqueReference()}.pdf`
  await processPdf(page, name, await doubtfulInvoicePdf())
  await page.getByRole('link', { name: 'Revisar documento' }).click()
  await expect(page.getByRole('heading', { level: 1 })).toHaveText(name)
  const id = new URL(page.url()).pathname.split('/').at(-1) ?? ''
  const total = page.locator('[data-field=total]')
  await expect(total).toContainText('180,00')
  await total.getByRole('button', { name: /^pág\. 1/ }).click()
  await expect(page.locator('[data-slot=highlight]').first()).toBeVisible()

  await correct(page, 'Total', '181,50')
  await button(page, 'Borrar Línea 2').click()
  await expect(page.getByText('2 cambios sin guardar')).toBeVisible()
  await button(page, 'Deshacer el borrado de Línea 2').click()
  await expect(page.getByText('1 cambio sin guardar')).toBeVisible()
  await page.getByLabel('Tu nombre').fill('Ana López')
  await page.getByLabel('Recordar mi nombre en este navegador').check()
  await button(page, 'Guardar').click()
  await expect(total).toContainText('Corregido a mano')
  expect(await savedReview(request, id)).toMatchObject({ status: 'PENDING', version: 1 })

  await button(page, 'Aprobar').click()
  await page.getByRole('alertdialog').getByRole('button', { name: 'Aprobar' }).click()
  await expect(page.getByRole('region', { name: 'Aprobado' })).toContainText('Ana López')
  expect(await savedReview(request, id)).toMatchObject({ status: 'APPROVED', version: 2, total: '181.50', lines: 2 })

  await page.getByRole('link', { name: 'Documentos', exact: true }).first().click()
  await page.getByRole('link', { name: 'Aprobados' }).or(page.getByRole('button', { name: 'Aprobados' })).click()
  await expect(page).toHaveURL(/reviewStatus=APPROVED/)
  await expect(page.getByRole('link', { name })).toBeVisible()

  await button(page, 'EN, English').click()
  expect([...origins]).toEqual([baseURL])
  expect(messages).toEqual([])
  const stored = await page.evaluate(async () => ({
    local: Object.keys(localStorage).toSorted(),
    session: sessionStorage.length,
    databases: (await indexedDB.databases()).length,
    cookies: document.cookie,
  }))
  expect(stored).toEqual({ local: ['docintel.lang', 'docintel.reviewer'], session: 0, databases: 0, cookies: '' })
  expect(await page.context().cookies()).toEqual([])
})

// Spec: web-review / Requirement: Revisión completa contra el backend real / Scenario: Dos ventanas a la vez
test('dos ventanas a la vez', async ({ page, context, request }) => {
  const { id } = await uploadWithApi(request, 'dudosa.pdf', await doubtfulInvoicePdf())
  const second = await context.newPage()
  for (const [window, reviewer] of [[page, 'Ana López'], [second, 'Luis Gil']] as const) {
    await window.goto(`/documents/${id}`)
    await window.getByLabel('Tu nombre').fill(reviewer)
  }

  await correct(page, 'Moneda', 'EUR')
  await button(page, 'Guardar').click()
  await expect(page.getByText('Cambios guardados.')).toBeVisible()

  await correct(second, 'Total', '181,50')
  await button(second, 'Guardar').click()
  await expect(second.getByText(/^Otra persona ha revisado este documento\./)).toBeVisible()
  await expect(second.locator('[data-field=currency]')).toContainText('EUR')
  expect(await savedReview(request, id)).toMatchObject({ version: 1, total: '180.00' })
  await button(second, 'Guardar').click()
  await expect(second.getByText('Cambios guardados.')).toBeVisible()

  expect(await savedReview(request, id)).toMatchObject({ version: 2, currency: 'EUR', total: '181.50' })
})

test('una fecha a medias no se guarda', { tag: '@firefox' }, async ({ page, request }) => {
  const { id } = await uploadWithApi(request, 'fecha.pdf', await doubtfulInvoicePdf())
  await page.goto(`/documents/${id}`)
  await button(page, 'Corregir Vencimiento').click()
  const date = page.locator('[data-field=dueDate] input')
  await expect(date).toBeFocused()

  await page.keyboard.type('27')
  await expect(page.getByText('La fecha está incompleta.')).toBeVisible()
  await expect(page.getByText('1 cambio sin guardar')).toBeVisible()

  await date.fill('2026-12-27')
  await expect(page.getByText('La fecha está incompleta.')).toBeHidden()
  await expect(page.getByText('1 cambio sin guardar')).toBeVisible()
})

// En navegadores de verdad, que borran los saltos de un control, y con la API, que rechaza los caracteres no admitidos.
// Spec: web-review / Requirement: Textos extraídos de varios renglones / Scenario: Corregir una dirección de dos renglones
// Spec: web-review / Requirement: Textos extraídos de varios renglones / Scenario: Confirmar un valor con caracteres de control
test('corregir y confirmar direcciones de dos renglones', { tag: '@firefox' }, async ({ page, request }) => {
  const { id } = await uploadWithApi(request, 'direcciones.pdf', await twoLineInvoicePdf())
  const extracted = await (await request.get(`/api/documents/${id}`)).json()
  expect(extracted.review.extraction.fields.issuer.address.value).toBe('C/ Mayor 1\n28001 Madrid')
  await page.goto(`/documents/${id}`)

  const issuer = page.locator('[data-field="issuer.address"]')
  await issuer.getByRole('button', { name: /^Corregir/ }).click()
  await expect(issuer.locator('input')).toHaveValue('C/ Mayor 1 28001 Madrid')
  await page.keyboard.press('End')
  await expect(page.getByText(/sin guardar$/)).toHaveCount(0)
  await page.keyboard.type(' (España)')
  await page.locator('[data-field="recipient.address"]').getByRole('button', { name: /^Confirmar valor/ }).click()
  await expect(page.getByText('Se guardará C/ Sol 4 46001 Valencia')).toBeVisible()
  await expect(page.getByText('2 cambios sin guardar')).toBeVisible()
  await page.getByLabel('Tu nombre').fill('Ana López')
  await button(page, 'Guardar').click()
  await expect(page.getByText('Cambios guardados.')).toBeVisible()

  const { review } = await (await request.get(`/api/documents/${id}`)).json()
  expect(review.extraction.fields.issuer.address.value).toBe('C/ Mayor 1 28001 Madrid (España)')
  expect(review.extraction.fields.recipient.address.value).toBe('C/ Sol 4 46001 Valencia')
})
