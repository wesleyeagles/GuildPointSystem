// @vitest-environment jsdom
import { describe, expect, it } from 'vitest'
import { viewerDocument } from './viewerDocument'
describe('private viewer document', () => {
  it('embeds known assets without any network or token access', () => {
    const html = viewerDocument({ 'index.html': '<html><head></head><body><script src="data.js"></script></body></html>', 'data.js': 'const x="</script><img src=x>";' })
    expect(html).toContain("connect-src 'none'")
    expect(html).not.toContain('script src=')
    expect(html).toContain('<\\/script>')
    expect(html).not.toContain('Authorization')
    const dom = new DOMParser().parseFromString(html, 'text/html')
    expect(dom.querySelectorAll('script')).toHaveLength(1)
    expect(dom.querySelectorAll('img')).toHaveLength(0)
  })
  it('rejects missing or remote script references', () => {
    expect(() => viewerDocument({ 'index.html': '<script src="https://evil.invalid/x.js"></script>' })).toThrow()
    expect(() => viewerDocument({ 'index.html': '<script src="data.js"></script>' })).toThrow()
  })
})
