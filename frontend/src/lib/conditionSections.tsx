import type { ConditionSection } from '../components/ConditionFilter'

export type RangeValue = 'ALL' | '30D' | '90D' | 'MONTH' | 'CUSTOM'

export type DateRangeValue = { range: RangeValue; from: string; to: string }

export const RANGE_LABEL: Record<string, string> = { '30D': '최근 30일', '90D': '최근 3개월', MONTH: '이번 달', CUSTOM: '직접 선택한 기간' }

const RANGE_OPTIONS: { value: string; label: string }[] = [
  { value: 'ALL', label: '전체' },
  { value: 'MONTH', label: '이번 달' },
  { value: '30D', label: '최근 30일' },
  { value: '90D', label: '최근 3개월' },
  { value: 'CUSTOM', label: '직접 선택' },
]

/** 분야 섹션(전체 + 활동 분야). 값이 null이면 전체. */
export function hobbySection(value: number | null, options: { id: number; name: string }[], onChange: (value: number | null) => void): ConditionSection {
  return {
    key: 'hobby',
    label: '분야',
    options: [{ value: 'ALL', label: '전체' }, ...options.map((hobby) => ({ value: String(hobby.id), label: hobby.name }))],
    value: value == null ? 'ALL' : String(value),
    onChange: (next) => onChange(next === 'ALL' ? null : Number(next)),
  }
}

/** 기간 섹션. 직접 선택이면 날짜 입력 두 칸이 섹션 안에 붙는다. */
export function rangeSection(value: DateRangeValue, onChange: (value: DateRangeValue) => void): ConditionSection {
  return {
    key: 'range',
    label: '기간',
    options: RANGE_OPTIONS,
    value: value.range,
    onChange: (next) => onChange({ ...value, range: next as RangeValue }),
    extra:
      value.range === 'CUSTOM' ? (
        <div className="flex flex-wrap items-center gap-1.5">
          <input
            type="date"
            value={value.from}
            onChange={(event) => onChange({ ...value, from: event.target.value })}
            aria-label="시작 날짜"
            className="ui-field w-[8.5rem]"
          />
          <span className="text-ink-2">–</span>
          <input
            type="date"
            value={value.to}
            onChange={(event) => onChange({ ...value, to: event.target.value })}
            aria-label="종료 날짜"
            className="ui-field w-[8.5rem]"
          />
        </div>
      ) : null,
  }
}
