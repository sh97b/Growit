import { useMemo, useState, type KeyboardEvent, type ReactNode } from 'react'
import { Link } from 'react-router-dom'
import { ChangeSignals } from '../components/ChangeSignals'
import { FeelingAreaChart } from '../components/FeelingAreaChart'
import { BarChart, ChartCard, DataTable, HBarChart, Legend, Swatch, type BarItem } from '../components/GrowthCharts'
import { MarkerLegend, TrendLineChart } from '../components/TrendLineChart'
import { Dropdown } from '../components/Dropdown'
import { Loading } from '../components/Loading'
import { Note } from '../components/Note'
import { useGrowth } from '../hooks/useGrowth'
import { useGrowthTrend } from '../hooks/useGrowthTrend'
import { useHobbies } from '../hooks/useHobbies'
import { CHART_COLORS } from '../lib/chartColors'
import { countAxis, currentWeekStart } from '../lib/chartAxis'
import { formatDurationMinutes, formatMonthDay, formatYearMonthDay } from '../lib/date'
import {
  PERIOD_OPTIONS,
  filterTopics,
  readGrowthFilter,
  writeGrowthFilter,
  type Growth,
  type GrowthFilter,
  type GrowthPeriod,
} from '../lib/growth'
import {
  METRIC_LABEL,
  MARKER_LABEL,
  goodRatioOf,
  markersOfWeek,
  metricText,
  metricValue,
  percentText,
  weeksForPeriod,
  type GrowthTrend,
  type TrendMetric,
  type TrendMarkerType,
} from '../lib/growthTrend'

type TabKey = 'flow' | 'hobby' | 'feeling' | 'rhythm'

const TABS: { key: TabKey; label: string }[] = [
  { key: 'flow', label: '성장 흐름' },
  { key: 'hobby', label: '분야별' },
  { key: 'feeling', label: '감정' },
  { key: 'rhythm', label: '요일·주제' },
]

const METRICS: TrendMetric[] = ['days', 'minutes', 'goodRatio']

const WEEKDAY_LABELS = ['월', '화', '수', '목', '금', '토', '일']

/** 차트가 의미 있으려면 기록이 어느 정도는 있어야 한다. */
const MIN_RECORDS_FOR_CHARTS = 3

const GOOD_LABEL = '좋아요'
const NEUTRAL_LABEL = '보통이에요'
const HARD_LABEL = '힘들어요'

const DIRECTION_LABEL = { GOOD: GOOD_LABEL, NEUTRAL: NEUTRAL_LABEL, HARD: HARD_LABEL } as const
const DIRECTION_COLOR = { GOOD: CHART_COLORS.good, NEUTRAL: CHART_COLORS.neutral, HARD: CHART_COLORS.hard } as const

const MAX_TOPICS = 6
const MIN_TOPICS = 3
const SPARK_WEEKS = 12

function weekLabel(isoDate: string): string {
  return `${formatMonthDay(isoDate)} 주`
}

function TooFew() {
  return <p className="py-6 t-body text-ink-2">기록이 조금 더 쌓이면 보여 드릴게요</p>
}

/** 웹: 한 화면(페이지 스크롤 없음)에 카드들을 나란히 두고, 카드 높이는 남는 공간으로 정한다. */
function Panel({ children }: { children: ReactNode }) {
  return <div className="grid gap-4 lg:min-h-0 lg:flex-1 lg:grid-cols-2 lg:grid-rows-[minmax(0,1fr)]">{children}</div>
}

