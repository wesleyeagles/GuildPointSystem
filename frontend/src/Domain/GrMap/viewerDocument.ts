export const VIEWER_FILES = ['index.html', 'three.min.js', 'geometry.js', 'data.js', 'navigation.js', 'routes-ui.js', 'interior.js', 'structures.js', 'structure-controls.js'] as const

export function viewerDocument(files: Record<string, string>): string {
  const doc = new DOMParser().parseFromString(files['index.html'], 'text/html')
  for (const script of doc.querySelectorAll('script[src]')) {
    const name = script.getAttribute('src')!
    if (!VIEWER_FILES.some(f => f === name) || !Object.hasOwn(files, name)) throw new Error('Arquivo do visualizador inválido')
    script.removeAttribute('src')
    script.textContent = files[name].replace(/<\/script/gi, '<\\/script')
  }
  const csp = doc.createElement('meta')
  csp.httpEquiv = 'Content-Security-Policy'
  csp.content = "default-src 'none'; script-src 'unsafe-inline'; style-src 'unsafe-inline'; img-src data:; connect-src 'none'; form-action 'none'; base-uri 'none'"
  doc.head.prepend(csp)
  return '<!doctype html>' + doc.documentElement.outerHTML
}
