import '@testing-library/jest-dom/vitest'
import { cleanup } from '@testing-library/react'
import { afterEach, beforeEach, vi } from 'vitest'

// En las pruebas de Node no hay página.
if (typeof window !== 'undefined') {
  beforeEach(() => {
    vi.stubGlobal('scrollTo', vi.fn())
    // jsdom tampoco mide: todo tiene anchura 0.
    vi.stubGlobal(
      'ResizeObserver',
      class {
        observe() {}
        disconnect() {}
      },
    )
    setWideScreen(true)
    setBrowserLanguages(['es-ES', 'es'])
  })

  afterEach(() => {
    cleanup()
    localStorage.clear()
    delete document.documentElement.dataset.theme
  })
}

/** jsdom no tiene `matchMedia`. Responde a las consultas de anchura mínima: escritorio, o un teléfono de 360 px. */
export function setWideScreen(wide: boolean) {
  vi.stubGlobal('matchMedia', (query: string) => ({
    matches: wide && query.includes('min-width'),
    media: query,
    addEventListener: () => {},
    removeEventListener: () => {},
  }))
}

export function setBrowserLanguages(languages: string[]) {
  vi.spyOn(navigator, 'languages', 'get').mockReturnValue(languages)
}
