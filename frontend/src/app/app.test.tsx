import { readFileSync } from 'node:fs'
import { screen, waitFor } from '@testing-library/react'
import { describe, expect, test } from 'vitest'
import { contractJson } from '@/test/contract'
import { fakeApi, jsonResponse } from '@/test/fakeApi'
import { currentUrl, renderApp } from '@/test/renderApp'
import { setBrowserLanguages } from '@/test/setup'

const list = () => jsonResponse(contractJson('list.json'))
const boot = readFileSync(`${import.meta.dirname}/../../public/boot.js`, 'utf8')

/** Ejecuta `public/boot.js` como lo haría el navegador antes de cargar la aplicación. */
function runBoot() {
  // oxlint-disable-next-line typescript/no-implied-eval -- es el fichero del repositorio, no un texto de fuera.
  new Function(boot)()
}

// Spec: web-app / Requirement: Idioma de la interfaz / Scenario: Idioma inicial
describe('idioma inicial', () => {
  const cases = [
    { languages: ['en-GB', 'es'], expected: 'en' },
    { languages: ['fr-FR', 'en'], expected: 'en' },
    { languages: ['de-DE'], expected: 'es' },
  ]

  test.each(cases)('con $languages, $expected', async ({ languages, expected }) => {
    setBrowserLanguages(languages)
    const api = fakeApi(list)

    renderApp('/documents')

    await screen.findByText('blanco.pdf')
    expect(document.documentElement.lang).toBe(expected)
    expect(api.requests.map((request) => request.headers.get('Accept-Language'))).toEqual([expected])
  })

  test.each(cases)('boot.js elige el mismo con $languages', ({ languages, expected }) => {
    setBrowserLanguages(languages)

    runBoot()

    expect(document.documentElement.lang).toBe(expected)
  })
})

test('cambiar de idioma traduce la página, vuelve a pedir la lista y se recuerda', async () => {
  const api = fakeApi(list)
  const { user, unmount } = renderApp('/documents')
  await screen.findByText('blanco.pdf')

  await user.click(screen.getByRole('button', { name: 'English (EN)' }))

  expect(await screen.findByText('4 documents')).toBeVisible()
  expect(document.documentElement.lang).toBe('en')
  await waitFor(() => expect(api.requests.at(-1)?.headers.get('Accept-Language')).toBe('en'))
  unmount()
  renderApp('/documents')
  expect(await screen.findByText('4 documents')).toBeVisible()
  runBoot()
  expect(document.documentElement.lang).toBe('en')
})

test('elegir un tema lo aplica y lo recuerda, y el del sistema lo olvida', async () => {
  fakeApi(list)
  const { user } = renderApp('/documents')

  await user.click(screen.getByRole('button', { name: 'Tema: Sistema' }))
  await user.click(await screen.findByRole('menuitemradio', { name: 'Oscuro' }))

  expect(document.documentElement.dataset.theme).toBe('dark')
  delete document.documentElement.dataset.theme
  runBoot()
  expect(document.documentElement.dataset.theme).toBe('dark')

  await user.click(screen.getByRole('button', { name: 'Tema: Oscuro' }))
  await user.click(await screen.findByRole('menuitemradio', { name: 'Sistema' }))

  expect(document.documentElement.dataset.theme).toBeUndefined()
  expect(localStorage.getItem('docintel.theme')).toBeNull()
})

// Spec: web-app / Requirement: Rutas de la web / Scenario: Navegar y ruta desconocida
test('navegar y ruta desconocida', async () => {
  fakeApi(list)
  const { user } = renderApp('/no-existe')
  expect(screen.getByRole('heading', { level: 1 })).toHaveTextContent('Página no encontrada')

  await user.click(screen.getByRole('link', { name: 'Ver los documentos' }))

  expect(await screen.findByText('blanco.pdf')).toBeVisible()
  expect(currentUrl()).toBe('/documents')
  expect(document.title).toMatch(/^Documentos/)
  expect(screen.getByRole('heading', { level: 1 })).toHaveFocus()
})
