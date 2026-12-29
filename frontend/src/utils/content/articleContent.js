import { normalizeAssetUrl } from '../core/format.js'

const IMAGE_LINE_RE = /^!\[([^\]]*)\]\(([^)]+)\)$/
const UNSAFE_SCHEME_RE = /^(javascript|vbscript|data):/i
const HEADING_RE = /^(#{1,6})\s*(.*)$/
const UNORDERED_LIST_RE = /^[-*•]\s+(.+)$/
const ORDERED_LIST_RE = /^\d+[.)、]\s+(.+)$/
const HR_RE = /^(?:[-*_]\s*){3,}$/

/** 清洗行内残留的孤立 Markdown 标记，并将 **加粗** / `行内代码` 拆成安全片段供模板渲染。 */
export function parseInlineSegments(text) {
  const cleaned = String(text || '')
    .replace(/^\s*#{1,6}\s*/g, '')
    .replace(/(^|\s)#{2,6}\s+/g, '$1')
  if (!cleaned) return []

  const segments = []
  const tokenRe = /(\*\*([^*]+)\*\*|__([^_]+)__|`([^`]+)`)/g
  let lastIndex = 0
  let match

  while ((match = tokenRe.exec(cleaned)) !== null) {
    if (match.index > lastIndex) {
      segments.push({ type: 'text', text: cleaned.slice(lastIndex, match.index) })
    }
    if (match[2] || match[3]) {
      segments.push({ type: 'strong', text: (match[2] || match[3]).trim() })
    } else if (match[4]) {
      segments.push({ type: 'code', text: match[4] })
    }
    lastIndex = tokenRe.lastIndex
  }

  if (lastIndex < cleaned.length) {
    segments.push({ type: 'text', text: cleaned.slice(lastIndex) })
  }

  return segments.map((seg) => ({
    ...seg,
    text: seg.text.replace(/\*\*/g, '')
  }))
}

export function parseArticleContent(text) {
  if (typeof text !== 'string' || !text) return []
  const lines = text.split(/\r?\n/)
  const blocks = []
  let listItems = null
  let listOrdered = false

  function flushList() {
    if (listItems && listItems.length) {
      blocks.push({ type: listOrdered ? 'ordered-list' : 'list', items: listItems })
    }
    listItems = null
    listOrdered = false
  }

  for (const rawLine of lines) {
    const line = rawLine.trim()
    if (!line || HR_RE.test(line)) {
      flushList()
      continue
    }

    const unorderedMatch = line.match(UNORDERED_LIST_RE)
    if (unorderedMatch) {
      if (listItems && listOrdered) flushList()
      const item = unorderedMatch[1].trim()
      if (item) {
        if (!listItems) {
          listItems = []
          listOrdered = false
        }
        listItems.push(parseInlineSegments(item))
      }
      continue
    }

    const orderedMatch = line.match(ORDERED_LIST_RE)
    if (orderedMatch) {
      if (listItems && !listOrdered) flushList()
      const item = orderedMatch[1].trim()
      if (item) {
        if (!listItems) {
          listItems = []
          listOrdered = true
        }
        listItems.push(parseInlineSegments(item))
      }
      continue
    }

    flushList()

    // 兼容所有级别 # ~ ######（无论是否带空格），彻底避免页面出现裸露的 ## 符号
    const headingMatch = line.match(HEADING_RE)
    if (headingMatch) {
      const level = headingMatch[1].length
      const heading = headingMatch[2].replace(/\s*#+\s*$/, '').replace(/\*\*/g, '').trim()
      if (heading) {
        blocks.push({ type: level >= 3 ? 'subheading' : 'heading', text: heading })
      }
      continue
    }

    if (line.startsWith('>')) {
      const quote = line.replace(/^>+\s*/, '').trim()
      if (quote) {
        blocks.push({ type: 'quote', segments: parseInlineSegments(quote) })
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

    blocks.push({ type: 'paragraph', segments: parseInlineSegments(line) })
  }

  flushList()
  return blocks
}
