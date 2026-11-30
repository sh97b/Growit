import { useEffect, useState } from 'react'
import { SearchIcon, XIcon } from './icons'

/**
 * 돌아보기 기록·회고 탭이 같이 쓰는 검색 입력. 입력은 바로 보여 주고, 상위(URL·쿼리)로의 반영만 300ms 늦춰
 * 매 글자마다 요청이 나가지 않게 한다. 바깥에서 값이 바뀌면(초기화 등) 입력칸도 맞춘다.
 * 웹 폭은 두 탭이 같도록 여기서만 정한다.
 */
export function SearchField({ value, onChange, placeholder = '검색' }: { value: string; onChange: (value: string) => void; placeholder?: string }) {
  const [draft, setDraft] = useState(value)
  useEffect(() => {
    setDraft(value)
  }, [value])
  useEffect(() => {
    if (draft === value) return
    const timer = setTimeout(() => onChange(draft), 300)
    return () => clearTimeout(timer)
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [draft])

  return (
    <div className="relative h-11 w-full flex-none lg:h-10 lg:w-[clamp(10rem,19vw,22rem)] lg:max-w-full">
      <SearchIcon width={16} height={16} className="pointer-events-none absolute left-3 top-1/2 -translate-y-1/2 text-ink-3" />
      <input
        type="search"
        value={draft}
        onChange={(event) => setDraft(event.target.value)}
        placeholder={placeholder}
        aria-label={placeholder}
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
  )
}
