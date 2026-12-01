import type { ReactNode } from 'react'
import { Link, useParams } from 'react-router-dom'
import { useQuery, useQueryClient } from '@tanstack/react-query'
import { AiViewCard } from '../components/AiViewCard'
import { ChevronLeftIcon, ChevronRightIcon, RestIcon } from '../components/icons'
import { Loading } from '../components/Loading'
import { Note } from '../components/Note'
import { PageHeader } from '../components/PageLayout'
import { RecordRow } from '../components/RecordRow'
import { ApiError } from '../lib/api'
import { fetchWeeklyOneLiner, type AiViewResult } from '../lib/ai'
import { formatDurationMinutes, formatMonthDay } from '../lib/date'
import { fetchWeekDetail } from '../lib/stats'

const WEEKDAY_LABELS = ['월', '화', '수', '목', '금', '토', '일']

export function WeekDetailPage() {
  const { weekStart } = useParams()
  const queryClient = useQueryClient()

  const detailQuery = useQuery({
    queryKey: ['stats', 'weeks', weekStart],
    queryFn: () => fetchWeekDetail(weekStart!),
    enabled: Boolean(weekStart),
  })

  const hasRecords = (detailQuery.data?.recordedDays ?? 0) > 0
  const weeklyKey = ['ai', 'weekly', weekStart]
  const weeklyQuery = useQuery({
    queryKey: weeklyKey,
    queryFn: () => fetchWeeklyOneLiner({ weekStart: weekStart! }),
    enabled: Boolean(weekStart) && detailQuery.isSuccess && hasRecords,
    retry: false,
  })

  if (detailQuery.isLoading) {
    return <Loading />
  }

  if (detailQuery.isError) {
    return (
      <Note variant="sand">
        {detailQuery.error instanceof ApiError ? detailQuery.error.message : '잠시 후 다시 시도해 주세요'}
      </Note>
    )
  }

  const detail = detailQuery.data
  if (!detail) return null

  // 활동 분야 이름(기록에 나온 분야, 처음 나온 순서). 한 줄에 칩 2개까지, 넘치면 +N.
  const hobbyNames = [...new Set(detail.days.flatMap((day) => day.records.map((record) => record.hobbyName)))]
  const statCard = (label: string, value: ReactNode) => (
    <div className="ui-card flex min-w-0 flex-col justify-center gap-0.5 !p-3 lg:!px-4">
      <span className="t-sub text-ink-2">{label}</span>
      {typeof value === 'string' ? (
        <div className="min-w-0 whitespace-nowrap font-serif text-ink">
          <span className="t-section font-semibold lg:hidden">{value}</span>
          <span className="t-stat hidden lg:inline">{value}</span>
        </div>
      ) : (
        <div className="min-w-0 text-ink">{value}</div>
      )}
    </div>
  )
  const summary = (
    <div className="grid flex-none grid-cols-3 gap-2 lg:gap-4">
      {statCard('기록한 날', `${detail.recordedDays}일`)}
      {statCard('쌓인 시간', formatDurationMinutes(detail.totalMinutes))}
      {statCard(
        '활동 분야',
        hobbyNames.length === 0 ? (
          <span className="t-sub text-ink-2">없어요</span>
        ) : (
          <>
            <div className="flex min-w-0 items-center gap-1.5 overflow-hidden lg:hidden">
              <span className="min-w-0 truncate rounded-full bg-surface px-2.5 py-0.5 font-sans t-sub font-medium">{hobbyNames[0]}</span>
              {hobbyNames.length > 1 ? <span className="flex-none font-sans t-sub font-medium text-ink-2">+{hobbyNames.length - 1}</span> : null}
            </div>
            <div className="hidden min-w-0 items-center gap-1.5 overflow-hidden lg:flex">
              {hobbyNames.slice(0, 2).map((name) => (
                <span key={name} className="min-w-0 max-w-full truncate rounded-full bg-surface px-2.5 py-0.5 font-sans t-sub font-medium">
                  {name}
                </span>
              ))}
              {hobbyNames.length > 2 ? <span className="flex-none font-sans t-sub font-medium text-ink-2">+{hobbyNames.length - 2}</span> : null}
            </div>
          </>
        ),
      )}
    </div>
  )

  const aiCard = hasRecords ? (
    <AiViewCard
      label="이 주의 한 줄"
      question="이 주의 한 줄이 맞나요?"
      isLoading={weeklyQuery.isLoading}
      isError={weeklyQuery.isError}
      error={weeklyQuery.error}
      data={weeklyQuery.data}
      onRetry={() => weeklyQuery.refetch()}
      onChange={(updated: AiViewResult) => queryClient.setQueryData(weeklyKey, updated)}
    />
  ) : (
    <Note variant="calm">쉬어 간 주예요.</Note>
  )

  // 날짜별 묶음. 기록 줄은 지난 기록 탭과 같은 RecordRow(고정 높이)를 쓴다.
  const list = (
    <div className="flex flex-col gap-4">
      {detail.days.map((day) => {
        const weekdayIndex = (new Date(day.date).getDay() + 6) % 7
        const dayLabel = `${WEEKDAY_LABELS[weekdayIndex]} ${formatMonthDay(day.date)}`
        return (
          <section key={day.date} aria-label={dayLabel} className="flex flex-col gap-2">
            <h2 className="t-sub font-semibold text-ink-2">{dayLabel}</h2>
            {day.records.length === 0 ? (
              <p className="flex items-center gap-1.5 t-sub text-ink-2">
                <RestIcon width={14} height={14} />
                쉬어 간 날
              </p>
            ) : (
              day.records.map((record) => (
                <RecordRow
                  key={record.id}
                  recordId={record.id}
                  to={`/records/${record.id}`}
                  headLabel={`${record.hobbyName}${record.minutes != null ? ` · ${record.minutes}분` : ''}`}
                  content={record.content}
                  tags={[]}
                />
              ))
            )}
          </section>
        )
      })}
    </div>
  )

  return (
    <div className="flex flex-col gap-4 lg:min-h-0 lg:flex-1">
      <nav className="flex-none t-sub text-ink-2">
        <Link to="/records" className="inline-flex min-h-11 items-center gap-1 text-ink-2 no-underline">
          <ChevronLeftIcon width={16} height={16} />
          지난 기록
        </Link>
      </nav>

      <PageHeader title={`${formatMonthDay(detail.weekStart)} – ${formatMonthDay(detail.weekEnd)}`} />

      {summary}
      <div className="flex-none">{aiCard}</div>

      <div className="flex flex-col lg:min-h-0 lg:flex-1 lg:overflow-y-auto lg:overflow-x-hidden lg:overscroll-contain scrollbar-thin-fade">{list}</div>

      <div className="flex flex-none items-center justify-between">
        <Link to={`/weeks/${detail.previousWeekStart}`} className="inline-flex min-h-11 items-center gap-1 text-base-ink no-underline">
          <ChevronLeftIcon width={16} height={16} />
          이전 주
        </Link>
        {detail.nextWeekStart ? (
          <Link to={`/weeks/${detail.nextWeekStart}`} className="inline-flex min-h-11 items-center gap-1 text-base-ink no-underline">
            다음 주
            <ChevronRightIcon width={16} height={16} />
          </Link>
        ) : (
          <span />
        )}
      </div>
    </div>
  )
}
