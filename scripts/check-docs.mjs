import { readFileSync, readdirSync, existsSync } from 'node:fs'
import { dirname, resolve, relative, extname } from 'node:path'
import { fileURLToPath } from 'node:url'

const root = resolve(dirname(fileURLToPath(import.meta.url)), '..')
const errors = []
function walk(dir) {
  return readdirSync(dir, { withFileTypes: true }).flatMap(entry => {
    const path = resolve(dir, entry.name)
    return entry.isDirectory() ? walk(path) : extname(path) === '.md' ? [path] : []
  })
}
const files = [resolve(root, 'README.md'), ...walk(resolve(root, 'docs')), ...walk(resolve(root, 'doc'))]
let links = 0
for (const file of files) {
  const label = relative(root, file)
  const content = readFileSync(file, 'utf8').replaceAll('\r\n', '\n')
  const front = content.match(/^---\n([\s\S]*?)\n---\n/)
  if (!front) { errors.push(`${label}: missing front matter`); continue }
  for (const key of ['title', 'type', 'status', 'owner', 'tags', 'related', 'updated']) {
    if (!new RegExp(`^${key}: .+`, 'm').test(front[1])) errors.push(`${label}: missing ${key}`)
  }
  if (!/^status: (draft|active|deprecated|archived)$/m.test(front[1])) errors.push(`${label}: invalid status`)
  // Historical bodies and the supplied guide remain verbatim, including example/old links.
  if (/^status: archived$/m.test(front[1])) continue
  let fenced = false
  const body = content.slice(front[0].length).split('\n').filter(line => {
    if (/^\s*(`{3,}|~{3,})/.test(line)) { fenced = !fenced; return false }
    return !fenced
  }).join('\n')
  for (const match of body.matchAll(/\[[^\]\n]*\]\(([^)\n]+)\)/g)) {
    let href = match[1].trim().replace(/^<|>$/g, '')
    if (/^(?:[a-z][\w+.-]*:|#|\/\/)/i.test(href)) continue
    href = href.split('#')[0]
    try { href = decodeURIComponent(href) } catch { errors.push(`${label}: invalid URL ${href}`); continue }
    if (!href) continue
    links++
    if (!existsSync(resolve(dirname(file), href))) errors.push(`${label}: broken link ${href}`)
  }
}
for (const name of readdirSync(resolve(root, 'docs'), { withFileTypes: true }).filter(e => e.isDirectory())) {
  if (!existsSync(resolve(root, 'docs', name.name, 'index.md'))) errors.push(`${name.name}: missing index.md`)
}
if (errors.length) {
  process.stderr.write(errors.join('\n') + '\n')
  process.exitCode = 1
} else {
  process.stdout.write(`Documentation OK: ${files.length} Markdown files, ${links} local links checked.\n`)
}