function FlowTab({ trend, growth }: { trend: GrowthTrend; growth: Growth | undefined }) {
  const [metric, setMetric] = useState<TrendMetric>('days')
  const [tableView, setTableView] = useState(false)
  const currentWeek = currentWeekStart()
  const weeks = trend.weeks
  const hasCurrent = weeks.some((week) => week.start === currentWeek)
  const markerTypes = useMemo(() => [...new Set(trend.markers.map((marker) => marker.type))] as TrendMarkerType[], [trend.markers])

  const last = weeks[weeks.length - 1]
  const ariaLabel = last
    ? `${METRIC_LABEL[metric]} 주별 꺾은선 그래프, ${weeks.length}주. 이번 주는 ${metricText(metricValue(last, metric), metric)}`
    : `${METRIC_LABEL[metric]} 주별 꺾은선 그래프`

  const tableData = {
    headers: ['주', '기록한 날', '쌓인 시간', '좋은 감정 비율', '표시'],
    numeric: [1, 2, 3],
    rows: weeks.map((week) => [
      weekLabel(week.start),
      `${week.days}일`,
      formatDurationMinutes(week.minutes),
      percentText(goodRatioOf(week)),
      [...new Set(markersOfWeek(trend.markers, week.start).map((marker) => MARKER_LABEL[marker.type]))].join(', ') || '-',
    ]),
  }

  return (
    <div className="grid gap-4 lg:min-h-0 lg:flex-1 lg:grid-cols-[62fr_38fr] lg:grid-rows-[minmax(0,1fr)]">
      <section aria-label="주별 흐름" className="ui-card flex min-w-0 flex-col gap-3 lg:min-h-0">
        <div className="flex flex-none flex-wrap items-center justify-between gap-2">
          <h2 className="t-section">주별 흐름</h2>
          <div role="group" aria-label="보는 기준" className="ui-seg">
            {METRICS.map((key) => (
              <button key={key} type="button" aria-pressed={metric === key} onClick={() => setMetric(key)}>
                {METRIC_LABEL[key]}
              </button>
            ))}
          </div>
        </div>
        {tableView ? (
          <div className="flex h-64 min-h-0 flex-col lg:h-auto lg:flex-1">
            <DataTable caption="주별 흐름" data={tableData} />
          </div>
        ) : (
          <TrendLineChart weeks={weeks} markers={trend.markers} metric={metric} currentWeek={currentWeek} ariaLabel={ariaLabel} />
        )}
        <div className="flex flex-none flex-wrap items-center justify-between gap-x-4 gap-y-1">
          <MarkerLegend types={markerTypes} showCurrent={hasCurrent && !tableView} />
          <button type="button" aria-pressed={tableView} onClick={() => setTableView((prev) => !prev)} className="ui-btn ui-btn--ghost">
            {tableView ? '그래프로 보기' : '표로 보기'}
          </button>
        </div>
      </section>
      <div className="flex min-h-0 min-w-0 flex-col">
        <ChangeSignals trend={trend} summary={growth?.summary} />
      </div>
    </div>
  )
}

function Spark({ hobbyId }: { hobbyId: number }) {
  const { data } = useGrowthTrend(hobbyId, SPARK_WEEKS)
  const width = 120
  const height = 32
  if (!data || data.weeks.length < 2) return <span className="block h-8 w-[120px]" aria-hidden="true" />
  const max = Math.max(1, ...data.weeks.map((week) => week.days))
  const points = data.weeks.map((week, index) => [
    3 + (index * (width - 6)) / (data.weeks.length - 1),
    height - 3 - (week.days / max) * (height - 6),
  ])
  const line = points.map(([x, y], index) => `${index === 0 ? 'M' : 'L'}${x.toFixed(1)} ${y.toFixed(1)}`).join(' ')
  return (
    <svg width={width} height={height} viewBox={`0 0 ${width} ${height}`} aria-hidden="true" className="block flex-none">
      <path d={`${line} L${width - 3} ${height - 3} L3 ${height - 3} Z`} fill="var(--bar-count)" opacity="0.35" />
      <path d={line} fill="none" stroke="var(--bar-count-edge)" strokeWidth="1.8" strokeLinejoin="round" />
      <circle cx={points[points.length - 1][0]} cy={points[points.length - 1][1]} r="2.6" fill="var(--bar-count-edge)" />
    </svg>
  )
}

