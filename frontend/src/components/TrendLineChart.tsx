import { useMemo, useState, type KeyboardEvent, type PointerEvent } from 'react'
import { useElementSize } from '../hooks/useElementSize'
import { formatDurationMinutes } from '../lib/date'
import {
  MARKER_LABEL,
  METRIC_LABEL,
  markersOfWeek,
  metricValue,
  weekTooltip,
  type TrendMarker,
  type TrendMarkerType,
  type TrendMetric,
  type TrendWeek,
} from '../lib/growthTrend'

const PAD_LEFT = 48
const PAD_RIGHT = 16
const PAD_TOP = 14
const BAND_H = 22
const AXIS_H = 24
const POINT_INSET = 10
const MAX_X_LABELS = 6
const GLYPH_GAP = 11

const METRIC_COLOR: Record<TrendMetric, { fill: string; edge: string }> = {
  days: { fill: 'var(--bar-count)', edge: 'var(--bar-count-edge)' },
  minutes: { fill: 'var(--bar-time)', edge: 'var(--bar-time-edge)' },
  goodRatio: { fill: 'var(--feel-good)', edge: 'var(--feel-good-edge)' },
}

const MARKER_ORDER: TrendMarkerType[] = ['COACH', 'ACHIEVEMENT', 'STEP_DONE']
const MARKER_COLOR: Record<TrendMarkerType, string> = {
  COACH: 'var(--bar-time-edge)',
  ACHIEVEMENT: 'var(--feel-good-edge)',
  STEP_DONE: 'var(--chart-ink)',
}

/** 마커 모양: 회고=다이아몬드, 해낸 기록=채운 작은 원, 단계 완료=사각. 색이 아니라 모양으로 구분한다. */
export function MarkerGlyph({ type, x = 0, y = 0 }: { type: TrendMarkerType; x?: number; y?: number }) {
  const color = MARKER_COLOR[type]
  if (type === 'COACH') {
    return <path d={`M${x} ${y - 5} L${x + 5} ${y} L${x} ${y + 5} L${x - 5} ${y} Z`} fill="var(--chart-bg)" stroke={color} strokeWidth="1.6" />
  }
  if (type === 'ACHIEVEMENT') return <circle cx={x} cy={y} r="3.5" fill={color} />
  return <rect x={x - 4} y={y - 4} width="8" height="8" fill={color} />
}

/** 눈금 3개(0, 중간, 최대). 쌓인 시간은 1시간 단위로 올림한다. */
function axisOf(metric: TrendMetric, values: (number | null)[]): { max: number; ticks: number[] } {
  if (metric === 'goodRatio') return { max: 1, ticks: [0, 0.5, 1] }
  const peak = Math.max(0, ...values.map((value) => value ?? 0))
  if (metric === 'days') return { max: 7, ticks: [0, 3, 7] }
  const stepMinutes = Math.max(1, Math.ceil(peak / 60 / 2)) * 60
  return { max: stepMinutes * 2, ticks: [0, stepMinutes, stepMinutes * 2] }
}

function tickText(value: number, metric: TrendMetric): string {
  if (metric === 'goodRatio') return `${Math.round(value * 100)}%`
  if (metric === 'days') return `${value}일`
  return formatDurationMinutes(value)
}

/** 주 시작일의 x축 라벨(최대 6개). 월이 바뀌는 주는 "12월"로 적는다. */
function xLabelsOf(starts: string[]): (string | null)[] {
  const step = Math.ceil(starts.length / MAX_X_LABELS)
  return starts.map((start, index) => {
    if (index % step !== 0) return null
    const month = Number(start.slice(5, 7))
    const prevMonth = index > 0 ? Number(starts[index - 1].slice(5, 7)) : month
    return month !== prevMonth || index === 0 ? `${month}월` : `${month}/${Number(start.slice(8, 10))}`
  })
}

