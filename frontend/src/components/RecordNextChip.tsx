import { useEffect, useLayoutEffect, useRef, useState } from 'react'
import { createPortal } from 'react-dom'
import { useMutation, useQueryClient } from '@tanstack/react-query'
import { CheckIcon } from './icons'
import { ApiError } from '../lib/api'
import { setNextActionState, type NextActionState, type RecordListResult } from '../lib/records'

const OPTIONS: { value: NextActionState; label: string }[] = [
  { value: 'TRIED', label: '해 봤어요' },
  { value: null, label: '아직 안 했어요' },
  { value: 'HOLD', label: '보류할래요' },
]

const POPOVER_WIDTH_PX = 288
const POPOVER_EST_HEIGHT_PX = 210
const VIEWPORT_MARGIN_PX = 8
/** 한 번에 팝오버 하나만 열리게, 열 때 다른 칩에 알린다. */
const OPEN_EVENT = 'growit:next-chip-open'

/**
 * 기록 행의 "다음에 해 볼 일" 상태 칩. 누르면 작은 팝오버가 열려 그 자리에서 상태를 바꾼다.
 * 고르는 즉시 목록 캐시를 바꾸고(낙관적), 저장에 실패하면 되돌린 뒤 팝오버 안에 차분히 안내한다.
 * 팝오버는 목록 영역이 잘라 내지 않도록 fixed로 띄운다.
 */
