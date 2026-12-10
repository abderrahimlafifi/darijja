import {
  DndContext,
  KeyboardSensor,
  PointerSensor,
  closestCenter,
  useSensor,
  useSensors,
  type DragEndEvent,
} from '@dnd-kit/core'
import { restrictToParentElement, restrictToVerticalAxis } from '@dnd-kit/modifiers'
import {
  SortableContext,
  arrayMove,
  sortableKeyboardCoordinates,
  useSortable,
  verticalListSortingStrategy,
} from '@dnd-kit/sortable'
import { CSS } from '@dnd-kit/utilities'
import { useState } from 'react'
import type { ServerConfig } from '../lib/api'
import { pdfFit, typeLabel, type Item } from '../lib/files'
import { formatBytes, plural } from '../lib/format'
import { CloseIcon, FileIcon, GripIcon } from './Icons'

interface Props {
  items: Item[]
  config: ServerConfig | null
  disabled: boolean
  onReorder: (items: Item[]) => void
  onRemove: (id: string) => void
  onClear: () => void
}

export function FileList({ items, config, disabled, onReorder, onRemove, onClear }: Props) {
  const sensors = useSensors(
    useSensor(PointerSensor, { activationConstraint: { distance: 4 } }),
    useSensor(KeyboardSensor, { coordinateGetter: sortableKeyboardCoordinates }),
  )

  const total = items.reduce((sum, item) => sum + item.file.size, 0)
  const limit = config?.max_upload_bytes ?? Infinity
  const over = total > limit

  const onDragEnd = ({ active, over: target }: DragEndEvent) => {
    if (!target || active.id === target.id) return
    const from = items.findIndex((item) => item.id === active.id)
    const to = items.findIndex((item) => item.id === target.id)
    onReorder(arrayMove(items, from, to))
  }

  const nameOf = (id: string | number) => items.find((i) => i.id === id)?.file.name ?? 'file'
  const position = (id: string | number) => items.findIndex((i) => i.id === id) + 1

  return (
    <section
      aria-label="Your files"
      className="rounded-3xl bg-white p-2 shadow-sm ring-1 ring-slate-200 dark:bg-slate-900 dark:ring-slate-800"
    >
      <div className="flex items-center justify-between gap-3 px-3 pt-2 pb-1">
        <p className="text-sm text-slate-600 dark:text-slate-300">
          <span className="font-semibold text-slate-900 dark:text-white">
            {plural(items.length, 'file')}
          </span>
          {' · '}
          <span className={over ? 'font-semibold text-red-600 dark:text-red-400' : ''}>
            {formatBytes(total)}
            {config ? ` of ${config.max_upload_mb} MB` : ''}
          </span>
        </p>
        <button
          type="button"
          onClick={onClear}
          disabled={disabled}
          className="min-h-11 rounded-full px-3 text-sm font-medium text-slate-500 hover:bg-slate-100 hover:text-slate-900 disabled:opacity-50 dark:text-slate-400 dark:hover:bg-slate-800 dark:hover:text-white"
        >
          Clear all
        </button>
      </div>

      <DndContext
        sensors={sensors}
        collisionDetection={closestCenter}
        modifiers={[restrictToVerticalAxis, restrictToParentElement]}
        onDragEnd={onDragEnd}
        accessibility={{
          screenReaderInstructions: {
            draggable:
              'To reorder, press Space or Enter to pick up a file, use the arrow keys to move it, then press Space or Enter again to drop it. Press Escape to cancel.',
          },
          announcements: {
            onDragStart: ({ active }) => `Picked up ${nameOf(active.id)}.`,
            onDragOver: ({ active, over: target }) =>
              target ? `${nameOf(active.id)} moved to position ${position(target.id)}.` : '',
            onDragEnd: ({ active, over: target }) =>
              target ? `${nameOf(active.id)} dropped at position ${position(target.id)}.` : '',
            onDragCancel: ({ active }) => `Moving ${nameOf(active.id)} was cancelled.`,
          },
        }}
      >
        <SortableContext items={items} strategy={verticalListSortingStrategy}>
          <ol className="relative space-y-1">
            {items.map((item, index) => (
              <Row
                key={item.id}
                item={item}
                index={index}
                zipOnly={pdfFit(item.file, config) === 'never'}
                disabled={disabled}
                onRemove={onRemove}
              />
            ))}
          </ol>
        </SortableContext>
      </DndContext>

      {items.length > 1 && (
        <p className="px-3 pt-2 pb-2 text-xs text-slate-500 dark:text-slate-400">
          Drag <GripIcon className="inline size-3.5 align-[-2px]" /> to reorder. Pages in the PDF
          follow this order.
        </p>
      )}
    </section>
  )
}

