import { normalizeAssetUrl } from './format.js'

const IMAGE_LINE_RE = /^!\[([^\]]*)\]\(([^)]+)\)$/
const UNSAFE_SCHEME_RE = /^(javascript|vbscript|data):/i

export function parseArticleContent(text) {
  if (typeof text !== 'string' || !text) return []
  const lines = text.split(/\r?\n/)
  const blocks = []
  let listItems = null

  function flushList() {
    if (listItems && listItems.length) {
      blocks.push({ type: 'list', items: listItems })
    }
    listItems = null
  }

  for (const rawLine of lines) {
    const line = rawLine.trim()
    if (!line) {
      flushList()
      continue
    }

    if (line.startsWith('- ')) {
      const item = line.slice(2).trim()
      if (item) {
        if (!listItems) listItems = []
        listItems.push(item)
      }
      continue
    }

    flushList()

    if (line.startsWith('## ')) {
      const heading = line.slice(3).trim()
      if (heading) {
        blocks.push({ type: 'heading', text: heading })
      }
      continue
    }

    if (line.startsWith('> ')) {
      const quote = line.slice(2).trim()
      if (quote) {
        blocks.push({ type: 'quote', text: quote })
      }
      continue
    }

    const imageMatch = line.match(IMAGE_LINE_RE)
    if (imageMatch) {
      const alt = imageMatch[1].trim()
      const rawSrc = imageMatch[2].trim()
      if (rawSrc && !UNSAFE_SCHEME_RE.test(rawSrc)) {
        blocks.push({
          type: 'image',
          alt,
          src: normalizeAssetUrl(rawSrc)
        })
        continue
      }
    }

    blocks.push({ type: 'paragraph', text: line })
  }

  flushList()
  return blocks
}
