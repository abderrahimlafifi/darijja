import type { ReactNode } from 'react'
import type { Skipped } from '../lib/api'
import type { Result } from '../hooks/useConverter'
import { saveBlob } from '../lib/api'
import { formatBytes, plural } from '../lib/format'
import { AlertIcon, CheckIcon, CloseIcon, InfoIcon } from './Icons'

type Tone = 'success' | 'warning' | 'error' | 'info'

const TONES: Record<Tone, { box: string; icon: string; Icon: typeof CheckIcon }> = {
  success: {
    box: 'bg-emerald-50 ring-emerald-200 dark:bg-emerald-500/10 dark:ring-emerald-500/30',
    icon: 'text-emerald-600 dark:text-emerald-400',
    Icon: CheckIcon,
  },
  warning: {
    box: 'bg-amber-50 ring-amber-200 dark:bg-amber-500/10 dark:ring-amber-500/30',
    icon: 'text-amber-600 dark:text-amber-400',
    Icon: AlertIcon,
  },
  error: {
    box: 'bg-red-50 ring-red-200 dark:bg-red-500/10 dark:ring-red-500/30',
    icon: 'text-red-600 dark:text-red-400',
    Icon: AlertIcon,
  },
  info: {
    box: 'bg-sky-50 ring-sky-200 dark:bg-sky-500/10 dark:ring-sky-500/30',
    icon: 'text-sky-600 dark:text-sky-400',
    Icon: InfoIcon,
  },
}

interface NoticeProps {
  tone: Tone
  title: string
  children?: ReactNode
  onDismiss?: () => void
}

export function Notice({ tone, title, children, onDismiss }: NoticeProps) {
  const { box, icon, Icon } = TONES[tone]
  return (
    <div
      role={tone === 'error' ? 'alert' : 'status'}
      className={`flex gap-3 rounded-2xl p-4 ring-1 ${box}`}
    >
      <Icon className={`mt-0.5 size-5 shrink-0 ${icon}`} />
      <div className="min-w-0 flex-1 text-sm">
        <p className="font-semibold">{title}</p>
        {children && <div className="mt-1 text-slate-700 dark:text-slate-300">{children}</div>}
      </div>
      {onDismiss && (
        <button
          type="button"
          onClick={onDismiss}
          aria-label="Dismiss"
          className="-m-2 grid size-10 shrink-0 place-items-center rounded-full text-slate-500 hover:bg-black/5 hover:text-slate-900 dark:hover:bg-white/10 dark:hover:text-white"
        >
          <CloseIcon className="size-4" />
        </button>
      )}
    </div>
  )
}

export function SkippedList({ skipped }: { skipped: Skipped[] }) {
  return (
    <ul className="mt-2 space-y-1.5">
      {skipped.map((item, index) => (
        <li key={`${item.name}-${index}`} className="break-words">
          <span className="font-medium text-slate-900 dark:text-white">{item.name}</span>
          {/* Messages often start with the file name; show it once, in bold. */}
          {item.reason.startsWith(`“${item.name}” `)
            ? item.reason.slice(item.name.length + 2)
            : ` — ${item.reason}`}
        </li>
      ))}
    </ul>
  )
}

interface ResultProps {
  result: Result
  skipped: Skipped[]
  onZipInstead: () => void
  onDismiss: () => void
}

export function ResultNotice({ result, skipped, onZipInstead, onDismiss }: ResultProps) {
  const kind = result.target === 'pdf' ? 'PDF' : 'ZIP'
  const details = [
    result.pages ? plural(result.pages, 'page') : null,
    formatBytes(result.size),
  ].filter(Boolean)

  return (
    <div className="space-y-3">
      <Notice tone="success" title={`Your ${kind} is ready`} onDismiss={onDismiss}>
        <p>
          <span className="font-medium break-all">{result.name}</span> ({details.join(', ')}) is
          downloading now. Your files have been deleted from our server.
        </p>
        <button
          type="button"
          onClick={() => saveBlob(result.url, result.name)}
          className="mt-2 font-semibold text-emerald-700 underline underline-offset-2 hover:text-emerald-900 dark:text-emerald-300 dark:hover:text-emerald-100"
        >
          Download didn't start? Save it again
        </button>
      </Notice>
      {skipped.length > 0 && (
        <Notice
          tone="warning"
          title={`${plural(skipped.length, 'file')} ${skipped.length === 1 ? "wasn't" : "weren't"} added to the PDF`}
        >
          <SkippedList skipped={skipped} />
          <button
            type="button"
            onClick={onZipInstead}
            className="mt-3 inline-flex min-h-10 items-center rounded-full bg-slate-900 px-4 text-sm font-semibold text-white hover:bg-slate-700 dark:bg-white dark:text-slate-900 dark:hover:bg-slate-200"
          >
            Convert to ZIP instead
          </button>
        </Notice>
      )}
    </div>
  )
}
