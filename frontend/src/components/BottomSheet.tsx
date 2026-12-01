import { useEffect, useRef, type ReactNode } from 'react'
import { createPortal } from 'react-dom'
import { XIcon } from './icons'

type Props = {
  title: string
  onClose: () => void
  children: ReactNode
  /** 하단 고정 영역(예: [모두 해제][완료]). 없으면 본문만 보인다. */
  footer?: ReactNode
}

/**
 * 모바일(폭 1024 미만) 공용 시트: 아래에서 올라오고 높이는 최대 70%, 본문은 안에서만 스크롤한다.
 * 상단에 손잡이와 닫기 버튼이 있고 바깥(어두운 영역)·Esc로도 닫힌다.
 */
export function BottomSheet({ title, onClose, children, footer }: Props) {
  const panelRef = useRef<HTMLDivElement>(null)

  useEffect(() => {
    const previous = document.activeElement as HTMLElement | null
    panelRef.current?.focus()
    function onKey(event: KeyboardEvent) {
      if (event.key === 'Escape') onClose()
    }
    document.addEventListener('keydown', onKey)
    return () => {
      document.removeEventListener('keydown', onKey)
      previous?.focus?.()
    }
  }, [onClose])

  return createPortal(
    <div className="fixed inset-0 z-50 flex items-end">
      <div className="absolute inset-0 bg-black/40" onClick={onClose} aria-hidden="true" />
      <div
        ref={panelRef}
        role="dialog"
        aria-modal="true"
        aria-label={title}
        tabIndex={-1}
        className="relative flex max-h-[70dvh] w-full flex-col rounded-t-2xl bg-white shadow-[var(--sh-3)] outline-none"
      >
        <div className="flex flex-none flex-col items-center pt-2" aria-hidden="true">
          <span className="h-1 w-10 rounded-full bg-line-2" />
        </div>
        <div className="flex flex-none items-center justify-between pl-5 pr-2">
          <h2 className="t-key text-ink">{title}</h2>
          <button type="button" onClick={onClose} aria-label="닫기" className="ui-icon-btn">
            <XIcon width={18} height={18} />
          </button>
        </div>
        <div className="min-h-0 flex-1 overflow-y-auto overscroll-contain px-5 pb-4 scrollbar-thin-fade">{children}</div>
        {footer ? <div className="flex flex-none items-center justify-between gap-3 border-t border-line px-5 py-3">{footer}</div> : null}
      </div>
    </div>,
    document.body,
  )
}
