import { useRef, type ReactNode, type RefObject, type TouchEvent } from 'react'

type ListPaneProps = {
  listRef: RefObject<HTMLDivElement | null>
  children: ReactNode
  footer: ReactNode
  className?: string
  /** 목록을 오른쪽으로 밀면(손가락이 →) 이전 쪽, 왼쪽으로 밀면 다음 쪽. 없으면 밀어 넘기기를 쓰지 않는다. */
  onSwipePrev?: () => void
  onSwipeNext?: () => void
}

/** 밀어 넘김으로 인정하는 가로 이동 거리(px)와, 세로 이동 대비 가로 이동 비율. 세로 스크롤과 헷갈리지 않게 한다. */
const SWIPE_MIN_PX = 56
const SWIPE_RATIO = 1.6

/**
 * 목록+페이지네이션 공용 구조(P1 2단계). 목록 영역(flex:1, overflow:hidden)과 푸터(flex:none,
 * 높이 3rem 고정)를 형제로 둬서, 페이지 번호가 나타나거나 사라져도 목록 영역의 높이가 흔들리지
 * 않게 한다 — 페이지네이션이 absolute/sticky로 목록 위에 떠 있지 않고 일반 흐름에 있으면서도,
 * 1페이지뿐이라 비어 있을 때조차 자리를 그대로 차지해 마지막 카드를 덮는 일이 없다.
 * useFitPageSize의 containerRef는 이 컴포넌트의 listRef(푸터를 제외한 목록 영역)에 꽂는다.
 * 모바일은 맨 아래 하단 [기록하기] 버튼에 가리지 않게 여백을 둔다.
 */
export function ListPane({ listRef, children, footer, className = '', onSwipePrev, onSwipeNext }: ListPaneProps) {
  const start = useRef<{ x: number; y: number } | null>(null)
  const swipeable = onSwipePrev != null || onSwipeNext != null

  function handleStart(event: TouchEvent) {
    const touch = event.touches[0]
    start.current = event.touches.length === 1 && touch ? { x: touch.clientX, y: touch.clientY } : null
  }

  function handleEnd(event: TouchEvent) {
    const from = start.current
    start.current = null
    const touch = event.changedTouches[0]
    if (!from || !touch) return
    const dx = touch.clientX - from.x
    const dy = touch.clientY - from.y
    if (Math.abs(dx) < SWIPE_MIN_PX || Math.abs(dx) < Math.abs(dy) * SWIPE_RATIO) return
    if (dx < 0) onSwipeNext?.()
    else onSwipePrev?.()
  }

  return (
    <div className={['flex flex-col max-lg:pb-20 lg:min-h-0', className].filter(Boolean).join(' ')}>
      <div
        ref={listRef}
        className="min-h-0 flex-1 overflow-hidden"
        style={swipeable ? { touchAction: 'pan-y' } : undefined}
        onTouchStart={swipeable ? handleStart : undefined}
        onTouchEnd={swipeable ? handleEnd : undefined}
        onTouchCancel={swipeable ? () => (start.current = null) : undefined}
      >
        {children}
      </div>
      <div className="flex h-12 flex-none items-center justify-center">{footer}</div>
    </div>
  )
}
