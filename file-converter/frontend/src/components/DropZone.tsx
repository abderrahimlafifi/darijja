import { useRef, useState, type ChangeEvent, type DragEvent } from 'react'
import { useTouch } from '../hooks/useTouch'
import { droppedFiles } from '../lib/files'
import { CameraIcon, PhotosIcon, UploadIcon } from './Icons'

interface Props {
  onFiles: (files: File[], folders?: number) => void
  disabled: boolean
  maxMb: number | null
  compact: boolean
}

function hasFiles(event: DragEvent): boolean {
  return Array.from(event.dataTransfer.types).includes('Files')
}

export function DropZone({ onFiles, disabled, maxMb, compact }: Props) {
  const [dragging, setDragging] = useState(false)
  const depth = useRef(0)
  const anyInput = useRef<HTMLInputElement>(null)
  const touch = useTouch()

  const take = (event: ChangeEvent<HTMLInputElement>) => {
    const files = Array.from(event.target.files ?? [])
    event.target.value = '' // allow picking the same file again
    if (files.length) onFiles(files)
  }

  const onDragEnter = (event: DragEvent) => {
    if (!hasFiles(event)) return
    event.preventDefault()
    depth.current += 1
    setDragging(true)
  }
  const onDragLeave = () => {
    depth.current = Math.max(0, depth.current - 1)
    if (depth.current === 0) setDragging(false)
  }
  const onDrop = (event: DragEvent) => {
    event.preventDefault()
    depth.current = 0
    setDragging(false)
    if (disabled) return
    const { files, folders } = droppedFiles(event.dataTransfer)
    if (files.length || folders) onFiles(files, folders)
  }

  const secondary =
    'inline-flex min-h-11 items-center gap-2 rounded-full bg-white px-4 text-sm font-medium text-slate-700 shadow-sm ring-1 ring-slate-200 transition hover:bg-slate-50 has-focus-visible:outline-2 has-focus-visible:outline-indigo-500 dark:bg-slate-800 dark:text-slate-200 dark:ring-slate-700 dark:hover:bg-slate-700'

  return (
    <section aria-label="Add files">
      <div
        onDragEnter={onDragEnter}
        onDragOver={(event) => hasFiles(event) && event.preventDefault()}
        onDragLeave={onDragLeave}
        onDrop={onDrop}
        className={`relative rounded-3xl border-2 border-dashed transition-colors ${
          dragging
            ? 'border-indigo-500 bg-indigo-50 dark:border-indigo-400 dark:bg-indigo-500/10'
            : 'border-slate-300 bg-white hover:border-indigo-400 dark:border-slate-700 dark:bg-slate-900 dark:hover:border-indigo-500'
        } ${disabled ? 'pointer-events-none opacity-60' : ''}`}
      >
        <button
          type="button"
          disabled={disabled}
          onClick={() => anyInput.current?.click()}
          className={`flex w-full flex-col items-center justify-center gap-3 rounded-3xl px-6 text-center focus-visible:outline-2 focus-visible:outline-offset-4 focus-visible:outline-indigo-500 ${
            compact ? 'py-6' : 'py-10 sm:py-14'
          }`}
        >
          <span
            className={`grid place-items-center rounded-2xl bg-indigo-600 text-white shadow-lg shadow-indigo-600/25 ${
              compact ? 'size-11' : 'size-14'
            }`}
          >
            <UploadIcon className={compact ? 'size-5' : 'size-7'} />
          </span>
          <span className="space-y-1">
            <span className="block text-lg font-semibold">
              {dragging
                ? 'Drop to add your files'
                : touch
                  ? compact
                    ? 'Tap to add more files'
                    : 'Tap to choose files'
                  : compact
                    ? 'Add more files'
                    : 'Drag files here, or click to choose'}
            </span>
            {!compact && (
              <span className="block text-sm text-slate-500 dark:text-slate-400">
                Photos, documents, or any other file
                {maxMb ? ` · up to ${maxMb} MB in total` : ''}
              </span>
            )}
          </span>
        </button>

        {/* On phones and tablets, offer the photo library and camera directly. */}
        {touch && (
        <div className="flex flex-wrap justify-center gap-2 px-4 pb-5">
          <label className={secondary}>
            <PhotosIcon className="size-4" />
            Photo library
            <input
              type="file"
              accept="image/*,video/*"
              multiple
              className="sr-only"
              disabled={disabled}
              onChange={take}
            />
          </label>
          <label className={secondary}>
            <CameraIcon className="size-4" />
            Take a photo
            <input
              type="file"
              accept="image/*"
              capture="environment"
              className="sr-only"
              disabled={disabled}
              onChange={take}
            />
          </label>
        </div>
        )}

        <input
          ref={anyInput}
          type="file"
          multiple
          className="sr-only"
          tabIndex={-1}
          aria-hidden="true"
          disabled={disabled}
          onChange={take}
        />
      </div>
    </section>
  )
}
