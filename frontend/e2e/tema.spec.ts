import { expect, type Page } from '@playwright/test'
import { test } from './web'

const LIGHT = 'rgb(237, 241, 240)'
const DARK = 'rgb(12, 20, 19)'

const background = (page: Page) => page.evaluate(() => getComputedStyle(document.body).backgroundColor)

// Spec: web-app / Requirement: Tema claro y oscuro / Scenario: Tema recordado
test('tema recordado', { tag: '@firefox' }, async ({ page }) => {
  // Anota el fondo en cada fotograma desde el primero: el navegador no pinta nada hasta tener los estilos.
  await page.addInitScript(() => {
    const colors: string[] = []
    Object.assign(window, { backgrounds: colors })
    const record = () => {
      if (document.body) {
        colors.push(getComputedStyle(document.body).backgroundColor)
      }
      requestAnimationFrame(record)
    }
    requestAnimationFrame(record)
  })
  await page.goto('/')
  expect(await background(page)).toBe(LIGHT)

  await page.getByRole('button', { name: 'Tema: Sistema' }).click()
  await page.getByRole('menuitemradio', { name: 'Oscuro' }).click()
  expect(await background(page)).toBe(DARK)
  await page.reload()

  await expect(page.getByRole('button', { name: 'Tema: Oscuro' })).toBeVisible()
  const painted = await page.evaluate(() => (window as unknown as { backgrounds: string[] }).backgrounds)
  expect(painted.length).toBeGreaterThan(0)
  expect(new Set(painted)).toEqual(new Set([DARK]))
})
