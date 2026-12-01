import { apiRequest } from './api'
import { formatDurationMinutes, formatMonthDay } from './date'
import type { GrowthPeriod } from './growth'

export type TrendWeek = {
  start: string
  days: number
  minutes: number
  records: number
  good: number
  neutral: number
  hard: number
  none: number
  achievements: number
}

export type TrendMarkerType = 'COACH' | 'ACHIEVEMENT' | 'STEP_DONE'

export type TrendMarker = { date: string; type: TrendMarkerType; label: string; refId: number }

export type TrendPeriod = {
  days: number
  minutes: number
  goodRatio: number | null
  achievements: number
  triedCount: number
  roadmapDone: number
  roadmapTotal: number
}

export type GrowthTrend = {
  weeks: TrendWeek[]
  markers: TrendMarker[]
  signals: { recent4: TrendPeriod; prev4: TrendPeriod; enoughData: boolean }
}

export type TrendMetric = 'days' | 'minutes' | 'goodRatio'

/** 기간 선택을 주 수로 바꾼다(서버는 4~26주). */
export function weeksForPeriod(period: GrowthPeriod): number {
  if (period === 'MONTH') return 6
  if (period === 'THREE_MONTHS') return 12
  return 26
}

export function fetchGrowthTrend(params: { hobbyId: number | null; weeks: number }) {
  const query = new URLSearchParams({ weeks: String(params.weeks) })
  if (params.hobbyId != null) query.set('hobbyId', String(params.hobbyId))
  return apiRequest<GrowthTrend>(`/api/stats/growth/trend?${query.toString()}`)
}

/** 감정을 남긴 기록 중 좋은 감정의 비율(0~1). 감정을 남긴 기록이 없으면 null. */
export function goodRatioOf(week: Pick<TrendWeek, 'good' | 'neutral' | 'hard'>): number | null {
  const total = week.good + week.neutral + week.hard
  return total === 0 ? null : week.good / total
}

export function percentText(ratio: number | null): string {
  return ratio == null ? '-' : `${Math.round(ratio * 100)}%`
}

export function metricValue(week: TrendWeek, metric: TrendMetric): number | null {
  if (metric === 'days') return week.days
  if (metric === 'minutes') return week.minutes
  return goodRatioOf(week)
}

export function metricText(value: number | null, metric: TrendMetric): string {
  if (value == null) return '-'
  if (metric === 'days') return `${value}일`
  if (metric === 'minutes') return formatDurationMinutes(value)
  return percentText(value)
}

export const METRIC_LABEL: Record<TrendMetric, string> = {
  days: '기록한 날',
  minutes: '쌓인 시간',
  goodRatio: '좋은 감정 비율',
}

export const MARKER_LABEL: Record<TrendMarkerType, string> = {
  COACH: '회고 받음',
  ACHIEVEMENT: '해낸 기록',
  STEP_DONE: '로드맵 단계 완료',
}

/** 그 주(월~일)에 속하는 마커의 종류별 개수. */
export function markersOfWeek(markers: TrendMarker[], weekStart: string): TrendMarker[] {
  const end = new Date(`${weekStart}T00:00:00`)
  end.setDate(end.getDate() + 7)
  const endIso = `${end.getFullYear()}-${String(end.getMonth() + 1).padStart(2, '0')}-${String(end.getDate()).padStart(2, '0')}`
  return markers.filter((marker) => marker.date >= weekStart && marker.date < endIso)
}

/** "11월 16일 주 · 4일 · 4시간 45분 · 회고 받음". */
export function weekTooltip(week: TrendWeek, metric: TrendMetric, weekMarkers: TrendMarker[], isCurrent: boolean): string {
  const parts = [`${formatMonthDay(week.start)} 주`, `${week.days}일`, formatDurationMinutes(week.minutes)]
  if (metric === 'goodRatio') parts.push(`좋은 감정 ${percentText(goodRatioOf(week))}`)
  for (const type of new Set(weekMarkers.map((marker) => marker.type))) parts.push(MARKER_LABEL[type])
  if (isCurrent) parts.push('이번 주(진행 중)')
  return parts.join(' · ')
}

export type Change = { kind: 'up' | 'down' | 'same'; text: string }

/** 증감은 숫자 차이만 말한다. 같으면 '같아요'. */
export function changeOf(recent: number, prev: number, format: (diff: number) => string): Change {
  const diff = recent - prev
  if (diff === 0) return { kind: 'same', text: '같아요' }
  return { kind: diff > 0 ? 'up' : 'down', text: format(Math.abs(diff)) }
}