export function RecordNextChip({ recordId, text, state }: { recordId: number; text: string; state: NextActionState }) {
  const queryClient = useQueryClient()
  const [open, setOpen] = useState(false)
  const [error, setError] = useState<string | null>(null)
  const [pos, setPos] = useState<{ left: number; top: number; above: boolean } | null>(null)
  const rootRef = useRef<HTMLDivElement>(null)
  const buttonRef = useRef<HTMLButtonElement>(null)
  const popRef = useRef<HTMLDivElement>(null)
  const idRef = useRef(`chip-${recordId}`)

  const mutation = useMutation({
    mutationFn: (value: NextActionState) => setNextActionState(recordId, value),
    onMutate: async (value) => {
      await queryClient.cancelQueries({ queryKey: ['records', 'list'] })
      const previous = queryClient.getQueriesData<RecordListResult>({ queryKey: ['records', 'list'] })
      queryClient.setQueriesData<RecordListResult>({ queryKey: ['records', 'list'] }, (old) =>
        old
          ? {
              ...old,
              items: old.items.map((item) =>
                item.id === recordId && item.analysis?.nextAction
                  ? { ...item, analysis: { ...item.analysis, nextAction: { ...item.analysis.nextAction, state: value } } }
                  : item,
              ),
            }
          : old,
      )
      return { previous }
    },
    onError: (mutationError, _value, context) => {
      context?.previous.forEach(([key, data]) => queryClient.setQueryData(key, data))
      setError(mutationError instanceof ApiError ? mutationError.message : '저장하지 못했어요. 잠시 후 다시 시도해 주세요')
    },
    onSettled: () => {
      queryClient.invalidateQueries({ queryKey: ['records'] })
    },
  })

  useLayoutEffect(() => {
    if (!open || !buttonRef.current) return
    const rect = buttonRef.current.getBoundingClientRect()
    const left = Math.max(VIEWPORT_MARGIN_PX, Math.min(window.innerWidth - POPOVER_WIDTH_PX - VIEWPORT_MARGIN_PX, rect.right - POPOVER_WIDTH_PX))
    const height = popRef.current?.offsetHeight ?? POPOVER_EST_HEIGHT_PX
    const spaceBelow = window.innerHeight - rect.bottom - VIEWPORT_MARGIN_PX
    const above = spaceBelow < height + 6 && rect.top - VIEWPORT_MARGIN_PX > spaceBelow
    setPos({ left, top: above ? rect.top - 6 : rect.bottom + 6, above })
  }, [open])

  useEffect(() => {
    if (!open) return
    const close = () => setOpen(false)
    function onPointerDown(event: PointerEvent) {
      const target = event.target as Node
      if (rootRef.current?.contains(target) || popRef.current?.contains(target)) return
      close()
    }
    function onOtherOpen(event: Event) {
      if ((event as CustomEvent<string>).detail !== idRef.current) close()
    }
    window.addEventListener(OPEN_EVENT, onOtherOpen)
    function onKey(event: KeyboardEvent) {
      if (event.key === 'Escape') {
        close()
        buttonRef.current?.focus()
      }
    }
    document.addEventListener('pointerdown', onPointerDown)
    document.addEventListener('keydown', onKey)
    window.addEventListener('resize', close)
    window.addEventListener('scroll', close, true)
    return () => {
      document.removeEventListener('pointerdown', onPointerDown)
      document.removeEventListener('keydown', onKey)
      window.removeEventListener(OPEN_EVENT, onOtherOpen)
      window.removeEventListener('resize', close)
      window.removeEventListener('scroll', close, true)
    }
  }, [open])

  const label = state === 'TRIED' ? '해 봤어요' : state === 'HOLD' ? '보류' : '해 볼 일'
  const tone =
    state === 'TRIED'
      ? 'border-base bg-base text-white'
      : state === 'HOLD'
        ? 'border-line-2 bg-rest text-ink-2'
        : 'border-base bg-white text-base-ink'

  return (
    <div ref={rootRef} className="relative">
      <button
        ref={buttonRef}
        type="button"
        aria-haspopup="dialog"
        aria-expanded={open}
        aria-label={`다음에 해 볼 일: ${label}. 눌러서 바꾸기`}
        onClick={() => {
          setError(null)
          if (!open) window.dispatchEvent(new CustomEvent(OPEN_EVENT, { detail: idRef.current }))
          setOpen((prev) => !prev)
        }}
        className={[
          // 눈에 보이는 높이는 24px, 눌리는 영역은 ::before로 44px까지 넓힌다.
          'relative inline-flex h-6 items-center gap-1 whitespace-nowrap rounded-full border px-2.5 t-cap font-medium before:absolute before:-inset-x-1 before:-inset-y-2.5 before:content-[\'\']',
          tone,
        ].join(' ')}
      >
        {state === 'TRIED' ? <CheckIcon width={12} height={12} aria-hidden="true" /> : null}
        {label}
      </button>

      {open
        ? createPortal(
        <div
          ref={popRef}
          role="dialog"
          aria-label="다음에 해 볼 일 상태"
          style={{
            position: 'fixed',
            left: pos?.left ?? 0,
            top: pos?.top ?? 0,
            width: POPOVER_WIDTH_PX,
            transform: pos?.above ? 'translateY(-100%)' : undefined,
            visibility: pos ? 'visible' : 'hidden',
          }}
          className="z-[100] flex flex-col gap-2 rounded-xl border border-line-2 bg-white p-3 shadow-lg"
        >
          <p className="line-clamp-1 font-serif t-sub text-ink">{text}</p>
          <div role="radiogroup" aria-label="다음에 해 볼 일 상태" className="flex flex-col">
            {OPTIONS.map((option) => {
              const selected = (state ?? null) === option.value
              return (
                <button
                  key={option.label}
                  type="button"
                  role="radio"
                  aria-checked={selected}
                  onClick={() => {
                    setError(null)
                    if (!selected) mutation.mutate(option.value)
                    setOpen(false)
                  }}
                  className={[
                    'flex min-h-11 w-full items-center justify-between gap-2 rounded-md px-3 text-left t-sub lg:min-h-10',
                    selected ? 'bg-surface font-semibold text-ink' : 'text-ink-2',
                  ].join(' ')}
                >
                  {option.label}
                  {selected ? <CheckIcon width={14} height={14} className="flex-none text-base" aria-hidden="true" /> : null}
                </button>
              )
            })}
          </div>
        </div>,
        document.body,
      )
        : null}
      {error ? <p className="mt-1 t-cap text-ink-2">{error}</p> : null}
    </div>
  )
}
