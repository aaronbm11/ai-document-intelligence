import { useCallback, useSyncExternalStore } from 'react'

/** Desde aquí caben la tabla de la lista y, en el detalle, el PDF junto a los datos. */
export const WIDE_SCREEN = '(min-width: 64rem)'

/** ¿Se cumple ahora la consulta de medios? Se actualiza al cambiar la ventana. */
export function useMediaQuery(query: string): boolean {
  const subscribe = useCallback(
    (onChange: () => void) => {
      const list = window.matchMedia(query)
      list.addEventListener('change', onChange)
      return () => list.removeEventListener('change', onChange)
    },
    [query],
  )
  return useSyncExternalStore(subscribe, () => window.matchMedia(query).matches)
}
