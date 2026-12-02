import { Outlet } from 'react-router-dom'

/**
 * 돌아보기 세 탭(기록·변화·회고)의 공통 바깥 틀. 탭 박스는 더 이상 여기서 그리지 않는다(N1) —
 * 탭별 주 액션(예: 변화의 [변화 보기])을 탭과 같은 줄 오른쪽에 둬야 해서, 각 페이지가 직접
 * ReviewHeaderRow를 그린다. 여기서는 min-h-0/flex-1 체인만 이어서 안쪽 열이 필요할 때만
 * 스크롤되게 한다(문서 스크롤 방지).
 */
export function ReviewSectionLayout() {
  return (
    // 모바일: 본문 틀(AppLayout)의 아래 여백 7rem은 FAB용인데 탭바는 본문 밖이라, 돌아보기 목록 아래가 텅 비어 보였다. 마지막 줄 아래 1.5rem(24px)만 남기고 줄인다.
    <div className="flex flex-col gap-4 max-lg:-mb-[5.5rem] lg:min-h-0 lg:flex-1">
      <Outlet />
    </div>
  )
}
