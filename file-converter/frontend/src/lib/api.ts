export type Target = 'pdf' | 'zip'

export interface Skipped {
  name: string
  reason: string
}

export interface Job {
  id: string
  target: Target
  status: 'queued' | 'working' | 'done' | 'failed'
  progress: number
  message: string
  skipped: Skipped[]
  error: string | null
  file_count: number
  pages: number | null
  size: number
  download_name: string
}

export interface ServerConfig {
  max_upload_mb: number
  max_upload_bytes: number
  max_files: number
  file_ttl_minutes: number
  pdf_extensions: {
    image: string[]
    pdf: string[]
    document: string[]
    /** Groups of extensions that can never be PDF pages, e.g. { Videos: ['mp4', …] } */
    never: Record<string, string[]>
  }
}

/** An error with a message that can be shown to the user as is. */
export class FriendlyError extends Error {}

const OFFLINE =
  "We couldn't reach the server. Check your internet connection and try again."

function messageFrom(xhr: XMLHttpRequest, fallback: string): string {
  try {
    const body =
      xhr.responseType === 'blob' || xhr.responseType === 'arraybuffer'
        ? null
        : JSON.parse(xhr.responseText)
    if (body && typeof body.detail === 'string') return body.detail
  } catch {
    // Not JSON, e.g. an error page from a proxy in front of the app.
  }
  if (xhr.status === 413) return 'These files are too large to upload together. Remove a few and try again.'
  if (xhr.status === 0) return OFFLINE
  if (xhr.status >= 500) return 'The server ran into a problem. Please try again in a moment.'
  return fallback
}

async function blobMessage(blob: Blob, fallback: string): Promise<string> {
  try {
    const body = JSON.parse(await blob.text())
    if (typeof body.detail === 'string') return body.detail
  } catch {
    // ignore
  }
  return fallback
}

export async function getConfig(): Promise<ServerConfig> {
  const response = await fetch('/api/config')
  if (!response.ok) throw new FriendlyError('Could not load settings from the server.')
  return response.json()
}

/** Upload files and start a conversion. Reports upload progress from 0 to 1. */
export function startConversion(
  target: Target,
  files: File[],
  clientDate: string,
  onProgress: (fraction: number) => void,
): Promise<Job> {
  return new Promise((resolve, reject) => {
    const form = new FormData()
    form.append('client_date', clientDate)
    for (const file of files) form.append('files', file, file.name)

    const xhr = new XMLHttpRequest()
    xhr.open('POST', `/api/convert/${target}`)
    xhr.upload.onprogress = (event) => {
      if (event.lengthComputable) onProgress(event.loaded / event.total)
    }
    xhr.onload = () => {
      if (xhr.status === 202) {
        resolve(JSON.parse(xhr.responseText) as Job)
      } else {
        reject(new FriendlyError(messageFrom(xhr, 'The upload failed. Please try again.')))
      }
    }
    xhr.onerror = () => reject(new FriendlyError(OFFLINE))
    xhr.send(form)
  })
}

export async function getJob(id: string): Promise<Job> {
  let response: Response
  try {
    response = await fetch(`/api/jobs/${encodeURIComponent(id)}`, { cache: 'no-store' })
  } catch {
    throw new FriendlyError(OFFLINE)
  }
  if (!response.ok) {
    const fallback = 'This conversion has expired. Please convert again.'
    throw new FriendlyError(await blobMessage(await response.blob(), fallback))
  }
  return response.json()
}

/** Download the finished file. Reports progress from 0 to 1. */
export function downloadResult(id: string, onProgress: (fraction: number) => void): Promise<Blob> {
  return new Promise((resolve, reject) => {
    const xhr = new XMLHttpRequest()
    xhr.open('GET', `/api/jobs/${encodeURIComponent(id)}/download`)
    xhr.responseType = 'blob'
    xhr.onprogress = (event) => {
      if (event.lengthComputable) onProgress(event.loaded / event.total)
    }
    xhr.onload = async () => {
      if (xhr.status === 200) {
        resolve(xhr.response as Blob)
      } else {
        const fallback = 'The download failed. Please convert again.'
        reject(new FriendlyError(await blobMessage(xhr.response as Blob, fallback)))
      }
    }
    xhr.onerror = () => reject(new FriendlyError(OFFLINE))
    xhr.send()
  })
}

/** Save a blob to the user's device under the given name. */
export function saveBlob(url: string, name: string): void {
  const link = document.createElement('a')
  link.href = url
  link.download = name
  link.rel = 'noopener'
  document.body.appendChild(link)
  link.click()
  link.remove()
}
