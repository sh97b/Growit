/** 성장 차트의 축·눈금 계산. 화면 부품과 분리해 둔다(순수 함수). */

import { formatLocalDate } from './date'

/** 오늘이 속한 주의 월요일. */
export function currentWeekStart(): string {
  const now = new Date()
  const offset = (now.getDay() + 6) % 7
  now.setDate(now.getDate() - offset)
  return formatLocalDate(now)
}
