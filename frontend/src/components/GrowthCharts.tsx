import { useState, type ReactNode } from 'react'
import { useElementSize } from '../hooks/useElementSize'
import { useIsDesktop } from '../hooks/useIsDesktop'

/** 색점: 파스텔 채움 + 진한 가는 테두리(차트 막대와 같은 모양). */
export function Swatch({ fill, round = true, faded = false }: { fill: string; round?: boolean; faded?: boolean }) {
  return (
    <span
      aria-hidden="true"
      className={['inline-block h-3 w-3 flex-none', round ? 'rounded-full' : 'rounded-sm'].join(' ')}
      style={{ background: fill, opacity: faded ? 0.55 : 1 }}
    />
  )
}

/** 범례: 색 칸 옆에 이름을 적어 색만으로 구분하지 않게 한다. */
export function Legend({ items }: { items: { label: string; color: string; faded?: boolean }[] }) {
  return (
    <ul className="flex flex-wrap gap-x-4 gap-y-1 text-caption-min text-ink-2" aria-label="범례">
      {items.map((item) => (
        <li key={item.label} className="inline-flex items-center gap-1.5">
          <Swatch fill={item.color} round={false} faded={item.faded} />
          {item.label}
        </li>
      ))}
    </ul>
  )
}

export type TableData = {
  headers: string[]
  rows: string[][]
  numeric?: number[]
  /** 열 번호 → 색점. 머리글 글자 앞에 점을 달아 색이 뜻하는 걸 표에서도 보여 준다. */
  headerDots?: Record<number, string>
}

/** 차트와 같은 숫자를 표로. 넘칠 때만 이 영역 안에서 얇게 스크롤하고, 머리글은 위에 붙는다. */
export function DataTable({ caption, data }: { caption: string; data: TableData }) {
  return (
    <div
      className="scrollbar-thin-fade min-h-0 w-full max-h-[min(320px,60dvh)] overflow-auto overscroll-contain lg:max-h-none lg:flex-1"
      tabIndex={0}
      role="region"
      aria-label={`${caption} 표`}
    >
      <table className="w-full border-collapse text-left text-caption-min">
        <caption className="sr-only">{caption}</caption>
        <thead>
          <tr>
            {data.headers.map((header, column) => (
              <th
                key={header}
                scope="col"
                className={[
                  'sticky top-0 border-b border-line bg-white px-2 py-1.5 font-semibold',
                  data.numeric?.includes(column) ? 'text-right' : '',
                ].join(' ')}
              >
                {data.headerDots?.[column] ? (
                  <span className="mr-1.5 inline-flex align-middle">
                    <Swatch fill={data.headerDots[column]} />
                  </span>
                ) : null}
                {header}
              </th>
            ))}
          </tr>
        </thead>
        <tbody>
          {data.rows.map((row, rowIndex) => (
            <tr key={rowIndex}>
              {row.map((cell, column) => (
                <td
                  key={column}
                  className={[
                    'h-10 border-b border-line px-2 py-1 lg:h-auto',
                    data.numeric?.includes(column) ? 'text-right tabular-nums' : '',
                  ].join(' ')}
                >
                  {cell}
                </td>
              ))}
            </tr>
          ))}
        </tbody>
      </table>
    </div>
  )
}

/**
 * 차트 카드: 헤더(제목 + [그래프|표] 토글), 본문(차트 또는 표, 남는 높이를 채움), 하단 캡션.
 * 카드 자체는 스크롤하지 않는다. 막대 차트가 아닌 목록형 본문(scrollBody)만 본문 안에서 한 겹 스크롤한다.
 */
export function ChartCard({
  title,
  chart,
  table,
  caption,
  intro,
  headerExtra,
  scrollBody = false,
}: {
  title: string
  /** 토글 줄 바로 아래에 늘 보이는 한두 줄 요약(그래프·표 어느 쪽이든). */
  intro?: ReactNode
  /** 제목 줄 오른쪽, [그래프|표] 토글 앞에 두는 컨트롤(예: 기록 수 | 쌓인 시간). */
  headerExtra?: ReactNode
  chart: ReactNode
  /** 없으면 토글을 그리지 않는다(데이터가 부족한 카드 등). */
  table?: TableData
  caption?: ReactNode
  scrollBody?: boolean
}) {
  const [view, setView] = useState<'chart' | 'table'>('chart')
  const showTable = view === 'table' && !!table
  const isDesktop = useIsDesktop()
  // 표로 바꿔도 카드 높이가 변하지 않도록, 그래프일 때 잰 본문 높이를 표 영역에 그대로 준다(웹은 카드 높이가 정해져 flex로 채운다).
  const { ref: bodyRef, height: bodyHeight } = useElementSize<HTMLDivElement>()
  const [chartHeight, setChartHeight] = useState<number | null>(null)
  if (!showTable && bodyHeight > 0 && bodyHeight !== chartHeight) setChartHeight(bodyHeight)

  return (
    <section
      aria-label={title}
      className="ui-card flex min-w-0 flex-col gap-2 lg:min-h-0"
    >
      <div className="flex flex-none items-center justify-between gap-2">
        <h2 className="t-section min-w-0 truncate">{title}</h2>
        <div className="flex flex-none items-center gap-2">
        {headerExtra}
        {table ? (
          <div role="group" aria-label={`${title} 보기 방식`} className="ui-seg">
            {(['chart', 'table'] as const).map((key) => (
              <button
                key={key}
                type="button"
                aria-pressed={view === key}
                onClick={() => setView(key)}
              >
                {key === 'chart' ? '그래프' : '표'}
              </button>
            ))}
          </div>
        ) : null}
        </div>
      </div>
      {intro ? <div className="flex-none">{intro}</div> : null}
      <div
        ref={bodyRef}
        style={showTable && isDesktop && chartHeight ? { height: chartHeight } : undefined}
        className={[
          'flex min-h-0 flex-col lg:flex-1',
          !showTable && scrollBody ? 'scrollbar-thin-fade lg:overflow-y-auto' : '',
        ].join(' ')}
      >
        {showTable ? <DataTable caption={title} data={table} /> : chart}
      </div>
      {caption ? <div className="flex flex-none flex-col gap-1">{caption}</div> : null}
    </section>
  )
}
