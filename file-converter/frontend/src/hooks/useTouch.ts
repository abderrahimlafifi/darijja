import { useEffect, useState } from 'react'

function detect(): boolean {
  if (typeof window === 'undefined') return false
  return window.matchMedia('(pointer: coarse)').matches || navigator.maxTouchPoints > 0
}

/** True on phones, tablets, and other touch screens. */
export function useTouch(): boolean {
  const [touch, setTouch] = useState(detect)
  useEffect(() => {
    const media = window.matchMedia('(pointer: coarse)')
    const onChange = () => setTouch(detect())
    media.addEventListener('change', onChange)
    return () => media.removeEventListener('change', onChange)
  }, [])
  return touch
}
