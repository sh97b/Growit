import { useLayoutEffect, useEffect, useRef, useState, type ReactNode, type RefObject } from 'react'
import { createPortal } from 'react-dom'

type Props = {
  anchorRef: RefObject<HTMLElement | null>
  onClose: () => void
  children: ReactNode
  role?: string
  label: string
  /** 팝오버 최소 폭(px). */
  minWidth?: number
  className?: string
}

/**
 * 트리거 아래에 띄우는 팝오버(body 포털). 트리거 오른쪽 끝이 뷰포트를 넘으면 오른쪽 정렬로 열고 뷰포트 8px 안쪽으로 보정한다.
 * 아래 여백이 모자라면 높이를 줄이고 안에서 스크롤한다. 바깥 누름·Esc로 닫히므로 한 번에 하나만 열린다.
 */
export function AnchoredPopover({ anchorRef, onClose, children, role = 'dialog', label, minWidth = 0, className = '' }: Props) {
  const ref = useRef<HTMLDivElement>(null)
  const [pos, setPos] = useState<{ left: number; top: number; maxHeight: number } | null>(null)

  useLayoutEffect(() => {
    function place() {
      const anchor = anchorRef.current
      const pop = ref.current
      if (!anchor || !pop) return
      const rect = anchor.getBoundingClientRect()
      const viewW = document.documentElement.clientWidth
      const viewH = window.innerHeight
      const width = pop.offsetWidth
      let left = rect.left
      if (left + width > viewW - 8) left = rect.right - width
      left = Math.max(8, Math.min(left, viewW - 8 - width))
      const top = rect.bottom + 6
      setPos({ left, top, maxHeight: Math.max(140, viewH - top - 8) })
    }
    place()
    window.addEventListener('resize', place)
    window.addEventListener('scroll', place, true)
    return () => {
      window.removeEventListener('resize', place)
      window.removeEventListener('scroll', place, true)
    }
  }, [anchorRef])

  useEffect(() => {
    function onPointerDown(event: PointerEvent) {
      const target = event.target as Node
      if (ref.current?.contains(target) || anchorRef.current?.contains(target)) return
      onClose()
    }
    function onKey(event: KeyboardEvent) {
      if (event.key === 'Escape') {
        onClose()
        anchorRef.current?.focus()
      }
    }
    document.addEventListener('pointerdown', onPointerDown)
    document.addEventListener('keydown', onKey)
    return () => {
      document.removeEventListener('pointerdown', onPointerDown)
      document.removeEventListener('keydown', onKey)
    }
  }, [anchorRef, onClose])

  return createPortal(
    <div
      ref={ref}
      role={role}
      aria-label={label}
      className={['ui-popover fixed z-50 overflow-y-auto overscroll-contain scrollbar-thin-fade', className].join(' ')}
      style={{
        left: pos?.left ?? 0,
        top: pos?.top ?? 0,
        maxHeight: pos?.maxHeight,
        minWidth,
        visibility: pos ? 'visible' : 'hidden',
      }}
    >
      {children}
    </div>,
    document.body,
  )
}
