import { readFileSync } from 'node:fs'
import { describe, expect, test } from 'vitest'

/**
 * Contrastes de la paleta (add-web-ui, decisión 11). Los colores salen de index.css: si alguien cambia uno y el par baja de su
 * mínimo, falla. Mínimos de WCAG 2.x: 4,5 para texto y 3 para contornos de controles y foco.
 */
const css = readFileSync(`${import.meta.dirname}/index.css`, 'utf8')
const root = /:root\s*\{([^}]*)\}/.exec(css)?.[1] ?? ''

/** Valor de un token en un tema, o `null` si en ese tema no existe. */
function token(name: string, theme: 'light' | 'dark'): string | null {
  const value = new RegExp(`--${name}:\\s*([^;]+);`).exec(root)?.[1]?.trim()
  expect(value, name).toBeDefined()
  const pair = /^light-dark\(\s*([^,]+),\s*([^)]+)\)$/.exec(value ?? '')
  const chosen = (pair ? pair[theme === 'light' ? 1 : 2] : value)?.trim() ?? ''
  return /^#[0-9a-f]{6}$/i.test(chosen) ? chosen : null
}

function luminance(hex: string): number {
  const [r = 0, g = 0, b = 0] = [1, 3, 5].map((start) => {
    const channel = Number.parseInt(hex.slice(start, start + 2), 16) / 255
    return channel <= 0.040_45 ? channel / 12.92 : ((channel + 0.055) / 1.055) ** 2.4
  })
  return 0.2126 * r + 0.7152 * g + 0.0722 * b
}

function contrast(a: string, b: string): number {
  const [light, dark] = [luminance(a), luminance(b)].toSorted((x, y) => y - x) as [number, number]
  return (light + 0.05) / (dark + 0.05)
}

const text = 4.5
const outline = 3
/** Los pares de la tabla de la decisión 11: delante, detrás y mínimo. */
const pairs: [string, string, number][] = [
  ...['background', 'card', 'muted'].flatMap((back): [string, string, number][] => [
    ['foreground', back, text],
    ['muted-foreground', back, text],
    ['primary', back, text],
    ['input', back, outline],
    ['marker-edge', back, outline],
  ]),
  ['primary-foreground', 'primary', text],
  ['marker-foreground', 'marker', text],
  ...['ok', 'warn', 'destructive', 'info'].flatMap((state): [string, string, number][] => [
    [state, `${state}-surface`, text],
    [state, 'card', text],
  ]),
]

describe.each(['light', 'dark'] as const)('contrastes en %s', (theme) => {
  test.each(pairs)('%s sobre %s', (front, back, minimum) => {
    const foreground = token(front, theme)
    const background = token(back, theme)
    expect(background, back).not.toBeNull()
    if (foreground === null) {
      // El filo del rotulador solo existe en claro.
      expect([front, theme]).toEqual(['marker-edge', 'dark'])
      return
    }
    expect(contrast(foreground, background ?? '')).toBeGreaterThanOrEqual(minimum)
  })
})

test('el mínimo de la paleta es el del borde sobre el hundido claro', () => {
  const value = contrast(token('input', 'light') ?? '', token('muted', 'light') ?? '')
  expect(value).toBeCloseTo(3.6, 2)
})
