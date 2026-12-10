import { useCallback, useEffect, useRef, useState } from 'react'
import {
  FriendlyError,
  downloadResult,
  getJob,
  saveBlob,
  startConversion,
  type Job,
  type Skipped,
  type Target,
} from '../lib/api'
import { localDate } from '../lib/format'

export type Phase = 'idle' | 'uploading' | 'converting' | 'downloading' | 'done' | 'error'

export interface Result {
  target: Target
  name: string
  url: string
  size: number
  pages: number | null
}

export interface ConverterState {
  phase: Phase
  target: Target | null
  /** 0 to 100 */
  progress: number
  label: string
  skipped: Skipped[]
  result: Result | null
  error: string | null
}

const IDLE: ConverterState = {
  phase: 'idle',
  target: null,
  progress: 0,
  label: '',
  skipped: [],
  result: null,
  error: null,
}

/** Share of the progress bar for each step. Uploading dominates for ZIPs. */
const WEIGHTS: Record<Target, { upload: number; convert: number }> = {
  pdf: { upload: 40, convert: 50 },
  zip: { upload: 65, convert: 20 },
}

const POLL_MS = 400
const sleep = (ms: number) => new Promise((resolve) => setTimeout(resolve, ms))

export function useConverter() {
  const [state, setState] = useState<ConverterState>(IDLE)
  const run = useRef(0)
  const resultUrl = useRef<string | null>(null)

  const releaseResult = useCallback(() => {
    if (resultUrl.current) URL.revokeObjectURL(resultUrl.current)
    resultUrl.current = null
  }, [])

  useEffect(() => releaseResult, [releaseResult])

  const convert = useCallback(
    async (target: Target, files: File[], preSkipped: Skipped[] = []) => {
      const id = ++run.current
      const live = () => run.current === id
      const weights = WEIGHTS[target]
      releaseResult()
      const count = files.length
      setState({
        ...IDLE,
        phase: 'uploading',
        target,
        skipped: preSkipped,
        label: count === 1 ? 'Uploading your file…' : `Uploading ${count} files…`,
      })

      let skipped: Skipped[] = preSkipped
      try {
        let job: Job = await startConversion(target, files, localDate(), (fraction) => {
          if (live()) setState((s) => ({ ...s, progress: fraction * weights.upload }))
        })
        skipped = [...preSkipped, ...job.skipped]
        if (!live()) return
        setState((s) => ({
          ...s,
          phase: 'converting',
          skipped,
          progress: weights.upload,
          label: target === 'pdf' ? 'Converting…' : 'Packing your ZIP…',
        }))

        while (job.status === 'queued' || job.status === 'working') {
          await sleep(POLL_MS)
          if (!live()) return
          job = await getJob(job.id)
          skipped = [...preSkipped, ...job.skipped]
          const progress = weights.upload + job.progress * weights.convert
          setState((s) => ({ ...s, progress, skipped, label: job.message || s.label }))
        }
        if (job.status === 'failed') {
          throw new FriendlyError(job.error ?? 'Something went wrong. Please try again.')
        }

        const base = weights.upload + weights.convert
        setState((s) => ({ ...s, phase: 'downloading', progress: base, label: 'Downloading…' }))
        const blob = await downloadResult(job.id, (fraction) => {
          if (live()) setState((s) => ({ ...s, progress: base + fraction * (100 - base) }))
        })
        if (!live()) return

        const url = URL.createObjectURL(blob)
        resultUrl.current = url
        saveBlob(url, job.download_name)
        setState((s) => ({
          ...s,
          phase: 'done',
          progress: 100,
          label: 'Done',
          result: { target, name: job.download_name, url, size: blob.size, pages: job.pages },
        }))
      } catch (error) {
        if (!live()) return
        const message =
          error instanceof FriendlyError
            ? error.message
            : 'Something went wrong. Please try again.'
        setState((s) => ({ ...s, phase: 'error', error: message, skipped }))
      }
    },
    [releaseResult],
  )

  /** Show an error without contacting the server. */
  const fail = useCallback(
    (target: Target, error: string, skipped: Skipped[] = []) => {
      run.current += 1
      releaseResult()
      setState({ ...IDLE, phase: 'error', target, error, skipped })
    },
    [releaseResult],
  )

  const reset = useCallback(() => {
    run.current += 1
    releaseResult()
    setState(IDLE)
  }, [releaseResult])

  const busy = state.phase === 'uploading' || state.phase === 'converting' || state.phase === 'downloading'

  return { state, busy, convert, fail, reset }
}
