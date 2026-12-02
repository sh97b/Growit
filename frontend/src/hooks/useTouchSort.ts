import { useRef, useState, type CSSProperties, type MouseEvent, type TouchEvent as ReactTouchEvent } from 'react'

const HOLD_MS = 350
const MOVE_CANCEL_PX = 8
const EDGE_PX = 70
const SCROLL_STEP_PX = 12

type Session = {
  id: number
  startX: number
  startY: number
  startScroll: number
  lastY: number
  activated: boolean
  timer: ReturnType<typeof setTimeout> | null
  raf: number | null
}

/**
 * 모바일 터치로 목록 순서를 바꾸는 훅. 항목을 꾹 누르면(약 350ms, 지원하면 진동 10ms) 집힌 상태가 되고, 손가락을 따라
 * 위아래로 끌어 놓은 자리에 둔다(화면 가장자리에서는 자동 스크롤). 짧은 탭이나 스크롤은 그대로 동작한다 —
 * 누르고 8px 넘게 움직이면 집기를 취소해 스크롤로 넘기고, 집은 뒤에만 touchmove를 막는다.
 * 놓은 자리는 onDrop(id, 자리)로 알리고 서버 저장이 실패하면 목록은 그대로 남는다(저장 전에는 화면 순서를 바꾸지 않는다).
 * 항목들은 data-sort-group=group인 부모의 직계 자식이고 touchProps가 data-sort-id를 붙여 준다.
 */
export function useTouchSort(group: string, ids: number[], onDrop: (id: number, position: number) => void, disabled = false) {
  const [active, setActive] = useState<{ id: number; dy: number; overId: number | null } | null>(null)
  const session = useRef<Session | null>(null)
  const suppressClick = useRef(false)
  const latest = useRef({ ids, onDrop, group })
  latest.current = { ids, onDrop, group }

  function overIdAt(y: number, draggedId: number): number | null {
    const nodes = [...document.querySelectorAll<HTMLElement>(`[data-sort-group="${latest.current.group}"] > [data-sort-id]`)]
    const others = nodes.filter((node) => Number(node.dataset.sortId) !== draggedId)
    if (others.length === 0) return draggedId
    const first = others[0].getBoundingClientRect()
    if (y < first.top) return Number(others[0].dataset.sortId)
    for (const node of others) {
      const rect = node.getBoundingClientRect()
      if (y >= rect.top && y <= rect.bottom) return Number(node.dataset.sortId)
    }
    return Number(others[others.length - 1].dataset.sortId)
  }

  function refresh() {
    const current = session.current
    if (!current || !current.activated) return
    const dy = current.lastY - current.startY + (window.scrollY - current.startScroll)
    setActive({ id: current.id, dy, overId: overIdAt(current.lastY, current.id) })
  }

  function loop() {
    const current = session.current
    if (!current || !current.activated) return
    if (current.lastY < EDGE_PX) window.scrollBy(0, -SCROLL_STEP_PX)
    else if (current.lastY > window.innerHeight - EDGE_PX) window.scrollBy(0, SCROLL_STEP_PX)
    refresh()
    current.raf = requestAnimationFrame(loop)
  }

  // 문서에 단 리스너를 같은 참조로 떼려면 렌더마다 바뀌는 함수 대신 고정된 래퍼를 써야 한다.
  const impl = useRef({ onMove: (_event: TouchEvent) => {}, onEnd: () => {}, onCancel: () => {} })
  const stable = useRef({
    move: (event: TouchEvent) => impl.current.onMove(event),
    end: () => impl.current.onEnd(),
    cancel: () => impl.current.onCancel(),
  })

  function cleanup() {
    const current = session.current
    if (current?.timer) clearTimeout(current.timer)
    if (current?.raf != null) cancelAnimationFrame(current.raf)
    document.removeEventListener('touchmove', stable.current.move)
    document.removeEventListener('touchend', stable.current.end)
    document.removeEventListener('touchcancel', stable.current.cancel)
    session.current = null
    setActive(null)
  }

  function onMove(event: TouchEvent) {
    const current = session.current
    if (!current) return
    const touch = event.touches[0]
    if (!touch) return
    if (!current.activated) {
      if (Math.hypot(touch.clientX - current.startX, touch.clientY - current.startY) > MOVE_CANCEL_PX) cleanup()
      return
    }
    if (event.cancelable) event.preventDefault()
    current.lastY = touch.clientY
    refresh()
  }

  function onEnd() {
    const current = session.current
    if (current?.activated) {
      const dy = current.lastY - current.startY + (window.scrollY - current.startScroll)
      const overId = overIdAt(current.lastY, current.id)
      const { ids: currentIds, onDrop: drop } = latest.current
      const position = overId != null ? currentIds.indexOf(overId) : -1
      if (position >= 0 && overId !== current.id && Math.abs(dy) > 4) drop(current.id, position)
      // 놓은 직후 이어지는 click(체크박스 등)이 동작하지 않게 잠깐 막는다.
      suppressClick.current = true
      setTimeout(() => {
        suppressClick.current = false
      }, 400)
    }
    cleanup()
  }

  function onCancel() {
    cleanup()
  }

  impl.current = { onMove, onEnd, onCancel }

  function touchProps(id: number): Record<string, unknown> {
    if (disabled) return {}
    const dragIndex = active ? ids.indexOf(active.id) : -1
    const overIndex = ids.indexOf(id)
    const dropSide: 'before' | 'after' | undefined =
      active && active.overId === id && active.id !== id ? (dragIndex < overIndex ? 'after' : 'before') : undefined
    const style: CSSProperties | undefined =
      active?.id === id
        ? { transform: `translateY(${active.dy}px)`, position: 'relative', zIndex: 30, boxShadow: 'var(--sh-3)', transition: 'none', touchAction: 'none' }
        : undefined
    return {
      'data-sort-id': id,
      'data-drop': dropSide,
      style,
      onTouchStart: (event: ReactTouchEvent) => {
        if (session.current || event.touches.length !== 1) return
        const target = event.target as HTMLElement
        if (target.closest('input, textarea, select')) return
        // 안쪽 항목(예: 단계 안의 할 일)에서 시작한 터치는 바깥 목록(단계)이 가로채지 않는다.
        if (target.closest('[data-sort-id]') !== event.currentTarget) return
        const touch = event.touches[0]
        const next: Session = {
          id,
          startX: touch.clientX,
          startY: touch.clientY,
          startScroll: window.scrollY,
          lastY: touch.clientY,
          activated: false,
          timer: null,
          raf: null,
        }
        next.timer = setTimeout(() => {
          if (session.current !== next) return
          next.activated = true
          if (typeof navigator !== 'undefined' && 'vibrate' in navigator) navigator.vibrate(10)
          setActive({ id, dy: 0, overId: id })
          next.raf = requestAnimationFrame(loop)
        }, HOLD_MS)
        session.current = next
        document.addEventListener('touchmove', stable.current.move, { passive: false })
        document.addEventListener('touchend', stable.current.end)
        document.addEventListener('touchcancel', stable.current.cancel)
      },
      onContextMenu: (event: MouseEvent) => {
        if (session.current) event.preventDefault()
      },
      onClickCapture: (event: MouseEvent) => {
        if (suppressClick.current) {
          event.preventDefault()
          event.stopPropagation()
        }
      },
    }
  }

  return { touchProps, activeId: active?.id ?? null }
}