function HobbyTab({ growth, onPick }: { growth: Growth; onPick: (hobbyId: number) => void }) {
  const enough = growth.summary.records >= MIN_RECORDS_FOR_CHARTS
  const hobbyName = (name: string, archived: boolean) => (archived ? `${name} (보관)` : name)

  // 기록 0개 분야는 뺀다. 가장 최근에 기록한 분야부터.
  const sorted = useMemo(
    () =>
      growth.byHobby
        .filter((hobby) => hobby.records > 0)
        .sort((a, b) => (b.lastDate ?? '').localeCompare(a.lastDate ?? '') || b.records - a.records),
    [growth.byHobby],
  )

  return (
    <div className="grid gap-4 lg:min-h-0 lg:flex-1 lg:grid-rows-[minmax(0,1fr)]">
      <ChartCard
        title="분야별 기록"
        scrollBody
        table={
          enough
            ? {
                headers: ['분야', '기록', '쌓인 시간', '마지막 기록일'],
                numeric: [1, 2],
                rows: sorted.map((hobby) => [
                  hobbyName(hobby.name, hobby.archived),
                  `${hobby.records}개`,
                  formatDurationMinutes(hobby.minutes),
                  hobby.lastDate ? formatYearMonthDay(hobby.lastDate) : '-',
                ]),
              }
            : undefined
        }
        caption={enough ? <p className="t-cap text-ink-2">분야를 누르면 그 분야의 성장 흐름을 볼 수 있어요</p> : undefined}
        chart={
          enough ? (
            <ul className="flex flex-col gap-2" aria-label="분야별 기록">
              {sorted.map((hobby) => (
                <li key={hobby.hobbyId}>
                  <button
                    type="button"
                    onClick={() => onPick(hobby.hobbyId)}
                    className={[
                      'ui-card flex min-h-11 w-full items-center justify-between gap-x-4 gap-y-1 !p-3 text-left',
                      'max-lg:flex-wrap',
                      hobby.archived ? 'opacity-60' : '',
                    ].join(' ')}
                  >
                    <span className="min-w-0 flex-1 basis-40">
                      <span className="block truncate t-key text-ink" title={hobby.name}>
                        {hobbyName(hobby.name, hobby.archived)}
                      </span>
                      <span className="block truncate t-sub text-ink-2">
                        기록 {hobby.records}개 · {formatDurationMinutes(hobby.minutes)}
                      </span>
                    </span>
                    <span className="flex flex-none items-center gap-4">
                      <Spark hobbyId={hobby.hobbyId} />
                      <span className="w-28 flex-none text-right t-sub text-ink-2">
                        {hobby.lastDate ? `마지막 ${formatMonthDay(hobby.lastDate)}` : ''}
                      </span>
                    </span>
                  </button>
                </li>
              ))}
            </ul>
          ) : (
            <TooFew />
          )
        }
      />
    </div>
  )
}

function FeelingTab({ growth, trend }: { growth: Growth; trend: GrowthTrend }) {
  const enough = growth.summary.records >= MIN_RECORDS_FOR_CHARTS
  const { byFeeling, totals } = growth.feelings
  const counted = totals.good + totals.neutral + totals.hard
  const currentWeek = currentWeekStart()
  const weeks = trend.weeks

  return (
    <div className="grid gap-4 lg:min-h-0 lg:flex-1 lg:grid-rows-[minmax(0,1fr)]">
      <ChartCard
        title="주별 감정"
        intro={
          enough ? (
            <p className="t-sub">
              {counted > 0
                ? `감정을 남긴 기록 ${counted}개 중 ${GOOD_LABEL} 쪽 ${totals.good}개, ${NEUTRAL_LABEL} ${totals.neutral}개, ${HARD_LABEL} ${totals.hard}개예요.`
                : '이 기간에는 감정을 남긴 기록이 아직 없어요.'}
            </p>
          ) : undefined
        }
        table={
          enough
            ? {
                headers: ['주', GOOD_LABEL, NEUTRAL_LABEL, HARD_LABEL, '고르지 않음'],
                numeric: [1, 2, 3, 4],
                headerDots: { 1: CHART_COLORS.good, 2: CHART_COLORS.neutral, 3: CHART_COLORS.hard },
                rows: weeks.map((week) => [
                  weekLabel(week.start),
                  String(week.good),
                  String(week.neutral),
                  String(week.hard),
                  String(week.none),
                ]),
              }
            : undefined
        }
        caption={
          enough ? (
            <>
              <Legend
                items={[
                  { label: GOOD_LABEL, color: CHART_COLORS.good },
                  { label: NEUTRAL_LABEL, color: CHART_COLORS.neutral },
                  { label: HARD_LABEL, color: CHART_COLORS.hard },
                ]}
              />
              {byFeeling.length > 0 ? (
                <ul className="flex flex-wrap gap-2 pt-1" aria-label="자주 쓴 감정">
                  {byFeeling.map((feeling) => (
                    <li
                      key={`${feeling.builtIn}-${feeling.label}`}
                      className="ui-chip border border-line-2 bg-white text-ink"
                    >
                      <Swatch fill={DIRECTION_COLOR[feeling.direction]} />
                      {feeling.label}
                      <span className="text-ink-2">{feeling.count}번</span>
                      <span className="sr-only">{DIRECTION_LABEL[feeling.direction]} 쪽 감정</span>
                    </li>
                  ))}
                </ul>
              ) : null}
              {totals.none > 0 ? (
                <p className="pt-1 t-cap text-ink-2">감정을 고르지 않은 기록 {totals.none}개는 빼고 셌어요</p>
              ) : null}
            </>
          ) : undefined
        }
        chart={
          enough ? (
            <FeelingAreaChart
              weeks={weeks}
              currentWeek={currentWeek}
              ariaLabel={`주별 감정 비율 100% 영역 그래프, ${weeks.length}주. 감정을 남긴 기록 ${counted}개 중 ${GOOD_LABEL} 쪽 ${totals.good}개`}
            />
          ) : (
            <TooFew />
          )
        }
      />
    </div>
  )
}

