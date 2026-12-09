import { AxeBuilder } from '@axe-core/playwright'
import { expect, type Page } from '@playwright/test'
import { doubtfulInvoicePdf, invoicePdf, unknownPdf } from './pdfs'
import { currentStep, processPdf, test, uploadWithApi } from './web'

const button = (page: Page, name: string) => page.getByRole('button', { name, exact: true })
const result = (page: Page) => page.locator('[data-slot=result]')

async function expectAccessible(page: Page, screen: string) {
  const { violations } = await new AxeBuilder({ page })
    .withTags(['wcag2a', 'wcag2aa', 'wcag21a', 'wcag21aa', 'wcag22aa'])
    .analyze()
  const found = violations.map(({ id, nodes }) => `${id}: ${nodes.map(({ html }) => html).join(' ')}`)
  expect.soft(found, screen).toEqual([])
}

for (const colorScheme of ['light', 'dark'] as const) {
  // Spec: web-app / Requirement: Accesibilidad / Scenario: Sin infracciones automáticas
  test(`sin infracciones automáticas (${colorScheme})`, async ({ page, request }) => {
    test.slow()
    // Sin animaciones: a mitad de una, los colores no son los de verdad.
    await page.emulateMedia({ colorScheme, reducedMotion: 'reduce' })
    await page.goto('/')
    await expectAccessible(page, 'subida vacía')
    await page
      .locator('input[type=file]')
      .setInputFiles({ name: 'factura.pdf', mimeType: 'application/pdf', buffer: await invoicePdf() })
    await expect(button(page, 'Procesar documento')).toBeVisible()
    await expectAccessible(page, 'fichero elegido')
    await button(page, 'Procesar documento').click()
    await expect(currentStep(page)).toContainText('Decidiendo qué documento es')
    await expectAccessible(page, 'procesado en curso')
    await expect(result(page)).toContainText('Datos coherentes')
    await expectAccessible(page, 'procesado terminado')
    await processPdf(page, 'condiciones.pdf', await unknownPdf())
    await expect(result(page).getByRole('heading')).toBeVisible()
    await expectAccessible(page, 'procesado con error')

    const { id } = await uploadWithApi(request, 'dudosa.pdf', await doubtfulInvoicePdf())
    await page.goto('/documents')
    await expect(page.getByRole('link', { name: 'dudosa.pdf' }).first()).toBeVisible()
    await expectAccessible(page, 'lista')
    await page.goto(`/documents/${id}`)
    await expect(page.locator('.pdf-text-content span').first()).toBeAttached()
    await expectAccessible(page, 'detalle con incidencias')
    await button(page, 'Aprobar').click()
    await expect(page.getByRole('alertdialog')).toBeVisible()
    await expectAccessible(page, 'diálogo de aprobación')
    await page.keyboard.press('Escape')
    await button(page, 'Corregir Total').click()
    await expectAccessible(page, 'campo en edición')
    await page.getByRole('textbox', { name: 'Total', exact: true }).fill('1.234')
    await button(page, 'Añadir línea').click()
    await button(page, 'Borrar Línea 1').click()
    await expectAccessible(page, 'borrador con un error, una línea nueva y otra borrada')
  })
}