interface RowProps {
  item: Item
  index: number
  zipOnly: boolean
  disabled: boolean
  onRemove: (id: string) => void
}

function Row({ item, index, zipOnly, disabled, onRemove }: RowProps) {
  const {
    attributes,
    listeners,
    setNodeRef,
    setActivatorNodeRef,
    transform,
    transition,
    isDragging,
  } = useSortable({ id: item.id, disabled })
  const [previewFailed, setPreviewFailed] = useState(false)
  const { file } = item

  return (
    <li
      ref={setNodeRef}
      style={{ transform: CSS.Transform.toString(transform), transition }}
      className={`flex items-center gap-2 rounded-2xl py-1.5 pr-1 pl-1 sm:gap-3 ${
        isDragging
          ? 'relative z-10 bg-white shadow-lg ring-1 ring-indigo-300 dark:bg-slate-800 dark:ring-indigo-500/50'
          : 'hover:bg-slate-50 dark:hover:bg-slate-800/60'
      }`}
    >
      <button
        type="button"
        ref={setActivatorNodeRef}
        {...attributes}
        {...listeners}
        aria-label={`Move ${file.name}. Position ${index + 1}.`}
        disabled={disabled}
        className="grid h-11 w-8 shrink-0 touch-none place-items-center rounded-lg text-slate-400 hover:text-slate-700 focus-visible:outline-2 focus-visible:outline-indigo-500 disabled:opacity-40 dark:hover:text-slate-200"
        style={{ cursor: disabled ? 'not-allowed' : isDragging ? 'grabbing' : 'grab' }}
      >
        <GripIcon className="size-5" />
      </button>

      <div className="relative shrink-0">
        {item.preview && !previewFailed ? (
          <img
            src={item.preview}
            alt=""
            onError={() => setPreviewFailed(true)}
            className="size-11 rounded-xl object-cover ring-1 ring-slate-200 dark:ring-slate-700"
          />
        ) : (
          <div className="grid size-11 place-items-center rounded-xl bg-slate-100 text-slate-500 dark:bg-slate-800 dark:text-slate-400">
            <FileIcon className="size-5" />
          </div>
        )}
        <span className="absolute -top-1.5 -left-1.5 grid size-5 place-items-center rounded-full bg-slate-900 text-[10px] font-semibold text-white ring-2 ring-white dark:bg-slate-100 dark:text-slate-900 dark:ring-slate-900">
          {index + 1}
        </span>
      </div>

      <div className="min-w-0 flex-1">
        <p className="truncate text-sm font-medium" title={file.name}>
          {file.name}
        </p>
        <p className="flex flex-wrap items-center gap-x-2 text-xs text-slate-500 dark:text-slate-400">
          <span>{formatBytes(file.size)}</span>
          <span aria-hidden="true">·</span>
          <span>{typeLabel(file)}</span>
          {zipOnly && (
            <span className="rounded-full bg-amber-100 px-2 py-px font-medium text-amber-800 dark:bg-amber-500/15 dark:text-amber-300">
              ZIP only
            </span>
          )}
        </p>
      </div>

      <button
        type="button"
        onClick={() => onRemove(item.id)}
        disabled={disabled}
        aria-label={`Remove ${file.name}`}
        className="grid size-11 shrink-0 place-items-center rounded-full text-slate-400 hover:bg-red-50 hover:text-red-600 focus-visible:outline-2 focus-visible:outline-indigo-500 disabled:opacity-40 dark:hover:bg-red-500/10 dark:hover:text-red-400"
      >
        <CloseIcon className="size-5" />
      </button>
    </li>
  )
}
