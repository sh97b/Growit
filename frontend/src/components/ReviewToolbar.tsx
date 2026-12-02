import type { ReactNode } from 'react'
import { ReviewTabs } from './ReviewTabs'
import { SearchField } from './SearchField'

type Props = {
  /** 스크린리더 전용 큰 제목(지난 기록·나의 변화·AI 회고). */
  title: string
  /** 기록·회고 탭의 검색창. 변화 탭은 넘기지 않아 자리를 비운다. */
  search?: { value: string; onChange: (value: string) => void; placeholder: string }
  /** [조건] 버튼(ConditionFilter). 탭(또는 검색창) 바로 오른쪽에 붙는다. */
  condition?: ReactNode
  /** 맨 오른쪽 탭별 보조 버튼·안내(변화: 주 요약 등, 회고: 진행 안내). */
  aside?: ReactNode
}

/**
 * 돌아보기 세 탭(기록·변화·회고)의 도구 줄. 세 탭이 같은 컴포넌트·같은 높이(웹 56px)·같은 위치를 쓴다.
 * 웹: 검색창이 있는 탭(기록·회고)은 [탭] … [검색창][조건]으로 우측 끝에 붙이고, 변화 탭은 [탭][조건] … [보조]. 모바일: 탭 줄 아래에 [검색창][조건] 한 줄(검색창이 없으면 [조건][보조]).
 */
export function ReviewToolbar({ title, search, condition, aside }: Props) {
  return (
    <>
      <h1 className="sr-only">{title}</h1>
      <div className="flex flex-none flex-col gap-2 lg:h-[56px] lg:flex-row lg:items-center lg:gap-3">
        <ReviewTabs />
        {search || condition || aside ? (
          <div className="flex min-w-0 items-center gap-2 lg:contents">
            {search ? (
              <div className="min-w-0 flex-1 lg:ml-auto lg:w-[360px] lg:flex-none">
                <SearchField value={search.value} onChange={search.onChange} placeholder={search.placeholder} />
              </div>
            ) : null}
            {condition}
            {aside ? <div className="flex flex-none items-center gap-2 ml-auto">{aside}</div> : null}
          </div>
        ) : null}
      </div>
    </>
  )
}
