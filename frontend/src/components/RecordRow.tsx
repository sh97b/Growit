import type { MouseEvent, ReactNode } from 'react'
import { Link } from 'react-router-dom'
import { RecordNextChip } from './RecordNextChip'
import type { NextActionState } from '../lib/records'

/** 기록 줄 높이(px). 내용이 1줄이든 태그가 없든 모든 줄이 같다. 웹 112, 모바일(폭 1024 미만) 120. */
export const RECORD_ROW_HEIGHT_WEB_PX = 112
export const RECORD_ROW_HEIGHT_MOBILE_PX = 120

type Props = {
  recordId: number
  to: string
  /** 윗줄 왼쪽(예: "12월 1일 · 러닝"). */
  headLabel: string
  content: ReactNode
  tags: string[]
  nextAction?: { text: string; state: NextActionState } | null
  selected?: boolean
  onLinkClick?: (event: MouseEvent<HTMLAnchorElement>) => void
}

/**
 * 기록 목록의 한 줄(지난 기록·주 상세 공용). 윗줄(날짜·분야 / 제안 상태 칩 자리), 내용 정확히 2줄(말줄임),
 * 아랫줄 태그 한 줄로 구성하고 칸 높이를 고정해서 어떤 기록이든 줄 높이가 같다(목록 개수 계산이 이 값을 쓴다).
 * 줄 높이는 칸 높이를 직접 정해야 해서 인라인 style로 둔다(토큰 글자 클래스의 줄 높이를 덮어쓴다).
 */
export function RecordRow({ recordId, to, headLabel, content, tags, nextAction, selected = false, onLinkClick }: Props) {
  return (
    <div
      className={[
        'relative box-border flex h-[120px] flex-none flex-col gap-[3px] overflow-hidden rounded-xl border px-3.5 py-4 text-ink lg:h-[var(--row-h,112px)] lg:justify-center lg:gap-px lg:px-4 lg:py-0',
        selected ? 'border-base bg-surface' : 'border-line bg-white',
      ].join(' ')}
    >
      <div className="flex h-[20px] flex-none items-center justify-between gap-2">
        <span className="min-w-0 truncate t-sub font-semibold text-ink-2">{headLabel}</span>
        {nextAction ? (
          <div className="relative z-10 flex-none">
            <RecordNextChip recordId={recordId} text={nextAction.text} state={nextAction.state} />
          </div>
        ) : null}
      </div>
      {/* 내용 블록은 2줄 높이(44px)로 고정하고, 1줄이면 그 안에서 세로 가운데에 둔다. */}
      <div className="flex h-[44px] flex-none items-center">
        <Link
          to={to}
          aria-current={selected ? 'true' : undefined}
          onClick={onLinkClick}
          style={{ lineHeight: '22px' }}
          className="line-clamp-2 w-full overflow-hidden font-serif t-body-lg text-ink no-underline after:absolute after:inset-0 after:rounded-xl after:content-['']"
        >
          {content}
        </Link>
      </div>
      <p style={{ lineHeight: '18px', height: '18px' }} className="flex-none truncate t-cap text-ink-3">
        {tags.slice(0, 3).map((tag) => `#${tag}`).join('  ')}
        {tags.length > 3 ? `  +${tags.length - 3}` : ''}
      </p>
    </div>
  )
}