// Spec: web-app / Requirement: Accesibilidad / Scenario: Recorrido con el teclado
test('recorrido con el teclado', async ({ page, request }) => {
  test.slow()
  const { id } = await uploadWithApi(request, 'teclado.pdf', await doubtfulInvoicePdf())
  await page.goto('/documents')
  await expect(page.locator(`a[href="/documents/${id}"]`)).toBeVisible()

  /** Pulsa una tecla y comprueba que se ve dónde queda el foco. */
  async function press(key: string) {
    await page.keyboard.press(key)
    const focused = await page.evaluate(() => {
      const element = document.activeElement
      if (!element || element === document.body || element.hasAttribute('data-base-ui-focus-guard')) {
        return null
      }
      const { outlineStyle, outlineWidth, outlineColor } = getComputedStyle(element)
      return { html: element.outerHTML.slice(0, 200), outline: `${outlineStyle} ${outlineWidth}`, outlineColor }
    })
    if (focused) {
      expect(focused.outline, focused.html).toBe('solid 2px')
      expect(focused.outlineColor, focused.html).not.toMatch(/, 0\)$/)
    }
  }
  async function tabTo(selector: string, key = 'Tab') {
    for (let presses = 0; presses < 150; presses++) {
      if (await page.evaluate((wanted) => document.activeElement?.matches(wanted), selector)) {
        return
      }
      await press(key)
    }
    throw new Error(`Con ${key} no se llega a ${selector}`)
  }

  await tabTo(`a[href="/documents/${id}"]`)
  await press('Enter')
  await expect(page.getByRole('heading', { level: 1 })).toHaveText('teclado.pdf')

  await tabTo('[data-field=total] [data-action=correct]')
  await press('Enter')
  await expect(page.getByRole('textbox', { name: 'Total', exact: true })).toBeFocused()
  await page.keyboard.type('181,50')
  await expect(page.getByText('Se guardará 181,50')).toBeVisible()
  await tabTo('[data-control=reviewer]')
  await page.keyboard.type('Ana López')
  await tabTo('[data-slot=draft-bar] button:last-of-type')
  await press('Enter')
  await expect(page.getByText('Cambios guardados.')).toBeVisible()

  const approve = page.locator('[data-slot=review-panel]').getByRole('button', { name: 'Aprobar' })
  await expect(page.locator('[data-slot=review-panel]')).toBeFocused()
  await tabTo('[data-slot=review-panel] button:last-of-type')
  await expect(approve).toBeFocused()
  await press('Space')
  await expect(page.getByRole('alertdialog')).toBeVisible()
  await press('Escape')
  await expect(page.getByRole('alertdialog')).toBeHidden()
  await expect(approve).toBeFocused()

  await press('Enter')
  await expect(page.getByRole('alertdialog')).toBeVisible()
  // Hacia atrás desde el primer control: el foco da la vuelta sin salir del diálogo.
  await tabTo('[role=alertdialog] button:last-of-type', 'Shift+Tab')
  await press('Enter')
  await expect(page.getByRole('region', { name: 'Aprobado' })).toBeVisible()
  const { review } = await (await request.get(`/api/documents/${id}`)).json()
  expect(review).toMatchObject({ status: 'APPROVED', version: 2 })
})

// Spec: web-app / Requirement: Pantallas estrechas / Scenario: Teléfono de 360 px
test('teléfono de 360 px', async ({ page, request }) => {
  await page.setViewportSize({ width: 360, height: 640 })
  async function expectFits(screen: string, ...buttons: string[]) {
    expect(await page.evaluate(() => document.documentElement.scrollWidth), screen).toBeLessThanOrEqual(360)
    for (const name of buttons) {
      const box = await button(page, name).or(page.getByRole('link', { name, exact: true })).first().boundingBox()
      expect(box?.height, `${screen}: ${name}`).toBeGreaterThanOrEqual(44)
    }
  }

  await page.goto('/')
  await expectFits('subida', 'Elegir fichero')
  await page
    .locator('input[type=file]')
    .setInputFiles({ name: 'factura.pdf', mimeType: 'application/pdf', buffer: await invoicePdf() })
  await expectFits('fichero elegido', 'Procesar documento')
  await button(page, 'Procesar documento').click()
  await expect(currentStep(page)).toContainText('Extrayendo los datos')
  await expectFits('procesado')
  await expect(result(page)).toContainText('Datos coherentes')
  await expectFits('resultado', 'Revisar documento')

  const { id } = await uploadWithApi(request, 'dudosa.pdf', await doubtfulInvoicePdf())
  await page.goto('/documents')
  await expect(page.locator(`a[href="/documents/${id}"]`).first()).toBeVisible()
  await expectFits('lista')
  await page.goto(`/documents/${id}`)
  await expect(page.locator('[data-field=total]')).toBeVisible()
  await expectFits('detalle', 'Corregir Total', 'Borrar Línea 1', 'Añadir línea', 'Aprobar', 'Rechazar')

  await button(page, 'Corregir Total').click()
  await page.getByRole('textbox', { name: 'Total', exact: true }).fill('1.234')
  await button(page, 'Añadir línea').click()
  await expectFits('borrador', 'Descartar', 'Guardar')
  // Al faltar algo, el control que lo necesita queda a la vista, no debajo de la barra fija.
  await page.getByRole('textbox', { name: 'Total', exact: true }).fill('181,50')
  await button(page, 'Guardar').click()
  const name = page.getByLabel('Tu nombre')
  await expect(name).toBeFocused()
  const bar = await page.locator('[data-slot=draft-bar]').boundingBox()
  const box = await name.boundingBox()
  expect((box?.y ?? Infinity) + (box?.height ?? 0)).toBeLessThanOrEqual(bar?.y ?? 0)
})
