import { useEffect, useRef } from 'react'
import { Outlet, useLocation, useNavigationType } from 'react-router'
import { useI18n } from '@/i18n'
import { Header } from './Header'

export function Layout() {
  const { t } = useI18n()
  const main = useRef<HTMLElement>(null)
  useNavigationEffects(main)

  return (
    <div className="flex min-h-dvh flex-col">
      <a
        href="#contenido"
        className="sr-only z-50 rounded-md bg-primary px-4 py-3 text-primary-foreground focus:not-sr-only focus:absolute focus:top-2 focus:left-2"
      >
        {t('app.skip')}
      </a>
      <Header />
      <main id="contenido" ref={main} className="mx-auto w-full max-w-6xl grow px-4 py-8 sm:px-6 sm:py-10">
        <Outlet />
      </main>
    </div>
  )
}

/**
 * Al cambiar de ruta, el foco va al encabezado principal, para que un lector de pantalla anuncie la pantalla nueva. Al
 * cambiar también de filtro o de página, la ventana vuelve arriba; con Atrás, la coloca el navegador. No se usa
 * `ScrollRestoration` porque guarda datos en `sessionStorage`.
 */
function useNavigationEffects(main: React.RefObject<HTMLElement | null>) {
  const { pathname, search } = useLocation()
  const navigation = useNavigationType()
  const previous = useRef({ pathname, search })

  useEffect(() => {
    const changedPath = previous.current.pathname !== pathname
    const changed = changedPath || previous.current.search !== search
    previous.current = { pathname, search }
    // Una redirección (REPLACE) al abrir la web no es un cambio de pantalla.
    if (!changed || navigation === 'REPLACE') {
      return
    }
    if (navigation === 'PUSH') {
      window.scrollTo(0, 0)
    }
    if (changedPath) {
      main.current?.querySelector('h1')?.focus({ preventScroll: true })
    }
  }, [pathname, search, navigation, main])
}
