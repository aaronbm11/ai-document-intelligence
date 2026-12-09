import { cn } from 'cn'
import { useEffect, useRef } from 'react'
import { Outlet, useLocation, useMatch, useNavigationType } from 'react-router'
import { UploadAnnouncer } from '@/features/upload/UploadAnnouncer'
import { useI18n } from '@/i18n'
import { Header } from './Header'

export function Layout() {
  const { t } = useI18n()
  const main = useRef<HTMLElement>(null)
  useNavigationEffects(main)
  // El detalle es una mesa de trabajo: usa todo el ancho y, en escritorio, justo el alto de la ventana.
  const workspace = useMatch('/documents/:id') !== null

  return (
    <div className={cn('flex min-h-dvh flex-col', workspace && 'lg:h-dvh')}>
      <a
        href="#contenido"
        className="sr-only z-50 rounded-md bg-primary px-4 py-3 text-primary-foreground focus:not-sr-only focus:absolute focus:top-2 focus:left-2"
      >
        {t('app.skip')}
      </a>
      <UploadAnnouncer />
      <Header wide={workspace} />
      <main
        id="contenido"
        ref={main}
        className={cn(
          'mx-auto flex w-full grow flex-col px-4 sm:px-6',
          workspace ? 'max-w-[110rem] py-3 lg:min-h-0 lg:pb-5' : 'max-w-6xl py-8 sm:py-10',
        )}
      >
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
