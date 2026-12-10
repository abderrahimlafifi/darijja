import type { ServerConfig } from './api'

export interface Item {
  id: string
  file: File
  /** Object URL for a thumbnail, for images the browser can show. */
  preview?: string
}

export type PdfFit = 'image' | 'pdf' | 'document' | 'never' | 'unknown'

let nextId = 0

/** crypto.randomUUID needs HTTPS, and the app may run on plain HTTP on a LAN. */
export function newId(): string {
  nextId += 1
  return `file-${Date.now().toString(36)}-${nextId}`
}

const PREVIEWABLE = new Set(['image/jpeg', 'image/png', 'image/gif', 'image/webp', 'image/bmp', 'image/avif'])

export function makeItem(file: File): Item {
  return {
    id: newId(),
    file,
    preview: PREVIEWABLE.has(file.type) ? URL.createObjectURL(file) : undefined,
  }
}

export function releaseItem(item: Item): void {
  if (item.preview) URL.revokeObjectURL(item.preview)
}

export function sameFile(a: File, b: File): boolean {
  return a.name === b.name && a.size === b.size && a.lastModified === b.lastModified
}

export function extensionOf(name: string): string {
  const dot = name.lastIndexOf('.')
  return dot > 0 ? name.slice(dot + 1).toLowerCase() : ''
}

/** Why a file can never be a PDF page, or null if it might be. */
export function neverInPdf(file: File, config: ServerConfig | null): string | null {
  if (!config) return null
  const ext = extensionOf(file.name)
  for (const [label, extensions] of Object.entries(config.pdf_extensions.never)) {
    if (extensions.includes(ext)) return `${label} can't be shown as pages.`
  }
  return null
}

/** How a file will go into a PDF. The server makes the final call. */
export function pdfFit(file: File, config: ServerConfig | null): PdfFit {
  const ext = extensionOf(file.name)
  if (config) {
    const rules = config.pdf_extensions
    if (rules.pdf.includes(ext)) return 'pdf'
    if (rules.image.includes(ext)) return 'image'
    if (rules.document.includes(ext)) return 'document'
    if (neverInPdf(file, config)) return 'never'
  }
  if (file.type === 'application/pdf') return 'pdf'
  if (file.type.startsWith('image/')) return 'image'
  // The server looks inside files it doesn't recognize by name.
  return 'unknown'
}

export function typeLabel(file: File): string {
  const ext = extensionOf(file.name)
  if (ext) return ext.toUpperCase()
  if (file.type) return file.type.split('/')[1]?.toUpperCase() ?? 'FILE'
  return 'FILE'
}

/** Files from a drop, leaving out folders (browsers list them as empty files). */
export function droppedFiles(data: DataTransfer): { files: File[]; folders: number } {
  const files: File[] = []
  let folders = 0
  const items = Array.from(data.items ?? [])
  if (items.length && typeof items[0].webkitGetAsEntry === 'function') {
    for (const item of items) {
      if (item.kind !== 'file') continue
      if (item.webkitGetAsEntry()?.isDirectory) {
        folders += 1
        continue
      }
      const file = item.getAsFile()
      if (file) files.push(file)
    }
    return { files, folders }
  }
  return { files: Array.from(data.files), folders }
}
