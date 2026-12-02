import { useCallback, useRef, useState, type ReactNode } from 'react'
import { useIsDesktop } from '../hooks/useIsDesktop'
import { AnchoredPopover } from './AnchoredPopover'
import { BottomSheet } from './BottomSheet'
import { SlidersIcon, XIcon } from './icons'

export type ConditionSection = {
  key: string
  label: string
  options: { value: string; label: string }[]
  value: string
  onChange: (value: string) => void
  /** 섹션 아래에 덧붙는 내용(예: 직접 선택한 기간의 날짜 입력). */
  extra?: ReactNode
}

type Props = {
  sections: ConditionSection[]
  /** 켜진 조건의 값 이름들(분야 → 기간 → 제안 상태 순). 없으면 버튼이 "전체", 있으면 " / "로 이어 보이고 3개를 넘으면 "외 N"이다. */
  activeLabels: string[]
  /** 버튼을 초록으로 강조할지. 기본은 켜진 조건이 있을 때(변화 탭은 항상 선택된 분야를 빼고 기간이 기본이 아닐 때만). */
  highlight?: boolean
  /** [모두 해제]를 켤지. 기본은 켜진 조건이 있을 때. */
  canReset?: boolean
  onReset: () => void
}

function SectionBody({ section }: { section: ConditionSection }) {
  return (
    <div role="radiogroup" aria-label={section.label} className="flex flex-col gap-1.5">
      <p className="t-cap font-medium text-ink-3">{section.label}</p>
      <div className="flex flex-wrap gap-1.5">
        {section.options.map((option) => {
          const selected = option.value === section.value
          return (
            <button
              key={option.value}
              type="button"
              role="radio"
              aria-checked={selected}
              onClick={() => section.onChange(option.value)}
              className={[
                'inline-flex min-h-[44px] items-center rounded-full border px-3 t-sub font-medium lg:min-h-9',
                selected ? 'border-base bg-[color-mix(in_srgb,var(--color-base)_14%,white)] text-ink' : 'border-line-2 bg-white text-ink-2',
              ].join(' ')}
            >
              {option.label}
            </button>
          )
        })}
      </div>
      {section.extra}
    </div>
  )
}

/**
 * 돌아보기 세 탭 공용 [조건] 버튼. 분야·기간·제안 상태 같은 선택을 섹션으로 한 팝오버(웹)·시트(모바일)에 모은다.
 * 섹션 안은 단일 선택이고 선택은 즉시 적용된다.
 */
export function ConditionFilter({ sections, activeLabels, highlight, canReset, onReset }: Props) {
  const [open, setOpen] = useState(false)
  const triggerRef = useRef<HTMLButtonElement>(null)
  const isDesktop = useIsDesktop()
  const activeCount = activeLabels.length
  const fullText = activeCount === 0 ? '전체' : activeLabels.join(' / ')
  const buttonText = activeCount === 0 ? '전체' : activeLabels.slice(0, 3).join(' / ') + (activeCount > 3 ? ` 외 ${activeCount - 3}` : '')
  const close = useCallback(() => setOpen(false), [])

  const body = (
    <div className="flex flex-col gap-4">
      {sections.map((section) => (
        <SectionBody key={section.key} section={section} />
      ))}
    </div>
  )
  const resetButton = (
    <button type="button" disabled={!(canReset ?? activeCount > 0)} onClick={onReset} className="ui-btn ui-btn--ghost">
      모두 해제
    </button>
  )

  return (
    <>
      <button
        ref={triggerRef}
        type="button"
        aria-haspopup="dialog"
        aria-expanded={open}
        onClick={() => setOpen((prev) => !prev)}
        aria-label={`보기 조건: ${fullText}`}
        title={fullText}
        // .ui-btn이 flex:none이라 말줄임이 되도록 줄어들 수 있게 인라인으로 덮어쓴다(웹 최대 280px, 모바일은 줄 폭에 맞춤).
        style={{ flex: '0 1 auto', minWidth: 0 }}
        className={['ui-btn ui-btn--secondary max-w-full lg:max-w-[280px]', highlight ?? activeCount > 0 ? 'ui-btn--active' : ''].join(' ')}
      >
        <SlidersIcon width={16} height={16} aria-hidden="true" className="flex-none" />
        <span className="min-w-0 truncate">{buttonText}</span>
      </button>
      {open ? (
        isDesktop ? (
          <AnchoredPopover anchorRef={triggerRef} onClose={close} label="보기 조건" className="w-80 max-w-[calc(100vw-1rem)]">
            <div className="flex flex-col gap-4 p-4">
              {body}
              <div className="flex justify-end border-t border-line pt-3">{resetButton}</div>
            </div>
          </AnchoredPopover>
        ) : (
          <BottomSheet
            title="보기 조건"
            onClose={close}
            footer={
              <>
                {resetButton}
                <button type="button" onClick={close} className="ui-btn ui-btn--primary">
                  완료
                </button>
              </>
            }
          >
            {body}
          </BottomSheet>
        )
      ) : null}
    </>
  )
}

/** 켜진 조건을 칩 한 줄로 보여 주고 ×로 하나씩 해제한다. 없으면 아무것도 그리지 않는다(높이도 쓰지 않는다). */
export function ConditionChips({ chips }: { chips: { key: string; label: string; onRemove: () => void }[] }) {
  if (chips.length === 0) return null
  return (
    <div className="flex flex-none flex-wrap items-center gap-2" aria-label="적용 중인 조건">
      {chips.map((chip) => (
        <button
          key={chip.key}
          type="button"
          onClick={chip.onRemove}
          aria-label={`${chip.label} 조건 해제`}
          className="inline-flex min-h-[44px] items-center gap-1.5 rounded-full border border-line-2 bg-white px-3 t-sub font-medium text-ink lg:min-h-9"
        >
          {chip.label}
          <XIcon width={12} height={12} aria-hidden="true" />
        </button>
      ))}
    </div>
  )
}
