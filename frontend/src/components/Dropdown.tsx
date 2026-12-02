import { useCallback, useEffect, useId, useRef, useState, type KeyboardEvent, type ReactNode } from 'react'
import { useIsDesktop } from '../hooks/useIsDesktop'
import { AnchoredPopover } from './AnchoredPopover'
import { BottomSheet } from './BottomSheet'
import { CheckIcon, ChevronDownIcon, SearchIcon } from './icons'

export type DropdownOption<T extends string> = { value: T; label: string }

type DropdownProps<T extends string> = {
  value: T
  options: DropdownOption<T>[]
  onChange: (value: T) => void
  'aria-label': string
  /** 목록 아래에 덧붙는 내용(예: 기간의 "직접 선택" 날짜 입력, 홈의 "새 분야 추가"). */
  extra?: { show: boolean; content: (close: () => void) => ReactNode }
  /** 알약 모양(작고 둥근 버튼, 예: 홈 한 줄 기록의 분야 선택 "러닝 ▾"). */
  pill?: boolean
  /** 트리거에 현재 선택 대신 보일 고정 글자. */
  triggerLabel?: string
  /** 목록 위에 붙는 작은 제목. */
  heading?: string
}

/** 이 개수를 넘으면 목록 맨 위에 작은 검색 입력을 둔다. */
const SEARCH_THRESHOLD = 8

/**
 * 네이티브 select 대신 쓰는 키보드·스크린리더 접근 가능한 드롭다운(button + role="listbox", 새 라이브러리 없음).
 * 웹은 body 포털 팝오버(목록 높이 최대 min(320px, 뷰포트 여유), 넘치면 안에서만 스크롤), 모바일은 아래에서 올라오는 시트.
 * 열릴 때 선택된 항목이 보이게 스크롤하고, 위·아래로 항목을 옮겨 Enter로 고르고 Esc로 닫는다.
 */