function RhythmTab({ growth }: { growth: Growth }) {
  const enough = growth.summary.records >= MIN_RECORDS_FOR_CHARTS
  const { data: allHobbies } = useHobbies(true)
  const axis = countAxis(Math.max(0, ...growth.weekday))
  const items: BarItem[] = WEEKDAY_LABELS.map((label, index) => ({
    id: label,
    tick: label,
    parts: [{ value: growth.weekday[index] ?? 0, color: CHART_COLORS.base }],
    valueText: String(growth.weekday[index] ?? 0),
    tooltip: `${label}요일 · ${growth.weekday[index] ?? 0}개`,
  }))
  const topics = useMemo(
    () => filterTopics(growth.topics, (allHobbies ?? []).map((hobby) => hobby.name), MAX_TOPICS),
    [growth.topics, allHobbies],
  )
  const enoughTopics = topics.length >= MIN_TOPICS
  const recentMilestones = growth.milestones.slice(0, 3)

  return (
    <div className="flex flex-col gap-4 lg:min-h-0 lg:flex-1">
      <Panel>
        <ChartCard
          title="요일별 기록"
          table={
            enough
              ? {
                  headers: ['요일', '기록'],
                  numeric: [1],
                  rows: WEEKDAY_LABELS.map((label, index) => [`${label}요일`, `${growth.weekday[index] ?? 0}개`]),
                }
              : undefined
          }
          chart={
            enough ? (
              <BarChart
                items={items}
                yMax={axis.yMax}
                yTicks={axis.ticks}
                formatTick={String}
                minSlot={28}
                ariaLabel="요일별 기록 수 막대 그래프"
              />
            ) : (
              <TooFew />
            )
          }
        />
        <ChartCard
          title="자주 하는 주제"
          scrollBody
          table={
            enoughTopics
              ? {
                  headers: ['주제', '횟수'],
                  numeric: [1],
                  rows: topics.map((topic) => [topic.tag, `${topic.count}번`]),
                }
              : undefined
          }
          chart={
            enoughTopics ? (
              <HBarChart
                ariaLabel="자주 하는 주제 가로 막대 그래프"
                items={topics.map((topic) => ({
                  label: topic.tag,
                  value: topic.count,
                  valueText: `${topic.count}번`,
                }))}
              />
            ) : (
              <p className="py-6 t-body text-ink-2">기록이 쌓이면 자주 하는 주제를 보여 드릴게요</p>
            )
          }
        />
      </Panel>
      {recentMilestones.length > 0 ? (
        <section aria-label="의미 있는 날" className="flex-none">
          <ol className="grid gap-2 lg:grid-cols-3 lg:gap-3">
            {recentMilestones.map((milestone) => (
              <li key={milestone.recordId} className="min-w-0">
                <Link
                  to={`/records/${milestone.recordId}`}
                  className="ui-card flex min-h-11 flex-col justify-center !px-4 !py-2 text-ink no-underline"
                >
                  <span className="truncate t-cap text-ink-2">
                    의미 있는 날 · {formatMonthDay(milestone.date)} · {milestone.hobbyName}
                  </span>
                  <span className="truncate font-serif t-sub">{milestone.preview}</span>
                </Link>
              </li>
            ))}
          </ol>
        </section>
      ) : null}
    </div>
  )
}

