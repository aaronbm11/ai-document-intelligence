import { useEffect, useState } from 'react'

/** Milisegundos desde `since`, al día mientras no haya `until`. Los contadores no se anuncian. */
export function useElapsed(since: number, until: number | null): number {
  const [now, setNow] = useState(() => performance.now())
  const running = until === null

  useEffect(() => {
    if (!running) {
      return undefined
    }
    const timer = setInterval(() => setNow(performance.now()), 200)
    return () => clearInterval(timer)
  }, [running])

  return Math.max(0, (until ?? now) - since)
}
