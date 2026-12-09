import { useCallback, useState } from 'react'

/** Anchura interior de un elemento, al día. Es 0 hasta medirlo y mientras está oculto. */
export function useElementWidth<T extends HTMLElement>(): [width: number, ref: (element: T | null) => (() => void) | undefined] {
  const [width, setWidth] = useState(0)
  const ref = useCallback((element: T | null) => {
    if (!element) {
      return undefined
    }
    const observer = new ResizeObserver(([entry]) => setWidth(Math.floor(entry?.contentRect.width ?? 0)))
    observer.observe(element)
    return () => observer.disconnect()
  }, [])
  return [width, ref]
}
