/** Trozo de uno de los textos de la página: del carácter `start` al `end`, sin incluirlo. */
export interface TextSlice {
  index: number
  start: number
  end: number
}

/** Textos sin espacios y en minúsculas, con el sitio del que sale cada carácter. */
function squash(texts: readonly string[]) {
  let text = ''
  const origins: TextSlice[] = []
  texts.forEach((source, index) => {
    let start = 0
    for (const character of source) {
      const end = start + character.length
      if (!/\s/.test(character)) {
        // En minúsculas, un carácter puede ocupar más de uno.
        const lower = character.toLowerCase()
        text += lower
        for (let unit = 0; unit < lower.length; unit++) {
          origins.push({ index, start, end })
        }
      }
      start = end
    }
  })
  return { text, origins }
}

/**
 * Busca una cita en los textos de una página, sin distinguir mayúsculas ni espacios: PDFBox, que es quien la comprobó, no
 * los separa igual que pdf.js. Devuelve todas las apariciones, cada una con los trozos de texto que abarca.
 */
export function findQuote(texts: readonly string[], quote: string): TextSlice[][] {
  const page = squash(texts)
  const { text: wanted } = squash([quote])
  const matches: TextSlice[][] = []
  if (wanted === '') {
    return matches
  }
  for (let at = page.text.indexOf(wanted); at !== -1; at = page.text.indexOf(wanted, at + wanted.length)) {
    const slices: TextSlice[] = []
    for (const origin of page.origins.slice(at, at + wanted.length)) {
      const last = slices.at(-1)
      if (last?.index === origin.index) {
        last.end = origin.end
      } else {
        slices.push({ ...origin })
      }
    }
    matches.push(slices)
  }
  return matches
}
