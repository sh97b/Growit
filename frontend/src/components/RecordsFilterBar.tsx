import { useEffect, useState } from 'react'
import { Dropdown } from './Dropdown'
import type { DateRangeValue, RangeValue } from './FilterBar'
import { SearchIcon, XIcon } from './icons'

export type NextStateFilter = 'OPEN' | 'TRIED' | 'HOLD' | null

const RANGE_OPTIONS: { value: RangeValue; label: string }[] = [
  { value: 'ALL', label: '전체 기간' },
  { value: '30D', label: '최근 30일' },
  { value: 'MONTH', label: '이번 달' },
  { value: 'CUSTOM', label: '직접 선택' },
]

type NextOption = 'ALL' | 'OPEN' | 'TRIED' | 'HOLD'
const NEXT_OPTIONS: { value: NextOption; label: string }[] = [
  { value: 'ALL', label: '전체' },
  { value: 'OPEN', label: '해 볼 일 남음' },
  { value: 'TRIED', label: '해 봤어요' },
  { value: 'HOLD', label: '보류' },
]

type Props = {
  search: { value: string; onChange: (value: string) => void }
  hobby: { value: number | null; options: { id: number; name: string }[]; onChange: (value: number | null) => void }
  range: { value: DateRangeValue; onChange: (value: DateRangeValue) => void }
  nextState: { value: NextStateFilter; onChange: (value: NextStateFilter) => void }
  /** 웹은 맨 오른쪽, 모바일은 숨김. */
  trailing?: string
}

/**
 * 지난 기록 탭의 필터 줄. 웹은 탭 줄 오른쪽에 [검색창(가변, 최소 240px)] [분야] [기간] [필터] [건수]를 한 줄로,
 * 모바일은 검색창 한 줄 + 드롭다운 세 칸으로 쌓는다. 분야·기간 외 조건(제안 상태)은 "필터" 드롭다운 하나에 모은다.
 */
export function RecordsFilterBar({ search, hobby, range, nextState, trailing }: Props) {
  const hobbyOptions = [{ value: 'ALL', label: '전체' }, ...hobby.options.map((h) => ({ value: String(h.id), label: h.name }))]
  const hobbyValue = hobby.value == null ? 'ALL' : String(hobby.value)

  // 입력은 바로 보여 주고 상위(URL·쿼리) 반영만 300ms 늦춘다(FilterBar와 같은 방식).
  const [draft, setDraft] = useState(search.value)
  useEffect(() => {
    setDraft(search.value)
  }, [search.value])
  useEffect(() => {
    if (draft === search.value) return
    const timer = setTimeout(() => search.onChange(draft), 300)
    return () => clearTimeout(timer)
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [draft])

  return (
    <div className="flex min-w-0 flex-col gap-2 lg:flex-row lg:items-center lg:gap-2">
      <div className="relative h-11 w-full flex-none lg:h-10 lg:w-auto lg:min-w-[15rem] lg:flex-1">
        <SearchIcon width={16} height={16} className="pointer-events-none absolute left-3 top-1/2 -translate-y-1/2 text-ink-3" />
        <input
          type="search"
          value={draft}
          onChange={(event) => setDraft(event.target.value)}
          placeholder="기록 내용 검색"
          aria-label="기록 내용 검색"
          className="h-11 w-full rounded-lg border border-line-2 bg-white pl-9 pr-9 t-sub text-ink placeholder:text-ink-3 lg:h-10"
        />
        {draft ? (
          <button
            type="button"
            onClick={() => setDraft('')}
            aria-label="검색어 지우기"
            className="absolute right-1.5 top-1/2 inline-flex h-8 w-8 -translate-y-1/2 items-center justify-center rounded-full text-ink-2"
          >
            <XIcon width={14} height={14} />
          </button>
        ) : null}
      </div>

      <div className="grid grid-cols-3 gap-2 lg:flex lg:flex-none lg:items-center">
        <Dropdown
          aria-label="분야"
          value={hobbyValue}
          options={hobbyOptions}
          onChange={(value) => hobby.onChange(value === 'ALL' ? null : Number(value))}
        />
        <Dropdown
          aria-label="기간"
          value={range.value.range}
          options={RANGE_OPTIONS}
          onChange={(value) => range.onChange({ ...range.value, range: value })}
          extra={{
            show: range.value.range === 'CUSTOM',
            content: () => (
              <div className="flex flex-wrap items-center gap-1.5 p-1">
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
            ),
          }}
        />
        <Dropdown
          aria-label="필터"
          heading="다음에 해 볼 일"
          triggerLabel={nextState.value ? '필터 1' : '필터'}
          value={(nextState.value ?? 'ALL') as NextOption}
          options={NEXT_OPTIONS}
          onChange={(value) => nextState.onChange(value === 'ALL' ? null : value)}
        />
      </div>

      {trailing ? <span className="hidden flex-none whitespace-nowrap t-cap text-ink-2 lg:inline">{trailing}</span> : null}
    </div>
  )
}

/** 선택된 필터를 칩으로 보여 주고, 하나씩 또는 한 번에 해제한다. */
export function ActiveFilterChips({
  chips,
  onClearAll,
}: {
  chips: { key: string; label: string; onRemove: () => void }[]
  onClearAll: () => void
}) {
  if (chips.length === 0) return null
  return (
    <div className="flex flex-wrap items-center gap-2" aria-label="적용 중인 필터">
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
      <button
        type="button"
        onClick={onClearAll}
        className="inline-flex min-h-9 items-center rounded-full px-2 t-sub font-medium text-base-ink hover:bg-[color-mix(in_srgb,var(--color-base)_10%,transparent)]"
      >
        모두 해제
      </button>
    </div>
  )
}
