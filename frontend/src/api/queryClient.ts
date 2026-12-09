import { QueryClient } from '@tanstack/react-query'

/**
 * La API está en la propia máquina, así que nada espera a que haya Internet, y nada se repite solo: para leer hay un botón
 * «Reintentar», y repetir una acción podría pisar una revisión. Solo la lista se recarga al volver a la ventana o a la red.
 */
export function createQueryClient() {
  return new QueryClient({
    defaultOptions: {
      queries: { networkMode: 'always', retry: false, refetchOnWindowFocus: false, refetchOnReconnect: false },
      mutations: { networkMode: 'always', retry: false },
    },
  })
}
