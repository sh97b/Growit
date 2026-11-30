import { useEffect, useId, useLayoutEffect, useRef, useState } from 'react'
import { CheckIcon, ChevronDownIcon } from './icons'

export type DropdownOption<T extends string> = { value: T; label: string }

type DropdownProps<T extends string> = {
  value: T
  options: DropdownOption<T>[]
  onChange: (value: T) => void
  'aria-label': string
  /** 팝오버 하나를 드롭다운 패널 아래에 추가로 띄운다(예: 기간의 "직접 선택" 날짜 입력). */
  extra?: { show: boolean; content: (close: () => void) => React.ReactNode }
  /** 알약 모양(작고 둥근 버튼, 예: 홈 한 줄 기록의 분야 선택 "러닝 ▾"). 기본은 ReviewToolbar류의 각진 버튼. */
  pill?: boolean
  /** 트리거에 현재 선택 대신 보일 고정 글자(예: "필터"). */
  triggerLabel?: string
  /** 팝오버 목록 위에 붙는 작은 제목(예: 필터 묶음의 조건 이름). */
  heading?: string
}

/**
 * 네이티브 select 대신 쓰는 가벼운 키보드·스크린리더 접근 가능한 드롭다운(O1 C.2, R1 1번).
 * 새 라이브러리 없이 button + role="listbox" 패턴으로 직접 구현한다. 팝오버는 항상 absolute로
 * 떠서(aria-expanded만 바뀜) 아래 요소를 밀지 않는다.
 */
export function Dropdown<T extends string>({ value, options, onChange, extra, pill, triggerLabel, heading, ...aria }: DropdownProps<T>) {
  const [open, setOpen] = useState(false)
  const rootRef = useRef<HTMLDivElement>(null)
  const popoverRef = useRef<HTMLDivElement>(null)
  // 화면 오른쪽 가장자리에 붙은 트리거는 팝업이 여백 밖으로 넘치지 않게 오른쪽 정렬로 연다(기본은 왼쪽 정렬).
  const [alignRight, setAlignRight] = useState(false)
  const listId = useId()
  const current = options.find((option) => option.value === value)

  useEffect(() => {
    if (!open) return
    function handlePointerDown(event: PointerEvent) {
      if (rootRef.current && !rootRef.current.contains(event.target as Node)) setOpen(false)
    }
    function handleKey(event: KeyboardEvent) {
      if (event.key === 'Escape') setOpen(false)
    }
    document.addEventListener('pointerdown', handlePointerDown)
    document.addEventListener('keydown', handleKey)
    return () => {
      document.removeEventListener('pointerdown', handlePointerDown)
      document.removeEventListener('keydown', handleKey)
    }
  }, [open])

  useLayoutEffect(() => {
    if (!open) {
      setAlignRight(false)
      return
    }
    const pop = popoverRef.current
    if (!pop) return
    const rect = pop.getBoundingClientRect()
    // 팝업이 왼쪽 정렬일 때 오른쪽 가장자리 8px 안쪽을 넘으면 오른쪽 정렬로 바꾼다.
    if (!alignRight && rect.right > window.innerWidth - 8) setAlignRight(true)
  }, [open, alignRight])

  function moveFocus(delta: number) {
    const index = options.findIndex((option) => option.value === value)
    const nextIndex = Math.min(options.length - 1, Math.max(0, (index === -1 ? 0 : index) + delta))
    onChange(options[nextIndex].value)
  }

  return (
    <div ref={rootRef} className="relative">
      <button
        type="button"
        aria-haspopup="listbox"
        aria-expanded={open}
        aria-label={aria['aria-label']}
        onClick={() => setOpen((prev) => !prev)}
        onKeyDown={(event) => {
          if (event.key === 'ArrowDown') {
            event.preventDefault()
            if (!open) setOpen(true)
            else moveFocus(1)
          } else if (event.key === 'ArrowUp') {
            event.preventDefault()
            moveFocus(-1)
          }
        }}
        className={
          pill
            ? 'flex h-9 flex-none items-center gap-1 whitespace-nowrap rounded-full border border-line-2 bg-white px-3 t-sub font-medium text-ink'
            : 'flex h-10 w-full min-h-11 items-center justify-between gap-1.5 whitespace-nowrap rounded-lg border border-line-2 bg-white px-3 t-sub font-medium text-ink lg:w-auto lg:min-h-10 lg:justify-start'
        }
      >
        {triggerLabel ?? current?.label ?? '선택'}
        <ChevronDownIcon width={14} height={14} className="flex-none text-ink-2" />
      </button>

      {open ? (
        <div
          ref={popoverRef}
          className={[
            'absolute top-full z-20 mt-1.5 min-w-[9.5rem] rounded-lg border border-line-2 bg-white p-1.5 shadow-sm',
            alignRight ? 'right-0' : 'left-0',
          ].join(' ')}
        >
          {heading ? <p className="px-3 pb-1 pt-1.5 t-cap font-medium text-ink-3">{heading}</p> : null}
          <ul id={listId} role="listbox" aria-label={aria['aria-label']} className="flex flex-col">
            {options.map((option) => (
              <li key={option.value} role="presentation">
                <button
                  type="button"
                  role="option"
                  aria-selected={option.value === value}
                  onClick={() => {
                    onChange(option.value)
                    if (!extra?.show) setOpen(false)
                  }}
                  className={[
                    'flex min-h-10 w-full items-center justify-between gap-2 rounded-md px-3 text-left t-sub',
                    option.value === value ? 'bg-surface font-semibold text-ink' : 'text-ink-2',
                  ].join(' ')}
                >
                  {option.label}
                  {option.value === value ? <CheckIcon width={14} height={14} className="flex-none text-base" /> : null}
                </button>
              </li>
            ))}
          </ul>
          {extra?.show ? (
            <div className="mt-1.5 border-t border-line pt-1.5">{extra.content(() => setOpen(false))}</div>
          ) : null}
        </div>
      ) : null}
    </div>
  )
}
