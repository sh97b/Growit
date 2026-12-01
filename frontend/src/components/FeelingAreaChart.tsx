import { useMemo, useState, type KeyboardEvent, type PointerEvent } from 'react'
import { useElementSize } from '../hooks/useElementSize'
import { formatMonthDay } from '../lib/date'
import type { TrendWeek } from '../lib/growthTrend'

const PAD_LEFT = 44
const PAD_RIGHT = 16
const PAD_TOP = 12
const AXIS_H = 24
const INSET = 10
const MAX_X_LABELS = 6
const SINGLE_BAR_W = 12

const LAYERS = [
  { key: 'good', label: '좋아요', fill: 'var(--feel-good)', edge: 'var(--feel-good-edge)' },
  { key: 'neutral', label: '보통이에요', fill: 'var(--feel-neutral)', edge: 'var(--feel-neutral-edge)' },
  { key: 'hard', label: '힘들어요', fill: 'var(--feel-hard)', edge: 'var(--feel-hard-edge)' },
] as const

function totalOf(week: TrendWeek): number {
  return week.good + week.neutral + week.hard
}

/**
 * 주별 감정 비율 100% 영역 그래프. 층 순서(아래부터 좋아요·보통이에요·힘들어요)가 늘 같고 층 사이에 흰 선이 있어
 * 색만으로 구분하지 않는다. 감정을 남긴 기록이 없는 주는 비워 둔다.
 */
export function FeelingAreaChart({ weeks, currentWeek, ariaLabel }: { weeks: TrendWeek[]; currentWeek: string; ariaLabel: string }) {
  const { ref, width, height } = useElementSize<HTMLDivElement>()
  const [active, setActive] = useState<number | null>(null)
  const n = weeks.length
  const plotW = Math.max(0, width - PAD_LEFT - PAD_RIGHT)
  const plotH = Math.max(0, height - PAD_TOP - AXIS_H)
  const xOf = (index: number) => PAD_LEFT + INSET + (n <= 1 ? 0 : (index * (plotW - INSET * 2)) / (n - 1))
  const yOf = (ratio: number) => PAD_TOP + plotH - ratio * plotH

  const runs = useMemo(() => {
    const result: number[][] = []
    let run: number[] = []
    weeks.forEach((week, index) => {
      if (totalOf(week) === 0) {
        if (run.length) result.push(run)
        run = []
      } else run.push(index)
    })
    if (run.length) result.push(run)
    return result
  }, [weeks])

  const step = Math.ceil(n / MAX_X_LABELS)
  const labelOf = (index: number): string | null => {
    if (index % step !== 0) return null
    const start = weeks[index].start
    const month = Number(start.slice(5, 7))
    const prevMonth = index > 0 ? Number(weeks[index - 1].start.slice(5, 7)) : month
    return index === 0 || month !== prevMonth ? `${month}월` : `${month}/${Number(start.slice(8, 10))}`
  }

  function nearest(clientX: number, element: Element): number {
    const x = clientX - element.getBoundingClientRect().left
    let best = 0
    for (let i = 1; i < n; i += 1) if (Math.abs(xOf(i) - x) < Math.abs(xOf(best) - x)) best = i
    return best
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
    ? `${formatMonthDay(activeWeek.start)} 주 · ${
        totalOf(activeWeek) === 0
          ? '감정을 남긴 기록이 없어요'
          : LAYERS.map((layer) => `${layer.label} ${activeWeek[layer.key]}`).join(' · ')
      }${activeWeek.start === currentWeek ? ' · 이번 주(진행 중)' : ''}`
    : ''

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
      aria-label="주별 감정 비율 그래프. 방향키로 주를 옮겨 볼 수 있어요"
      className="relative h-64 min-h-0 w-full touch-pan-y rounded-[var(--r-ctl)] lg:h-auto lg:flex-1"
    >
      {width > 0 && height > 0 ? (
        <svg
          width={width}
          height={height}
          role="img"
          aria-label={ariaLabel}
          className="block"
          onPointerMove={(event: PointerEvent<SVGSVGElement>) => {
            if (event.pointerType === 'mouse') setActive(nearest(event.clientX, event.currentTarget))
          }}
          onPointerDown={(event: PointerEvent<SVGSVGElement>) => setActive(nearest(event.clientX, event.currentTarget))}
        >
          {[0, 0.5, 1].map((tick) => (
            <g key={tick}>
              <line x1={PAD_LEFT} x2={width - PAD_RIGHT} y1={yOf(tick)} y2={yOf(tick)} stroke="var(--chart-grid)" strokeWidth="1" />
              <text x={PAD_LEFT - 8} y={yOf(tick)} textAnchor="end" dominantBaseline="middle" className="t-cap" fill="var(--chart-ink)">
                {Math.round(tick * 100)}%
              </text>
            </g>
          ))}
          {runs.map((run) => {
            // 각 층의 아래·위 경계를 누적 비율로 계산한다.
            const bounds = run.map((index) => {
              const week = weeks[index]
              const total = totalOf(week)
              let acc = 0
              return LAYERS.map((layer) => {
                const lower = acc
                acc += week[layer.key] / total
                return { lower, upper: acc }
              })
            })
            return LAYERS.map((layer, li) => {
              if (run.length === 1) {
                const index = run[0]
                const { lower, upper } = bounds[0][li]
                return (
                  <rect
                    key={`${run[0]}-${layer.key}`}
                    x={xOf(index) - SINGLE_BAR_W / 2}
                    y={yOf(upper)}
                    width={SINGLE_BAR_W}
                    height={Math.max(0, yOf(lower) - yOf(upper))}
                    fill={layer.fill}
                  />
                )
              }
              const top = run.map((index, p) => `${p === 0 ? 'M' : 'L'}${xOf(index)} ${yOf(bounds[p][li].upper)}`).join(' ')
              const bottom = [...run]
                .reverse()
                .map((index, q) => `L${xOf(index)} ${yOf(bounds[run.length - 1 - q][li].lower)}`)
                .join(' ')
              return <path key={`${run[0]}-${layer.key}`} d={`${top} ${bottom} Z`} fill={layer.fill} stroke="#fff" strokeWidth="1.5" strokeLinejoin="round" />
            })
          })}
          {active != null ? (
            <line x1={xOf(active)} x2={xOf(active)} y1={PAD_TOP} y2={PAD_TOP + plotH} stroke="var(--chart-ink)" strokeWidth="1.5" />
          ) : null}
          {weeks.map((week, index) => {
            const label = labelOf(index)
            if (label == null) return null
            return (
              <text
                key={week.start}
                x={xOf(index)}
                y={height - AXIS_H / 2 + 2}
                textAnchor={index === 0 ? 'start' : index === n - 1 ? 'end' : 'middle'}
                className="t-cap"
                fill="var(--chart-ink)"
              >
                {label}
              </text>
            )
          })}
        </svg>
      ) : null}
      {activeWeek ? (
        <div
          aria-hidden="true"
          className="ui-popover t-cap pointer-events-none absolute z-10 w-max max-w-[min(22rem,calc(100%-1rem))] -translate-x-1/2 px-3 py-2 text-ink"
          style={{ left: Math.min(Math.max(xOf(active!), 130), Math.max(130, width - 130)), top: PAD_TOP + 4 }}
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
