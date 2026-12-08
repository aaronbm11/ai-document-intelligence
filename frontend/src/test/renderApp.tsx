import { render } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { onTestFinished } from 'vitest'
import { App, createRouter } from '@/app/App'

/** «La web de prueba»: la aplicación entera en jsdom, abierta en esa ruta. */
export function renderApp(path: string) {
  window.history.replaceState(null, '', path)
  const router = createRouter()
  onTestFinished(() => router.dispose())
  return { user: userEvent.setup(), ...render(<App router={router} />) }
}

export function currentUrl(): string {
  return window.location.pathname + window.location.search
}
