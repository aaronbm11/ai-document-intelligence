import type { MouseEvent } from 'react'

/**
 * Manejador de un botón que envía algo. Ignora la segunda pulsación de un doble clic (`detail` cuenta las seguidas; con el
 * teclado es 0). Una marca de envío en curso no basta: si falla al instante, ya está libre cuando llega la segunda.
 */
export function singleClick(action: () => void) {
  return (event: MouseEvent) => {
    if (event.detail <= 1) {
      action()
    }
  }
}
