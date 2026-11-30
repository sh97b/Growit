import { useEffect, useRef, useState } from 'react'
import type { DateRangeValue, RangeValue } from './FilterBar'
import { ChevronDownIcon, XIcon } from './icons'
import { SearchField } from './SearchField'

export type NextStateFilter = 'OPEN' | 'TRIED' | 'HOLD' | null

const RANGE_OPTIONS: { value: RangeValue; label: string }[] = [
  { value: 'ALL', label: '전체' },
  { value: 'MONTH', label: '이번 달' },
  { value: '30D', label: '최근 30일' },
  { value: '90D', label: '최근 3개월' },
  { value: 'CUSTOM', label: '직접 선택' },
]

const NEXT_OPTIONS: { value: NextStateFilter; label: string }[] = [
  { value: null, label: '전체' },
  { value: 'OPEN', label: '해 볼 일 남음' },
  { value: 'TRIED', label: '해 봤어요' },
  { value: 'HOLD', label: '보류' },
]

type Props = {
  search: { value: string; onChange: (value: string) => void }
  hobby: { value: number | null; options: { id: number; name: string }[]; onChange: (value: number | null) => void }
  range: { value: DateRangeValue; onChange: (value: DateRangeValue) => void }
  nextState: { value: NextStateFilter; onChange: (value: NextStateFilter) => void }
  onReset: () => void
  /** 맨 오른쪽(모바일은 필터 버튼 옆)에 놓는 작은 회색 건수. */
  count: string
}

function OptionRow<T extends string | number | null>({
  label,
  options,
  value,
  onChange,
}: {
  label: string
  options: { value: T; label: string }[]
  value: T
  onChange: (value: T) => void
}) {
  return (
    <div role="radiogroup" aria-label={label} className="flex flex-col gap-1.5">
      <p className="t-cap font-medium text-ink-3">{label}</p>
      <div className="flex flex-wrap gap-1.5">
        {options.map((option) => {
          const selected = option.value === value
          return (
            <button
              key={String(option.value)}
              type="button"
              role="radio"
              aria-checked={selected}
              onClick={() => onChange(option.value)}
              className={[
                'inline-flex min-h-11 items-center rounded-full border px-3 t-sub font-medium lg:min-h-9',
                selected ? 'border-base bg-[color-mix(in_srgb,var(--color-base)_14%,white)] text-ink' : 'border-line-2 bg-white text-ink-2',
              ].join(' ')}
            >
              {option.label}
            </button>
          )
        })}
      </div>
    </div>
  )
}

/**
 * 지난 기록 탭의 도구 줄. 웹은 [검색창] [필터 ▾] … [기록 N개]만 두고(분야·기간·제안 상태는 필터 팝오버 안),
 * 모바일은 검색창 한 줄 + 아래 줄에 [필터 ▾]와 건수를 둔다. 선택은 즉시 적용된다.
 */
