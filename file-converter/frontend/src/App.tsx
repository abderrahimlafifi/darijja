import { useCallback, useEffect, useLayoutEffect, useMemo, useRef, useState } from 'react'
import { ActionBar } from './components/ActionBar'
import { DropZone } from './components/DropZone'
import { FileList } from './components/FileList'
import { ShieldIcon } from './components/Icons'
import { Notice, ResultNotice, SkippedList } from './components/Notices'
import { ThemeSwitch } from './components/ThemeSwitch'
import { useConverter } from './hooks/useConverter'
import { useTheme } from './hooks/useTheme'
import { getConfig, type ServerConfig, type Skipped, type Target } from './lib/api'
import { droppedFiles, makeItem, neverInPdf, releaseItem, sameFile, type Item } from './lib/files'
import { formatBytes, plural } from './lib/format'

interface Message {
  tone: 'info' | 'warning' | 'error'
  title: string
  body?: string
}

export default function App() {
  const [theme, setTheme] = useTheme()
  const [config, setConfig] = useState<ServerConfig | null>(null)
  const [items, setItems] = useState<Item[]>([])
  const [message, setMessage] = useState<Message | null>(null)
  const { state, busy, convert, fail, reset } = useConverter()

  useEffect(() => {
    getConfig()
      .then(setConfig)
      .catch(() => {
        // The server still checks everything; the page just can't warn early.
      })
  }, [])

  // Latest list, for event handlers and for freeing thumbnails on unmount.
  const itemsRef = useRef(items)
  useLayoutEffect(() => {
    itemsRef.current = items
  }, [items])
  useEffect(() => () => itemsRef.current.forEach(releaseItem), [])

  const addFiles = useCallback(
    (files: File[], folders = 0) => {
      if (busy) return
      const current = itemsRef.current
      const fresh = files.filter((file) => !current.some((item) => sameFile(item.file, file)))
      const room = Math.max(0, (config?.max_files ?? Infinity) - current.length)
      const accepted = fresh.slice(0, room)
      if (accepted.length) {
        const next = [...current, ...accepted.map(makeItem)]
        itemsRef.current = next
        setItems(next)
      }

      const notes: string[] = []
      if (folders) {
        notes.push(
          `${plural(folders, 'folder')} couldn't be added. Open the folder and select the files inside instead.`,
        )
      }
      const repeats = files.length - fresh.length
      if (repeats) {
        notes.push(
          `${plural(repeats, 'file')} already in the list ${repeats === 1 ? 'was' : 'were'} skipped.`,
        )
      }
      if (accepted.length < fresh.length) {
        notes.push(`You can add up to ${config?.max_files} files at a time.`)
      }
      setMessage(notes.length ? { tone: 'info', title: notes.join(' ') } : null)
    },
    [busy, config],
  )

  // Dropping a file anywhere on the page adds it, instead of the browser opening it.
  useEffect(() => {
    const onDragOver = (event: DragEvent) => {
      if (event.dataTransfer?.types.includes('Files')) event.preventDefault()
    }
    const onDrop = (event: DragEvent) => {
      if (!event.dataTransfer?.types.includes('Files') || event.defaultPrevented) return
      event.preventDefault()
      const { files, folders } = droppedFiles(event.dataTransfer)
      if (!busy && (files.length || folders)) addFiles(files, folders)
    }
    window.addEventListener('dragover', onDragOver)
    window.addEventListener('drop', onDrop)
    return () => {
      window.removeEventListener('dragover', onDragOver)
      window.removeEventListener('drop', onDrop)
    }
  }, [addFiles, busy])

  const removeItem = (id: string) => {
    setItems((current) => {
      const gone = current.find((item) => item.id === id)
      if (gone) releaseItem(gone)
      return current.filter((item) => item.id !== id)
    })
    setMessage(null)
  }

  const clearAll = () => {
    items.forEach(releaseItem)
    setItems([])
    setMessage(null)
    reset()
  }

  const totalBytes = useMemo(() => items.reduce((sum, item) => sum + item.file.size, 0), [items])
  const overLimit = config ? totalBytes > config.max_upload_bytes : false
  const neverPdf = useMemo(
    () => items.filter((item) => neverInPdf(item.file, config)),
    [items, config],
  )

  const start = (target: Target) => {
    if (!items.length || overLimit || busy) return
    setMessage(null)
    const files = items.map((item) => item.file)
    if (target === 'zip') {
      convert('zip', files)
      return
    }
    // Don't upload files that can't be pages anyway (big videos, for example).
    const skipped: Skipped[] = []
    const keep: File[] = []
    for (const file of files) {
      const reason = neverInPdf(file, config)
      if (reason) skipped.push({ name: file.name, reason })
      else keep.push(file)
    }
    if (!keep.length) {
      fail(
        'pdf',
        `${files.length === 1 ? 'This file' : 'None of these files'} can be shown as pages in a PDF. Use Convert to ZIP instead.`,
        skipped,
      )
      return
    }
    convert('pdf', keep, skipped)
  }

  const hasItems = items.length > 0
  const showResult = state.phase === 'done' && state.result
  const showError = state.phase === 'error' && state.error
  // A finished or failed PDF already lists the files it left out.
  const shownSkips = (showResult && state.target === 'pdf') || showError

  return (
    <div className="mx-auto flex min-h-dvh w-full max-w-2xl flex-col px-4">
      <header className="flex items-center justify-between gap-4 py-4">
        <div className="flex items-center gap-2.5">
          <img src="/favicon.svg" alt="" className="size-8" />
          <span className="text-base font-semibold tracking-tight">PDF &amp; ZIP Converter</span>
        </div>
        <ThemeSwitch theme={theme} onChange={setTheme} />
      </header>

      <main className="flex flex-1 flex-col gap-4">
        <div className={hasItems ? 'sr-only' : 'pt-2 pb-1 sm:pt-6'}>
          <h1 className="text-3xl font-bold tracking-tight text-balance sm:text-4xl">
            Turn your files into one PDF or one ZIP
          </h1>
          <p className="mt-2 text-base text-pretty text-slate-600 dark:text-slate-400">
            Add photos, documents, or anything else, then pick a button. Your file downloads
            automatically.
          </p>
        </div>

        <DropZone
          onFiles={addFiles}
          disabled={busy}
          maxMb={config?.max_upload_mb ?? null}
          compact={hasItems}
        />

        {message && (
          <Notice tone={message.tone} title={message.title} onDismiss={() => setMessage(null)}>
            {message.body}
          </Notice>
        )}

        {hasItems && (
          <FileList
            items={items}
            config={config}
            disabled={busy}
            onReorder={setItems}
            onRemove={removeItem}
            onClear={clearAll}
          />
        )}

        {overLimit && config && (
          <Notice tone="error" title={`That's more than ${config.max_upload_mb} MB`}>
            These files add up to {formatBytes(totalBytes)}. Remove a few files to get under the{' '}
            {config.max_upload_mb} MB limit.
          </Notice>
        )}

        {!overLimit && neverPdf.length > 0 && !busy && !shownSkips && (
          <Notice
            tone="warning"
            title={`${plural(neverPdf.length, 'file')} can't go into a PDF`}
          >
            Videos, audio, archives, and apps can't be shown as pages, so they'll be left out of
            the PDF. Use <strong>Convert to ZIP</strong> to keep every file.
          </Notice>
        )}

        {showResult && state.result && (
          <ResultNotice
            result={state.result}
            skipped={state.target === 'pdf' ? state.skipped : []}
            onZipInstead={() => start('zip')}
            onDismiss={reset}
          />
        )}

        {showError && (
          <Notice tone="error" title={state.error ?? ''} onDismiss={reset}>
            {state.skipped.length > 0 && (
              <>
                <SkippedList skipped={state.skipped} />
                {state.target === 'pdf' && (
                  <button
                    type="button"
                    onClick={() => start('zip')}
                    className="mt-3 inline-flex min-h-10 items-center rounded-full bg-slate-900 px-4 text-sm font-semibold text-white hover:bg-slate-700 dark:bg-white dark:text-slate-900 dark:hover:bg-slate-200"
                  >
                    Convert to ZIP instead
                  </button>
                )}
              </>
            )}
          </Notice>
        )}

        <div className="flex-1" />

        <ActionBar
          state={state}
          busy={busy}
          canConvert={hasItems && !overLimit}
          onConvert={start}
        />
      </main>

      <footer className="flex items-start justify-center gap-2 py-5 text-center text-xs text-slate-500 dark:text-slate-400">
        <ShieldIcon className="size-4 shrink-0" />
        <p>
          Files are deleted from the server right after your download. Anything left behind is
          erased within {config?.file_ttl_minutes ?? 10} minutes.
        </p>
      </footer>
    </div>
  )
}