export function Dropdown<T extends string>({ value, options, onChange, extra, pill, triggerLabel, heading, ...aria }: DropdownProps<T>) {
  const [open, setOpen] = useState(false)
  const [query, setQuery] = useState('')
  const [activeIndex, setActiveIndex] = useState(0)
  const triggerRef = useRef<HTMLButtonElement>(null)
  const listRef = useRef<HTMLUListElement>(null)
  const isDesktop = useIsDesktop()
  const listId = useId()
  const current = options.find((option) => option.value === value)
  const searchable = options.length > SEARCH_THRESHOLD
  const visible = searchable && query.trim() ? options.filter((option) => option.label.toLowerCase().includes(query.trim().toLowerCase())) : options

  const close = useCallback(() => {
    setOpen(false)
    setQuery('')
  }, [])

  function openList() {
    setActiveIndex(Math.max(0, options.findIndex((option) => option.value === value)))
    setOpen(true)
  }

  // 열릴 때 선택된 항목이 보이게 가운데로, 이후 활성 항목이 바뀌면 보이는 만큼만 스크롤한다.
  const opened = useRef(false)
  useEffect(() => {
    if (!open) {
      opened.current = false
      return
    }
    const list = listRef.current
    const item = list?.querySelectorAll<HTMLElement>('[role=option]')[activeIndex]
    if (!list || !item) return
    item.scrollIntoView({ block: opened.current ? 'nearest' : 'center' })
    opened.current = true
  }, [open, activeIndex, visible.length])

  function select(option: DropdownOption<T>) {
    onChange(option.value)
    if (!extra?.show) close()
  }

  function onKeyDown(event: KeyboardEvent<HTMLElement>) {
    if (event.key === 'ArrowDown' || event.key === 'ArrowUp') {
      event.preventDefault()
      if (!open) {
        openList()
        return
      }
      const delta = event.key === 'ArrowDown' ? 1 : -1
      setActiveIndex((prev) => Math.min(visible.length - 1, Math.max(0, prev + delta)))
    } else if (event.key === 'Enter' && open) {
      const option = visible[activeIndex]
      if (option) {
        event.preventDefault()
        select(option)
      }
    } else if (event.key === 'Escape' && open) {
      event.stopPropagation()
      close()
      triggerRef.current?.focus()
    }
  }

  const list = (
    <>
      {heading ? <p className="px-3 pb-1 pt-1.5 t-cap font-medium text-ink-3">{heading}</p> : null}
      {searchable ? (
        <div className="relative mb-1.5">
          <SearchIcon width={14} height={14} className="pointer-events-none absolute left-3 top-1/2 -translate-y-1/2 text-ink-3" aria-hidden="true" />
          <input
            type="search"
            autoFocus={isDesktop}
            value={query}
            onChange={(event) => {
              setQuery(event.target.value)
              setActiveIndex(0)
            }}
            placeholder="찾기"
            aria-label={`${aria['aria-label']} 찾기`}
            style={{ paddingLeft: 38 }} // 아이콘(왼쪽 12px + 폭 14px) 뒤에 12px을 둔다. .ui-field의 padding이 유틸리티보다 우선해서 인라인으로 지정한다.
            className="ui-field w-full"
          />
        </div>
      ) : null}
      <ul
        ref={listRef}
        id={listId}
        role="listbox"
        aria-label={aria['aria-label']}
        className="flex max-h-[min(320px,calc(70dvh-9rem))] flex-col overflow-y-auto overscroll-contain scrollbar-thin-fade"
      >
        {visible.length === 0 ? <li className="px-3 py-2 t-sub text-ink-2">맞는 항목이 없어요</li> : null}
        {visible.map((option, index) => (
          <li key={option.value} role="presentation">
            <button
              type="button"
              role="option"
              tabIndex={-1}
              aria-selected={option.value === value}
              onClick={() => select(option)}
              onPointerEnter={() => setActiveIndex(index)}
              className={[
                'flex min-h-[44px] w-full items-center justify-between gap-2 rounded-md px-3 text-left t-sub lg:min-h-10',
                option.value === value ? 'font-semibold text-ink' : 'text-ink-2',
                index === activeIndex ? 'bg-surface' : '',
              ].join(' ')}
            >
              <span className="min-w-0 truncate">{option.label}</span>
              {option.value === value ? <CheckIcon width={14} height={14} className="flex-none text-base" /> : null}
            </button>
          </li>
        ))}
      </ul>
      {extra?.show ? <div className="mt-1.5 border-t border-line pt-1.5">{extra.content(close)}</div> : null}
    </>
  )

  return (
    <div className="relative" onKeyDown={onKeyDown}>
      <button
        ref={triggerRef}
        type="button"
        aria-haspopup="listbox"
        aria-expanded={open}
        aria-label={aria['aria-label']}
        onClick={() => (open ? close() : openList())}
        className={
          pill
            ? 'flex h-[44px] max-w-[min(14rem,60vw)] flex-none items-center gap-1 whitespace-nowrap rounded-full border border-line-2 bg-white px-3 t-sub font-medium text-ink lg:h-9'
            : 'ui-field flex w-full items-center justify-between gap-1.5 whitespace-nowrap font-medium lg:w-auto lg:justify-start'
        }
      >
        <span className="min-w-0 truncate">{triggerLabel ?? current?.label ?? '선택'}</span>
        <ChevronDownIcon width={14} height={14} className="flex-none text-ink-2" />
      </button>

      {open ? (
        isDesktop ? (
          <AnchoredPopover anchorRef={triggerRef} onClose={close} role="presentation" label={aria['aria-label']} minWidth={152} className="p-1.5">
            {list}
          </AnchoredPopover>
        ) : (
          <BottomSheet title={aria['aria-label']} onClose={close}>
            {list}
          </BottomSheet>
        )
      ) : null}
    </div>
  )
}