export function RecordsFilterBar({ search, hobby, range, nextState, onReset, count }: Props) {
  const [open, setOpen] = useState(false)
  const rootRef = useRef<HTMLDivElement>(null)
  const activeCount = (hobby.value != null ? 1 : 0) + (range.value.range !== 'ALL' ? 1 : 0) + (nextState.value ? 1 : 0)

  useEffect(() => {
    if (!open) return
    function onPointerDown(event: PointerEvent) {
      if (rootRef.current && !rootRef.current.contains(event.target as Node)) setOpen(false)
    }
    function onKey(event: KeyboardEvent) {
      if (event.key === 'Escape') setOpen(false)
    }
    document.addEventListener('pointerdown', onPointerDown)
    document.addEventListener('keydown', onKey)
    return () => {
      document.removeEventListener('pointerdown', onPointerDown)
      document.removeEventListener('keydown', onKey)
    }
  }, [open])

  const hobbyOptions: { value: number | null; label: string }[] = [
    { value: null, label: '전체' },
    ...hobby.options.map((h) => ({ value: h.id as number | null, label: h.name })),
  ]

  return (
    <div className="flex min-w-0 flex-col gap-2 lg:flex-row lg:items-center lg:gap-3">
      <SearchField value={search.value} onChange={search.onChange} placeholder="기록 내용 검색" />

      <div className="flex min-w-0 items-center justify-between gap-3 lg:contents">
        <div ref={rootRef} className="relative flex-none">
          <button
            type="button"
            aria-haspopup="dialog"
            aria-expanded={open}
            onClick={() => setOpen((prev) => !prev)}
            className="flex h-11 items-center gap-1.5 whitespace-nowrap rounded-lg border border-line-2 bg-white px-3 t-sub font-medium text-ink lg:h-10"
          >
            {activeCount > 0 ? `필터 ${activeCount}` : '필터'}
            <ChevronDownIcon width={14} height={14} className="flex-none text-ink-2" />
          </button>

          {open ? (
            <div
              role="dialog"
              aria-label="필터"
              className="absolute left-0 top-full z-20 mt-1.5 flex w-80 max-w-[calc(100vw-2.5rem)] flex-col gap-4 rounded-xl border border-line-2 bg-white p-4 shadow-sm lg:left-auto lg:right-0"
            >
              <OptionRow label="분야" options={hobbyOptions} value={hobby.value} onChange={hobby.onChange} />
              <div className="flex flex-col gap-2">
                <OptionRow
                  label="기간"
                  options={RANGE_OPTIONS}
                  value={range.value.range}
                  onChange={(value) => range.onChange({ ...range.value, range: value })}
                />
                {range.value.range === 'CUSTOM' ? (
                  <div className="flex flex-wrap items-center gap-1.5">
                    <input
                      type="date"
                      value={range.value.from}
                      onChange={(event) => range.onChange({ ...range.value, from: event.target.value })}
                      aria-label="시작 날짜"
                      className="h-10 w-[8.5rem] rounded-md border border-line-2 bg-white px-2 t-sub text-ink"
                    />
                    <span className="text-ink-2">–</span>
                    <input
                      type="date"
                      value={range.value.to}
                      onChange={(event) => range.onChange({ ...range.value, to: event.target.value })}
                      aria-label="종료 날짜"
                      className="h-10 w-[8.5rem] rounded-md border border-line-2 bg-white px-2 t-sub text-ink"
                    />
                  </div>
                ) : null}
              </div>
              <OptionRow label="제안 상태" options={NEXT_OPTIONS} value={nextState.value} onChange={nextState.onChange} />
              <div className="flex justify-end border-t border-line pt-3">
                <button
                  type="button"
                  disabled={activeCount === 0}
                  onClick={onReset}
                  className="inline-flex min-h-11 items-center rounded-full px-3 t-sub font-medium text-base-ink hover:bg-[color-mix(in_srgb,var(--color-base)_10%,transparent)] disabled:opacity-40 lg:min-h-9"
                >
                  모두 해제
                </button>
              </div>
            </div>
          ) : null}
        </div>

        <span className="flex-none whitespace-nowrap t-cap text-ink-3 lg:ml-auto">{count}</span>
      </div>
    </div>
  )
}

/** 선택된 필터를 칩 한 줄로 보여 주고, × 로 하나씩 해제한다. 필터가 없으면 아무것도 그리지 않는다(높이도 쓰지 않는다). */
export function ActiveFilterChips({ chips }: { chips: { key: string; label: string; onRemove: () => void }[] }) {
  if (chips.length === 0) return null
  return (
    <div className="flex flex-none flex-wrap items-center gap-2" aria-label="적용 중인 필터">
      {chips.map((chip) => (
        <button
          key={chip.key}
          type="button"
          onClick={chip.onRemove}
          aria-label={`${chip.label} 필터 해제`}
          className="inline-flex min-h-9 items-center gap-1.5 rounded-full border border-line-2 bg-white px-3 t-sub font-medium text-ink"
        >
          {chip.label}
          <XIcon width={12} height={12} aria-hidden="true" />
        </button>
      ))}
    </div>
  )
}
