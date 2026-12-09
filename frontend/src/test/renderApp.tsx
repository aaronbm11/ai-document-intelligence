import { render } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { StrictMode } from 'react'
import { onTestFinished } from 'vitest'
import { App, createRouter } from '@/app/App'

/** «La web de prueba»: la aplicación entera en jsdom, abierta en esa ruta. */
export function renderApp(path: string, { strict = false } = {}) {
  window.history.replaceState(null, '', path)
  const router = createRouter()
  onTestFinished(() => router.dispose())
  return {
    // Como «Todos los archivos» en el diálogo del sistema: `accept` es solo una sugerencia.
    user: userEvent.setup({ applyAccept: false }),
    ...render(<App router={router} />, { wrapper: strict ? StrictMode : undefined }),
  }
}

export function currentUrl(): string {
  return window.location.pathname + window.location.search
}