export function TrendLineChart({
  weeks,
  markers,
  metric,
  currentWeek,
  ariaLabel,
}: {
  weeks: TrendWeek[]
  markers: TrendMarker[]
  metric: TrendMetric
  currentWeek: string
  ariaLabel: string
}) {
  const { ref, width, height } = useElementSize<HTMLDivElement>()
  const [active, setActive] = useState<number | null>(null)
  const values = useMemo(() => weeks.map((week) => metricValue(week, metric)), [weeks, metric])
  const axis = useMemo(() => axisOf(metric, values), [metric, values])
  const labels = useMemo(() => xLabelsOf(weeks.map((week) => week.start)), [weeks])
  const color = METRIC_COLOR[metric]

  const plotW = Math.max(0, width - PAD_LEFT - PAD_RIGHT)
  const plotH = Math.max(0, height - PAD_TOP - BAND_H - AXIS_H)
  const n = weeks.length
  const xOf = (index: number) => PAD_LEFT + POINT_INSET + (n <= 1 ? 0 : (index * (plotW - POINT_INSET * 2)) / (n - 1))
  const yOf = (value: number) => PAD_TOP + plotH - (value / axis.max) * plotH
  const bandY = PAD_TOP + plotH + BAND_H / 2
  const isCurrent = (index: number) => weeks[index].start === currentWeek

  // 값이 없는 주(감정을 남긴 기록이 없음)에서 선을 끊는다.
  const runs = useMemo(() => {
    const result: number[][] = []
    let run: number[] = []
    values.forEach((value, index) => {
      if (value == null) {
        if (run.length) result.push(run)
        run = []
      } else run.push(index)
    })
    if (run.length) result.push(run)
    return result
  }, [values])

  function nearestIndex(clientX: number, element: Element): number {
    const rect = element.getBoundingClientRect()
    const x = clientX - rect.left
    let best = 0
    for (let i = 1; i < n; i += 1) if (Math.abs(xOf(i) - x) < Math.abs(xOf(best) - x)) best = i
    return best
  }

  function onPointerMove(event: PointerEvent<SVGSVGElement>) {
    if (event.pointerType === 'mouse') setActive(nearestIndex(event.clientX, event.currentTarget))
  }
  function onPointerDown(event: PointerEvent<SVGSVGElement>) {
    setActive(nearestIndex(event.clientX, event.currentTarget))
  }
  function onKeyDown(event: KeyboardEvent<HTMLDivElement>) {
    const current = active ?? n - 1
    let next = current
    if (event.key === 'ArrowRight') next = Math.min(n - 1, current + 1)
    else if (event.key === 'ArrowLeft') next = Math.max(0, current - 1)
    else if (event.key === 'Home') next = 0
    else if (event.key === 'End') next = n - 1
    else if (event.key === 'Escape') {
      setActive(null)
      return
    } else return
    event.preventDefault()
    setActive(next)
  }

  const activeWeek = active != null ? weeks[active] : null
  const tooltip = activeWeek
    ? weekTooltip(activeWeek, metric, markersOfWeek(markers, activeWeek.start), activeWeek.start === currentWeek)
    : ''
  const tipX = active != null ? xOf(active) : 0
  const tipY = activeWeek && values[active!] != null ? yOf(values[active!] as number) : PAD_TOP + plotH / 2

  const monthLines = weeks
    .map((week, index) => (index > 0 && week.start.slice(5, 7) !== weeks[index - 1].start.slice(5, 7) ? index : -1))
    .filter((index) => index >= 0)

  return (
    <div
      ref={ref}
      tabIndex={0}
      onKeyDown={onKeyDown}
      onFocus={() => setActive((prev) => prev ?? n - 1)}
      onBlur={() => setActive(null)}
      onPointerLeave={(event) => {
        if (event.pointerType === 'mouse') setActive(null)
      }}
      aria-label={`${METRIC_LABEL[metric]} 그래프. 방향키로 주를 옮겨 볼 수 있어요`}
      className="relative h-[120px] min-h-0 w-full touch-pan-y rounded-[var(--r-ctl)] lg:h-auto lg:flex-1"
    >
      {width > 0 && height > 0 ? (
        <svg
          width={width}
          height={height}
          role="img"
          aria-label={ariaLabel}
          onPointerMove={onPointerMove}
          onPointerDown={onPointerDown}
          className="block"
        >
          {axis.ticks.map((tick) => (
            <g key={tick}>
              <line x1={PAD_LEFT} x2={width - PAD_RIGHT} y1={yOf(tick)} y2={yOf(tick)} stroke="var(--chart-grid)" strokeWidth="1" />
              <text x={PAD_LEFT - 8} y={yOf(tick)} textAnchor="end" dominantBaseline="middle" className="t-cap" fill="var(--chart-ink)">
                {tickText(tick, metric)}
              </text>
            </g>
          ))}
          {monthLines.map((index) => (
            <line
              key={index}
              x1={xOf(index)}
              x2={xOf(index)}
              y1={PAD_TOP}
              y2={PAD_TOP + plotH + BAND_H}
              stroke="var(--chart-grid)"
              strokeWidth="1"
              strokeDasharray="2 4"
            />
          ))}
          {active != null ? (
            <line x1={xOf(active)} x2={xOf(active)} y1={PAD_TOP} y2={PAD_TOP + plotH + BAND_H} stroke="var(--chart-ink)" strokeWidth="1" opacity="0.35" />
          ) : null}
          {runs.map((run) => {
            const line = run.map((index, position) => `${position === 0 ? 'M' : 'L'}${xOf(index)} ${yOf(values[index] as number)}`).join(' ')
            const area = `${line} L${xOf(run[run.length - 1])} ${yOf(0)} L${xOf(run[0])} ${yOf(0)} Z`
            // 진행 중인 현재 주로 이어지는 마지막 구간은 점선으로 그린다.
            const lastIsCurrent = run.length > 1 && isCurrent(run[run.length - 1])
            const solid = lastIsCurrent ? run.slice(0, -1) : run
            const solidLine = solid.map((index, position) => `${position === 0 ? 'M' : 'L'}${xOf(index)} ${yOf(values[index] as number)}`).join(' ')
            return (
              <g key={run[0]}>
                {run.length > 1 ? <path d={area} fill={color.fill} opacity="0.35" /> : null}
                {solid.length > 1 ? <path d={solidLine} fill="none" stroke={color.edge} strokeWidth="2" strokeLinejoin="round" /> : null}
                {lastIsCurrent ? (
                  <path
                    d={`M${xOf(run[run.length - 2])} ${yOf(values[run[run.length - 2]] as number)} L${xOf(run[run.length - 1])} ${yOf(values[run[run.length - 1]] as number)}`}
                    fill="none"
                    stroke={color.edge}
                    strokeWidth="2"
                    strokeDasharray="4 4"
                  />
                ) : null}
              </g>
            )
          })}
          {values.map((value, index) =>
            value == null ? null : isCurrent(index) ? (
              <circle key={index} cx={xOf(index)} cy={yOf(value)} r={index === active ? 7 : 6} fill="var(--chart-bg)" stroke={color.edge} strokeWidth="2" strokeDasharray="3 2" />
            ) : (
              <circle key={index} cx={xOf(index)} cy={yOf(value)} r={index === active ? 6 : 4} fill={color.edge} stroke="var(--chart-bg)" strokeWidth="1.5" />
            ),
          )}
          {weeks.map((week, index) => {
            const types = MARKER_ORDER.filter((type) => markersOfWeek(markers, week.start).some((marker) => marker.type === type))
            return types.map((type, position) => (
              <MarkerGlyph key={`${index}-${type}`} type={type} x={xOf(index) + (position - (types.length - 1) / 2) * GLYPH_GAP} y={bandY} />
            ))
          })}
          {labels.map((label, index) =>
            label == null ? null : (
              <text
                key={index}
                x={xOf(index)}
                y={height - AXIS_H / 2 + 2}
                textAnchor={index === 0 ? 'start' : index === n - 1 ? 'end' : 'middle'}
                className="t-cap"
                fill="var(--chart-ink)"
              >
                {label}
              </text>
            ),
          )}
        </svg>
      ) : null}
      {activeWeek ? (
        <div
          aria-hidden="true"
          className="ui-popover t-cap pointer-events-none absolute z-10 w-max max-w-[min(20rem,calc(100%-1rem))] -translate-x-1/2 -translate-y-full px-3 py-2 text-ink"
          style={{ left: Math.min(Math.max(tipX, 120), Math.max(120, width - 120)), top: Math.max(tipY - 10, 56) }}
        >
          {tooltip}
        </div>
      ) : null}
      <span className="sr-only" role="status" aria-live="polite">
        {tooltip}
      </span>
    </div>
  )
}

/** 마커 범례. 모양과 이름을 함께 적는다. */
export function MarkerLegend({ types, showCurrent }: { types: TrendMarkerType[]; showCurrent: boolean }) {
  return (
    <ul className="flex flex-wrap items-center gap-x-4 gap-y-1 t-cap text-ink-2" aria-label="범례">
      {MARKER_ORDER.filter((type) => types.includes(type)).map((type) => (
        <li key={type} className="inline-flex items-center gap-1.5">
          <svg width="12" height="12" viewBox="-6 -6 12 12" aria-hidden="true">
            <MarkerGlyph type={type} />
          </svg>
          {MARKER_LABEL[type]}
        </li>
      ))}
      {showCurrent ? (
        <li className="inline-flex items-center gap-1.5">
          <svg width="12" height="12" viewBox="-6 -6 12 12" aria-hidden="true">
            <circle r="4.5" fill="var(--chart-bg)" stroke="var(--chart-ink)" strokeWidth="1.5" strokeDasharray="3 2" />
          </svg>
          이번 주(진행 중)
        </li>
      ) : null}
    </ul>
  )
}
