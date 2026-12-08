// Pone el tema y el idioma antes del primer pintado. Es un fichero aparte porque la CSP no admite scripts en el HTML.
// Las mismas reglas están en src/app/preferences.ts; un test comprueba que coinciden.
;(function () {
  function stored(key) {
    try {
      return localStorage.getItem(key)
    } catch {
      return null
    }
  }
  var root = document.documentElement
  var theme = stored('docintel.theme')
  if (theme === 'light' || theme === 'dark') {
    root.dataset.theme = theme
  }
  var languages = [stored('docintel.lang')].concat(navigator.languages || [])
  for (var i = 0; i < languages.length; i++) {
    var match = /^(es|en)(-|$)/i.exec(languages[i] || '')
    if (match) {
      root.lang = match[1].toLowerCase()
      return
    }
  }
  root.lang = 'es'
})()
