import { ReviewToolbar } from './ReviewToolbar'

/** 도구가 없는 상태(AI 꺼짐·분야 없음 등)의 돌아보기 머리줄. 탭 위치는 ReviewToolbar와 같다. */
export function ReviewHeaderRow({ title }: { title: string }) {
  return <ReviewToolbar title={title} />
}