export function GrowthPage() {
  const { data: hobbies } = useHobbies(true)
  const [filter, setFilter] = useState<GrowthFilter>(readGrowthFilter)
  const [tab, setTab] = useState<TabKey>('flow')

  // 드롭다운에는 보관하지 않은 분야만 둔다(기록이 0개여도 보인다).
  const activeHobbies = (hobbies ?? []).filter((hobby) => !hobby.archived)
  // 지금 목록에 없는 분야가 저장돼 있으면 전체로 본다(보관·삭제했거나 다른 계정일 때).
  const hobbyId =
    hobbies && filter.hobbyId != null && !activeHobbies.some((hobby) => hobby.id === filter.hobbyId)
      ? null
      : filter.hobbyId
  const { data: growth, isLoading, isError } = useGrowth(filter.period, hobbyId)
  const trendQuery = useGrowthTrend(hobbyId, weeksForPeriod(filter.period), tab === 'flow' || tab === 'feeling')

  function update(next: GrowthFilter) {
    setFilter(next)
    writeGrowthFilter(next)
  }

  function onTabKey(event: KeyboardEvent<HTMLDivElement>) {
    const index = TABS.findIndex((item) => item.key === tab)
    let next: TabKey
    if (event.key === 'ArrowRight') next = TABS[(index + 1) % TABS.length].key
    else if (event.key === 'ArrowLeft') next = TABS[(index + TABS.length - 1) % TABS.length].key
    else return
    event.preventDefault()
    setTab(next)
    document.getElementById(`growth-tab-${next}`)?.focus()
  }

  const needsTrend = tab === 'flow' || tab === 'feeling'
  let body: ReactNode
  if (isError || (needsTrend && trendQuery.isError)) {
    body = <Note variant="sand">성장 기록을 불러오지 못했어요. 잠시 후 다시 시도해 주세요.</Note>
  } else if (isLoading || !growth || (needsTrend && !trendQuery.data)) {
    body = <Loading />
  } else if (tab === 'flow') {
    body = <FlowTab trend={trendQuery.data!} growth={growth} />
  } else if (tab === 'hobby') {
    body = (
      <HobbyTab
        growth={growth}
        onPick={(id) => {
          update({ ...filter, hobbyId: id })
          setTab('flow')
        }}
      />
    )
  } else if (tab === 'feeling') {
    body = <FeelingTab growth={growth} trend={trendQuery.data!} />
  } else {
    body = <RhythmTab growth={growth} />
  }

  return (
    <div className="flex flex-col gap-3 lg:min-h-0 lg:flex-1">
      <h1 className="ui-page-title">성장</h1>

      <div className="flex flex-col gap-2 lg:flex-row lg:items-center lg:justify-between lg:gap-4">
        <div
          role="tablist"
          aria-label="성장 보기"
          onKeyDown={onTabKey}
          className="ui-tabs scrollbar-none min-w-0 overflow-x-auto"
        >
          {TABS.map((item) => (
            <button
              key={item.key}
              type="button"
              role="tab"
              id={`growth-tab-${item.key}`}
              aria-selected={tab === item.key}
              aria-controls="growth-panel"
              tabIndex={tab === item.key ? 0 : -1}
              onClick={() => setTab(item.key)}
              className="ui-tab"
            >
              {item.label}
            </button>
          ))}
        </div>
        {/* 돌아보기와 같은 공용 Dropdown(커스텀 팝오버)을 그대로 쓴다. */}
        <div className="grid grid-cols-2 gap-2 lg:flex lg:flex-none lg:items-center">
          <Dropdown
            aria-label="분야"
            value={hobbyId == null ? 'ALL' : String(hobbyId)}
            options={[
              { value: 'ALL', label: '전체 분야' },
              ...activeHobbies.map((hobby) => ({ value: String(hobby.id), label: hobby.name })),
            ]}
            onChange={(value) => update({ ...filter, hobbyId: value === 'ALL' ? null : Number(value) })}
          />
          <Dropdown
            aria-label="기간"
            value={filter.period}
            options={PERIOD_OPTIONS}
            onChange={(value) => update({ ...filter, period: value as GrowthPeriod })}
          />
        </div>
      </div>

      <div
        id="growth-panel"
        role="tabpanel"
        aria-labelledby={`growth-tab-${tab}`}
        className="flex flex-col gap-3 lg:min-h-0 lg:flex-1"
      >
        {body}
      </div>
    </div>
  )
}
