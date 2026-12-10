import type { Target } from '../lib/api'
import type { ConverterState } from '../hooks/useConverter'
import { PdfIcon, ZipIcon } from './Icons'

interface Props {
  state: ConverterState
  busy: boolean
  canConvert: boolean
  onConvert: (target: Target) => void
}

export function ActionBar({ state, busy, canConvert, onConvert }: Props) {
  const percent = Math.round(state.progress)

  return (
    <div className="sticky bottom-0 z-20 -mx-4 border-t border-slate-200/70 bg-slate-50/85 px-4 pt-3 pb-[max(0.75rem,env(safe-area-inset-bottom))] backdrop-blur-md sm:static sm:mx-0 sm:border-0 sm:bg-transparent sm:p-0 sm:backdrop-blur-none dark:border-slate-800/70 dark:bg-slate-950/85 sm:dark:bg-transparent">
      {busy ? (
        <div
          className="rounded-2xl bg-white p-4 shadow-sm ring-1 ring-slate-200 dark:bg-slate-900 dark:ring-slate-800"
          aria-live="polite"
        >
          <div className="mb-2 flex items-baseline justify-between gap-3 text-sm">
            <p className="min-w-0 truncate font-medium">{state.label}</p>
            <p className="shrink-0 font-semibold tabular-nums text-indigo-600 dark:text-indigo-400">
              {percent}%
            </p>
          </div>
          <progress
            className="sr-only"
            max={100}
            value={percent}
            aria-label={state.target === 'zip' ? 'Making your ZIP' : 'Making your PDF'}
          />
          <div
            aria-hidden="true"
            className="h-3 overflow-hidden rounded-full bg-slate-200 dark:bg-slate-800"
          >
            <div
              className="relative h-full overflow-hidden rounded-full bg-indigo-600 transition-[width] duration-300 ease-out dark:bg-indigo-500"
              style={{ width: `${Math.max(3, percent)}%` }}
            >
              <div className="absolute inset-0 animate-pulse bg-white/20" />
            </div>
          </div>
        </div>
      ) : (
        <div className="grid grid-cols-2 gap-3">
          <button
            type="button"
            disabled={!canConvert}
            onClick={() => onConvert('pdf')}
            className="flex min-h-16 items-center justify-center gap-2.5 rounded-2xl bg-indigo-600 px-4 text-lg font-semibold text-white shadow-lg shadow-indigo-600/25 transition hover:bg-indigo-500 focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-indigo-500 active:scale-[0.98] disabled:bg-slate-300 disabled:text-slate-500 disabled:shadow-none dark:disabled:bg-slate-800 dark:disabled:text-slate-500"
          >
            <PdfIcon className="size-6 shrink-0" />
            <span className="flex flex-col items-start leading-tight sm:flex-row sm:items-baseline sm:gap-1.5">
              <span className="text-xs font-medium opacity-80 sm:text-lg sm:font-semibold sm:opacity-100">
                Convert to
              </span>
              <span>PDF</span>
            </span>
          </button>
          <button
            type="button"
            disabled={!canConvert}
            onClick={() => onConvert('zip')}
            className="flex min-h-16 items-center justify-center gap-2.5 rounded-2xl bg-slate-900 px-4 text-lg font-semibold text-white shadow-lg shadow-slate-900/20 transition hover:bg-slate-700 focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-indigo-500 active:scale-[0.98] disabled:bg-slate-300 disabled:text-slate-500 disabled:shadow-none dark:bg-white dark:text-slate-900 dark:hover:bg-slate-200 dark:disabled:bg-slate-800 dark:disabled:text-slate-500"
          >
            <ZipIcon className="size-6 shrink-0" />
            <span className="flex flex-col items-start leading-tight sm:flex-row sm:items-baseline sm:gap-1.5">
              <span className="text-xs font-medium opacity-80 sm:text-lg sm:font-semibold sm:opacity-100">
                Convert to
              </span>
              <span>ZIP</span>
            </span>
          </button>
        </div>
      )}
    </div>
  )
}
