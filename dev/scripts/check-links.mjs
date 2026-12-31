#!/usr/bin/env node
// Checks the relative links (and #anchors) of the Markdown files given as arguments: every target must exist on disk,
// with the exact upper/lower case (GitHub is case-sensitive, Windows is not). No network and no dependencies, so
// external http(s) links are not checked. Exit code 1 and one line per broken link. Run by CI and by hand:
//   node scripts/check-links.mjs README.md ../README.md
import { existsSync, readdirSync, readFileSync, statSync } from 'node:fs'
import { dirname, join, resolve, sep } from 'node:path'

/** Fenced code blocks and inline code hold examples, not links. Line breaks stay, so line numbers stay right. */
function withoutCode(text) {
  const blank = (match) => match.replace(/[^\n]/g, ' ')
  return text.replace(/^( {0,3})(`{3,}|~{3,})[^\n]*\n[\s\S]*?^ {0,3}\2[^\n]*$/gm, blank).replace(/`[^`\n]+`/g, blank)
}

/** GitHub's heading anchors: lower case, punctuation removed, spaces to hyphens, repeated ones numbered. */
function anchors(text) {
  const seen = new Map()
  const result = new Set()
  const headings = text.replace(/^( {0,3})(`{3,}|~{3,})[^\n]*\n[\s\S]*?^ {0,3}\2[^\n]*$/gm, '')
  for (const [, heading] of headings.matchAll(/^ {0,3}#{1,6}\s+(.+?)\s*#*\s*$/gm)) {
    const slug = heading
      .replace(/!?\[([^\]]*)\]\([^)]*\)/g, '$1')
      .toLowerCase()
      .replace(/[^\p{L}\p{N}\s_-]/gu, '')
      .replace(/\s/g, '-')
    const count = seen.get(slug) ?? 0
    seen.set(slug, count + 1)
    result.add(count === 0 ? slug : `${slug}-${count}`)
  }
  return result
}

/** existsSync, but also comparing the case of every path segment. */
function existsExactly(path) {
  if (!existsSync(path)) return false
  const parent = dirname(path)
  if (parent === path) return true
  const name = path.slice(parent.endsWith(sep) ? parent.length : parent.length + 1)
  return readdirSync(parent).includes(name) && existsExactly(parent)
}

function brokenLinks(file) {
  const text = withoutCode(readFileSync(file, 'utf8'))
  const links = [
    ...text.matchAll(/\]\(\s*<?([^)\s>]+)>?(?:\s+"[^"]*")?\s*\)/g), // [text](target) and ![alt](target)
    ...text.matchAll(/^ {0,3}\[[^\]]+\]:\s*<?([^\s>]+)>?/gm), // [ref]: target
    ...text.matchAll(/<(?:a|img)\b[^>]*?\b(?:href|src)="([^"]+)"/g),
  ]
  const problems = []
  for (const link of links) {
    const target = link[1]
    if (/^[a-z][a-z0-9+.-]*:/i.test(target) || target.startsWith('//')) continue
    const line = text.slice(0, link.index).split('\n').length
    const [rawPath, anchor] = target.split('#', 2)
    const path = rawPath === '' ? resolve(file) : resolve(join(dirname(file), decodeURIComponent(rawPath)))
    if (!existsExactly(path)) {
      problems.push(`${file}:${line}: ${target} does not exist`)
    } else if (anchor && /\.md$/i.test(path) && statSync(path).isFile()
        && !anchors(readFileSync(path, 'utf8')).has(anchor)) {
      problems.push(`${file}:${line}: ${target} has no such heading`)
    }
  }
  return { count: links.length, problems }
}

const files = process.argv.slice(2)
if (files.length === 0) {
  console.error('usage: check-links.mjs <file.md>...')
  process.exit(2)
}
let failed = false
for (const file of files) {
  const { count, problems } = brokenLinks(file)
  problems.forEach((problem) => console.error(problem))
  failed ||= problems.length > 0
  console.log(`${file}: ${count} links, ${problems.length} broken`)
}
process.exit(failed ? 1 : 0)
