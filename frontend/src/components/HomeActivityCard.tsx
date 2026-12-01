import { useState, type ReactNode } from 'react'
import { useElementSize } from '../hooks/useElementSize'
import { useActivityView } from '../hooks/useActivityView'
import type { ActivityView } from '../lib/dots'
import { ActivityHeatmap, HeatmapLegend } from './ActivityHeatmap'
import { DotMenu, DotPanel } from './DotPanel'

const OPTIONS: { value: ActivityView; label: string }[] = [
  { value: 'grass', label: '잔디' },
  { value: 'dot', label: '도트' },
]

/**
 * 활동 지도 카드. [잔디 | 도트] 보기를 고르고, 선택은 이 기기에 기억한다(홈과 기록 탭이 같은 선택을 쓴다).
 * maxPictureHeight는 웹 홈 사이드처럼 남는 높이가 정해진 자리에서 도트 그림을 줄일 때 쓴다.
 * 잔디 보기는 기존 활동 지도 그대로이고, 기록 탭처럼 다른 지도·요약을 쓰려면 grass로 바꿔 끼운다.
 */
export function HomeActivityCard({
  grass,
  home = false,
  fixedHeight = false,
  footer,
}: {
  grass?: ReactNode
  /** 웹 홈: 제목·범례·토글을 한 줄 헤더로 합치고 여백은 홈 밀도 변수(--hpad)를 따른다. */
  home?: boolean
  /** 웹 기록 탭 사이드: 잔디는 내용 높이, 도트는 큰 고정 높이이고 모드를 바꾸면 150ms로 부드럽게 바뀐다. */
  fixedHeight?: boolean
  footer?: ReactNode
}) {
  const [view, setView] = useActivityView()
  const { ref: contentRef, height: contentHeight } = useElementSize<HTMLDivElement>()
  // 잔디 보기의 내용 높이를 기억해 두면, 도트(큰 카드)와 오갈 때 카드 높이만 150ms로 부드럽게 바뀐다.
  const [grassHeight, setGrassHeight] = useState<number | null>(null)
  if (view === 'grass' && contentHeight > 0 && contentHeight !== grassHeight) setGrassHeight(contentHeight)

  if (home) {
    return (
      <section aria-label="활동 지도" className="home-pad home-grow flex flex-col gap-2 rounded-2xl bg-surface">
        <div className="flex h-8 items-center justify-between gap-3">
          <h2 className="flex-none text-card-title">활동 지도</h2>
          <div className="flex min-w-0 items-center gap-3">
            {view === 'grass' ? (
              <HeatmapLegend />
            ) : null}
            <div className="ui-seg" role="group" aria-label="활동 지도 보기 방식">
              {OPTIONS.map((option) => (
                <button
                  key={option.value}
                  type="button"
                  aria-pressed={view === option.value}
                  onClick={() => setView(option.value)}
                  className={[
                    't-sub h-7 whitespace-nowrap rounded-md px-3 font-medium',
                    view === option.value ? 'bg-ink text-white' : 'bg-transparent text-ink-2',
                  ].join(' ')}
                >
                  {option.label}
                </button>
              ))}
            </div>
            {view === 'dot' ? <DotMenu /> : null}
          </div>
        </div>
        <div className="flex min-h-0 flex-1 flex-col">
          {view === 'dot' ? <DotPanel fit /> : (grass ?? <ActivityHeatmap weeks={26} home />)}
        </div>
      </section>
    )
  }

  if (fixedHeight) {
    // 잔디는 내용 높이(헤더+7행 지도+범례), 도트는 그림이 크게 보이도록 19rem. 높이는 이 카드 안에서만 바뀌고 오른쪽 열 밖은 움직이지 않는다.
    return (
      <div
        className="overflow-hidden rounded-2xl bg-surface transition-[height] duration-150 ease-out motion-reduce:transition-none"
        style={{ height: view === 'dot' ? '19rem' : (grassHeight ?? undefined) }}
      >
        <div ref={contentRef} className={['flex flex-col gap-3 p-3', view === 'dot' ? 'h-full' : ''].join(' ')}>
          <div className="flex flex-none items-center justify-end gap-2">
            <div className="ui-seg" role="group" aria-label="활동 지도 보기 방식">
              {OPTIONS.map((option) => (
                <button
                  key={option.value}
                  type="button"
                  aria-pressed={view === option.value}
                  onClick={() => setView(option.value)}
                  className={[
                    'tap-min whitespace-nowrap rounded-md px-3 text-caption-min font-medium',
                    view === option.value ? 'bg-ink text-white' : 'bg-transparent text-ink-2',
                  ].join(' ')}
                >
                  {option.label}
                </button>
              ))}
            </div>
            {view === 'dot' ? <DotMenu /> : null}
          </div>
          <div className={view === 'dot' ? 'flex min-h-0 flex-1 flex-col' : 'flex flex-col'}>
            {view === 'dot' ? <DotPanel compact /> : (grass ?? <ActivityHeatmap weeks={26} />)}
          </div>
          {footer ? <div className="flex-none">{footer}</div> : null}
        </div>
      </div>
    )
  }

  return (
    <div className="flex flex-col gap-3 rounded-2xl bg-surface p-5">
      <div className="flex items-center justify-end gap-2">
        <div className="ui-seg" role="group" aria-label="활동 지도 보기 방식">
          {OPTIONS.map((option) => (
            <button
              key={option.value}
              type="button"
              aria-pressed={view === option.value}
              onClick={() => setView(option.value)}
              className={[
                'tap-min whitespace-nowrap rounded-md px-3 text-caption-min font-medium',
                view === option.value ? 'bg-ink text-white' : 'bg-transparent text-ink-2',
              ].join(' ')}
            >
              {option.label}
            </button>
          ))}
        </div>
        {view === 'dot' ? <DotMenu /> : null}
      </div>
      {view === 'dot' ? <DotPanel /> : (grass ?? <ActivityHeatmap weeks={26} />)}
    </div>
  )
}
