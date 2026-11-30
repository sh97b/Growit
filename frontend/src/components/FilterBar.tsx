import type { ReactNode } from 'react'
import { Dropdown } from './Dropdown'
import { SearchField } from './SearchField'

export type RangeValue = 'ALL' | '30D' | '90D' | 'MONTH' | 'CUSTOM'

export type DateRangeValue = { range: RangeValue; from: string; to: string }

const RANGE_OPTIONS: { value: RangeValue; label: string }[] = [
  { value: 'ALL', label: '전체 기간' },
  { value: '30D', label: '최근 30일' },
  { value: '90D', label: '최근 3개월' },
  { value: 'MONTH', label: '이번 달' },
  { value: 'CUSTOM', label: '직접 선택' },
]

type HobbyOption = { id: number; name: string }

type FilterBarProps = {
  search: { value: string; onChange: (value: string) => void; placeholder?: string }
  hobby: { value: number | null; options: HobbyOption[]; onChange: (value: number | null) => void }
  range: { value: DateRangeValue; onChange: (value: DateRangeValue) => void }
  hasActiveFilter: boolean
  onReset: () => void
  /** 필터 줄 끝(웹)·아래 전체 폭(모바일)에 두는 주 액션(예: 회고의 [새 회고 받기]). */
  trailing?: ReactNode
}

/**
 * 돌아보기 기록·회고 탭이 공유하는 필터 줄(O1 C.2): [검색창] [분야 드롭다운] [기간 드롭다운].
 * 직접 선택을 고르면 드롭다운 패널 안에 날짜 입력 팝오버가 열려 줄 높이를 늘리지 않는다.
 */
export function FilterBar({ search, hobby, range, hasActiveFilter, onReset, trailing }: FilterBarProps) {
  const hobbyOptions = [{ value: 'ALL', label: '전체' }, ...hobby.options.map((h) => ({ value: String(h.id), label: h.name }))]
  const hobbyValue = hobby.value == null ? 'ALL' : String(hobby.value)

  return (
    // Q1 2번: 모바일(폭 1024 미만)은 고정 높이·flex-wrap 대신 세로로 쌓는다(검색창 한 줄, 그 아래
    // [분야][기간] 드롭다운 한 줄) — 줄바꿈이 생겨도 컨테이너 높이가 내용에 맞춰 늘어나 아래 목록을
    // 덮지 않는다. 데스크톱은 기존처럼 한 줄(h-10, 줄바꿈 없음).
    <div className="flex flex-col gap-2 lg:h-10 lg:flex-row lg:flex-nowrap lg:items-center">
      <SearchField value={search.value} onChange={search.onChange} placeholder={search.placeholder ?? '검색'} />

      <div className="grid grid-cols-2 gap-2 lg:flex lg:flex-none lg:items-center">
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
      </div>

      {hasActiveFilter ? (
        <button
          type="button"
          onClick={onReset}
          className="inline-flex h-11 w-fit flex-none items-center t-sub font-medium text-base-ink no-underline rounded-full px-2 -mx-2 hover:bg-[color-mix(in_srgb,var(--color-base)_10%,transparent)] focus-visible:bg-[color-mix(in_srgb,var(--color-base)_10%,transparent)] lg:h-10"
        >
          초기화
        </button>
      ) : null}

      {trailing ? <div className="w-full lg:ml-auto lg:w-auto">{trailing}</div> : null}
    </div>
  )
}
