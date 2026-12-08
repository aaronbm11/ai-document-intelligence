import type { MouseEvent } from 'react'

/**
 * Manejador que ignora la segunda pulsación de un doble clic (`detail` cuenta las seguidas; con el teclado es 0). La marca de
 * la subida en curso no basta: si el envío falla al instante, ya está libre cuando llega la segunda.
 */
export function singleClick(action: () => void) {
  return (event: MouseEvent) => {
    if (event.detail <= 1) {
      action()
    }
  }
}
