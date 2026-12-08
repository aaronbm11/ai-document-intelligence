import { screen, waitFor, within } from '@testing-library/react'
import { describe, expect, test } from 'vitest'
import type { DocumentList, DocumentListItem } from '@/api/schemas'
import { contractJson } from '@/test/contract'
import { fakeApi, heldResponse, jsonResponse } from '@/test/fakeApi'
import { currentUrl, renderApp } from '@/test/renderApp'
import { setWideScreen } from '@/test/setup'

const contractList = contractJson<DocumentList>('list.json')

/** Documento de la lista: `factura.pdf` del contrato, con los cambios del test. */
function item(changes: Partial<DocumentListItem>): DocumentListItem {
  const invoice = contractList.items.find(({ fileName }) => fileName === 'factura.pdf')
  if (!invoice) {
    throw new Error('list.json no tiene factura.pdf')
  }
  return { ...invoice, ...changes }
}

function listOf(items: DocumentListItem[], totalItems = items.length): DocumentList {
  return { items, page: 0, size: 20, totalItems }
}

const currentFilter = () =>
  within(screen.getByRole('navigation', { name: 'Filtrar por revisión' }))
    .getAllByRole('link')
    .filter((link) => link.getAttribute('aria-current') === 'page')
    .map((link) => link.textContent)

const noDocumentTexts = { fileName: null, documentType: null, llm: { calls: [] } }

// Spec: web-document-list / Requirement: Datos de cada documento / Scenario: Documentos distintos
describe('documentos distintos', () => {
  const documents = listOf([
    item({}),
    item({
      ...noDocumentTexts,
      id: '2',
      status: 'NEEDS_REVIEW',
      reviewStatus: 'PENDING',
      outcome: 'NO_TEXT',
    }),
  ])

  test.each([
    { screenName: 'tabla', wide: true, role: 'row', first: 1 },
    { screenName: 'fichas', wide: false, role: 'listitem', first: 0 },
  ])('$screenName', async ({ wide, role, first }) => {
    setWideScreen(wide)
    fakeApi(() => jsonResponse(documents))

    renderApp('/documents')

    await screen.findByText('factura.pdf')
    const list = screen.getByRole(wide ? 'table' : 'list', { name: 'Documentos' })
    const rows = wide ? within(list).getAllByRole(role) : Array.from(list.children)
    expect(rows).toHaveLength(documents.items.length + first)
    for (const text of [
      'factura.pdf',
      'Factura',
      '1 pág.',
      'Datos coherentes',
      'Revisión opcional',
      'claude-haiku-5-5',
      'claude-opus-5-5',
      '1 dic 2026',
    ]) {
      expect(rows[first]).toHaveTextContent(text)
    }
    for (const text of ['Sin nombre', 'Sin tipo', 'Necesita revisión', 'Pendiente', 'Sin IA']) {
      expect(rows[first + 1]).toHaveTextContent(text)
    }
  })

  test('cada estado lleva un icono propio', async () => {
    fakeApi(() => jsonResponse(contractList))

    renderApp('/documents')

    const icons = await Promise.all(
      ['Revisión opcional', 'Pendiente', 'Aprobado', 'Rechazado', 'Datos coherentes'].map(
        async (text) => (await screen.findByText(text)).querySelector('svg')?.innerHTML,
      ),
    )
    expect(icons).not.toContain(undefined)
    expect(new Set(icons).size).toBe(icons.length)
  })
})

// Spec: web-document-list / Requirement: Filtro por estado de revisión / Scenario: Filtrar y compartir la URL
test('filtrar y compartir la URL', async () => {
  const api = fakeApi(() => jsonResponse(contractList))
  const { user, unmount } = renderApp('/documents?page=2')
  await screen.findByText('blanco.pdf')

  await user.click(screen.getByRole('link', { name: 'Pendientes' }))

  expect(currentUrl()).toBe('/documents?reviewStatus=PENDING')
  expect(api.requests.at(-1)).toMatchObject({
    method: 'GET',
    path: '/api/documents?reviewStatus=PENDING&page=0&size=20',
  })
  unmount()
  renderApp('/documents?reviewStatus=PENDING')
  expect(currentFilter()).toEqual(['Pendientes'])
  await screen.findByText('blanco.pdf')
})

// Spec: web-document-list / Requirement: Filtro por estado de revisión / Scenario: Parámetros no válidos en la URL
test('parámetros no válidos en la URL', async () => {
  const api = fakeApi(() => jsonResponse(contractList))

  renderApp('/documents?reviewStatus=pending&page=-3')

  await screen.findByText('blanco.pdf')
  expect(api.requests.map(({ path }) => path)).toEqual(['/api/documents?page=0&size=20'])
  expect(currentFilter()).toEqual(['Todos'])
})

