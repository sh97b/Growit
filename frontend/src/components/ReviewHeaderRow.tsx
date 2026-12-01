import type { ReactNode } from 'react'
import { ReviewTabs } from './ReviewTabs'

type Props = {
  /** 스크린리더 전용 큰 제목(지난 기록·나의 변화·AI 회고). 시각적으로는 숨긴다(N1). */
  title: string
  /** 탭과 같은 줄 오른쪽 끝에 두는 탭별 주 액션(예: 변화의 [변화 보기]). 없으면 탭만 보인다. */
  action?: ReactNode
  /** true면 action이 탭 오른쪽 남은 폭을 모두 쓴다(웹의 검색·필터 줄). 모바일은 탭 아래에 쌓인다. */
  grow?: boolean
}

/**
 * 돌아보기 머리줄(N1): 탭 박스는 내용 폭만 차지하고, 같은 줄 오른쪽 끝에 탭별 주 액션을 둔다.
 * 큰 페이지 제목은 sr-only로만 남겨 전체 머리줄 높이를 약 7rem 이내로 줄인다.
 */
export function ReviewHeaderRow({ title, action, grow = false }: Props) {
  return (
    <>
      <h1 className="sr-only">{title}</h1>
      {/* 모바일에서 탭 박스(ReviewTabs)가 w-full이라, 오른쪽 action과 한 줄에 같이 두면 폭이
          넘쳐 문서 가로 스크롤과 action 글자 잘림이 생겼다(탭+action을 한 줄에 nowrap으로 배치).
          모바일은 세로로 쌓고(탭 → action), 데스크톱만 한 줄로 되돌린다. */}
      <div className="ui-toolbar flex-col items-stretch gap-2 lg:flex-row lg:items-center lg:justify-between lg:gap-3">
        <ReviewTabs />
        {action ? (
          grow ? (
            <div className="min-w-0 lg:flex-1">{action}</div>
          ) : (
            <div className="flex flex-none items-center justify-end gap-2 lg:justify-start">{action}</div>
          )
        ) : null}
      </div>
    </>
  )
}