// Spec: web-document-list / Requirement: Paginación / Scenario: Segunda página
test('segunda página', async () => {
  const api = fakeApi(() => jsonResponse(listOf(contractList.items, 45)))
  const { user } = renderApp('/documents')
  expect(await screen.findByText('45 documentos')).toBeVisible()
  expect(screen.getByText('1 de 3')).toBeVisible()
  expect(screen.getByRole('button', { name: 'Anterior' })).toHaveAttribute('aria-disabled', 'true')

  await user.click(screen.getByRole('button', { name: 'Anterior' }))
  expect(currentUrl()).toBe('/documents')
  await user.click(screen.getByRole('button', { name: 'Siguiente' }))

  expect(currentUrl()).toBe('/documents?page=2')
  expect(api.requests.at(-1)?.path).toBe('/api/documents?page=1&size=20')
  expect(await screen.findByText('2 de 3')).toBeVisible()
})

// Spec: web-document-list / Requirement: Paginación / Scenario: Página que ya no existe
test('página que ya no existe', async () => {
  const api = fakeApi(() => jsonResponse({ ...listOf([], 1), page: 5 }))

  renderApp('/documents?page=6')

  expect(await screen.findByText('Esta página no tiene documentos')).toBeVisible()
  expect(api.requests.at(-1)?.path).toBe('/api/documents?page=5&size=20')
  expect(screen.getByRole('link', { name: 'Ir a la primera página' })).toHaveAttribute('href', '/documents')
})

// Spec: web-document-list / Requirement: Paginación / Scenario: Página por encima del máximo de la API
test.each([
  { page: '100001', sent: '100000' },
  { page: '100002', sent: '0' },
  { page: '99999999999', sent: '0' },
  { page: '2.5', sent: '0' },
])('página $page', async ({ page, sent }) => {
  const api = fakeApi(() => jsonResponse(contractList))

  renderApp(`/documents?page=${page}`)

  await screen.findByText('blanco.pdf')
  expect(api.requests.map((request) => request.path)).toEqual([`/api/documents?page=${sent}&size=20`])
})

// Spec: web-document-list / Requirement: Lista vacía y carga / Scenario: Dos vacíos distintos
test.each([
  { path: '/documents', text: 'Aún no hay documentos', link: 'Subir el primero', to: '/' },
  {
    path: '/documents?reviewStatus=REJECTED',
    text: 'Ningún documento con este estado',
    link: 'Ver todos',
    to: '/documents',
  },
])('vacío de $path', async ({ path, text, link, to }) => {
  fakeApi(() => jsonResponse(listOf([])))

  renderApp(path)

  expect(await screen.findByText(text)).toBeVisible()
  expect(screen.getByRole('link', { name: link })).toHaveAttribute('href', to)
})

test('mientras carga se anuncia y después desaparece', async () => {
  const held = heldResponse()
  fakeApi(() => held.promise)

  renderApp('/documents')

  expect(screen.getByRole('status')).toHaveTextContent('Cargando los documentos…')
  held.release(jsonResponse(contractList))
  await screen.findByText('blanco.pdf')
  expect(screen.queryByRole('status')).not.toBeInTheDocument()
})

// Spec: web-document-list / Requirement: Lista vacía y carga / Scenario: Cambio de página sin saltos
test('cambio de página sin saltos', async () => {
  const second = heldResponse()
  fakeApi(({ path }) =>
    path.includes('page=0') ? jsonResponse(listOf([item({ fileName: 'primera.pdf' })], 45)) : second.promise,
  )
  const { user } = renderApp('/documents')
  await screen.findByText('primera.pdf')

  await user.click(screen.getByRole('button', { name: 'Siguiente' }))

  expect(screen.getByText('primera.pdf').closest('[aria-busy]')).toHaveAttribute('aria-busy', 'true')
  second.release(jsonResponse(listOf([item({ fileName: 'segunda.pdf' })], 45)))
  const shown = await screen.findByText('segunda.pdf')
  expect(shown.closest('[aria-busy]')).toHaveAttribute('aria-busy', 'false')
  expect(screen.queryByText('primera.pdf')).not.toBeInTheDocument()
})

// Spec: web-app / Requirement: Errores de la API / Scenario: Servidor parado
test.each([
  {
    name: '502 con HTML',
    failure: () => new Response('<html><h1>502 Bad Gateway</h1></html>', { status: 502 }),
  },
  { name: 'error de red', failure: () => Promise.reject(new TypeError('Failed to fetch')) },
])('servidor parado: $name', async ({ failure }) => {
  const api = fakeApi(failure)
  const { user } = renderApp('/documents')
  expect(await screen.findByText('No se puede contactar con el servidor.')).toBeVisible()
  expect(document.body).not.toHaveTextContent('Bad Gateway')
  expect(api.requests).toHaveLength(1)

  api.respond(() => jsonResponse(contractList))
  await user.click(screen.getByRole('button', { name: 'Reintentar' }))

  expect(await screen.findByText('blanco.pdf')).toBeVisible()
  await waitFor(() => expect(screen.queryByRole('alert')).not.toBeInTheDocument())
})
