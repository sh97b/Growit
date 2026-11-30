import { useEffect, useRef, useState, type ReactNode } from 'react'
import { Note } from './Note'
import { ThumbsDownIcon, ThumbsUpIcon } from './icons'

const MESSAGE_DURATION_MS = 1500
const COLLAPSE_MS = 200

export type FeedbackRowStatus = 'positive' | 'negative' | 'edited' | null

type EditHelpers = {
  markSaved: () => void
  cancel: () => void
}

type Props = {
  question: string
  status: FeedbackRowStatus
  pending?: boolean
  onPositive: () => void
  onNegative: () => void
  thanksMessage?: string
  savedMessage?: string
  /**
   * 있으면 "맞나요?" 모델: 달라요를 누르면 즉시 고치기 영역이 열리고(접히지 않음),
   * 저장(markSaved)해야 "고쳤어요" 후 접힌다. 없으면 "도움됐나요?" 모델: 맞아요·아쉬워요
   * 둘 다 바로 고마워요 메시지 후 접힌다.
   */
  editArea?: (helpers: EditHelpers) => ReactNode
  /** 고치기 영역을 열기 전에(달라요·고치기·다시 고치기 모두) 초안을 채우는 등 준비할 일. */
  onBeforeOpenEdit?: () => void
  /** "맞나요?" 모델에서, 아직 답하지 않았어도 바로 고칠 수 있는 항상 보이는 버튼. */
  editTriggerLabel?: string
  /** editTriggerLabel을 status==='edited'일 때도 계속 보여 줄지(기본은 그때 숨기고 editedActionLabel로 대체). */
  editTriggerAlwaysVisible?: boolean
  /** "맞나요?" 모델에서 status==='edited'일 때 접힌 줄 아래 계속 보이는 안내. */
  editedMessage?: string
  editedActionLabel?: string
  /** "도움됐나요?" 모델에서 status==='negative'일 때 계속 보이는 안내 링크(예: 기록 상세에서 고치기). */
  negativeLink?: { label: string; onAction: () => void }
  errorMessage?: string | null
  /** 달라요를 누르면 고마워요 문구 없이 바로 줄을 접는다(뒤이어 다른 화면이 열리는 경우, 예: 태그 편집). */
  collapseOnNegative?: boolean
}

/**
 * 모든 AI 결과 피드백 줄(태그·한 줄 요약·변화 해석·지표 해석·회고 등)이 같은 동작 방식을 쓰게
 * 묶은 공용 부품(U4). editArea 유무로 "맞나요?"(고치기 가능)와 "도움됐나요?"(고치기 없음) 두
 * 모델을 모두 표현한다.
 */
export function FeedbackRow({
  question,
  status,
  pending = false,
  onPositive,
  onNegative,
  thanksMessage = '피드백 고마워요',
  savedMessage = '고쳤어요',
  editArea,
  onBeforeOpenEdit,
  editTriggerLabel,
  editTriggerAlwaysVisible = false,
  editedMessage,
  editedActionLabel,
  negativeLink,
  errorMessage,
  collapseOnNegative = false,
}: Props) {
  const [transientMessage, setTransientMessage] = useState<string | null>(null)
  const [editingOverride, setEditingOverride] = useState<boolean | null>(null)
  const timerRef = useRef<ReturnType<typeof setTimeout> | null>(null)
  const collapseTimerRef = useRef<ReturnType<typeof setTimeout> | null>(null)
  // 이미 서버에 답이 저장된 항목은 처음부터 줄을 그리지 않는다(답을 바꾸는 기능은 없다). 방금 답한 경우에만
  // 선택 표시 → "피드백 고마워요" 1.5초 → 높이 접힘(200ms) 순서로 사라진다.
  const answeredAtMount = useRef(status !== null)
  const [phase, setPhase] = useState<'shown' | 'collapsing' | 'gone'>(status !== null ? 'gone' : 'shown')

  useEffect(() => {
    return () => {
      if (timerRef.current) clearTimeout(timerRef.current)
      if (collapseTimerRef.current) clearTimeout(collapseTimerRef.current)
    }
  }, [])

  // 같은 자리에 다른 결과가 들어오는 경우(분야·기간을 바꿔 새 해석이 뜰 때)에도 서버 상태를 따른다:
  // 답이 없으면 다시 보이고, 이미 답이 있으면(방금 누른 흐름이 아닐 때) 그리지 않는다.
  useEffect(() => {
    if (status === null && phase !== 'shown') {
      answeredAtMount.current = false
      setPhase('shown')
    } else if (status !== null && phase === 'shown' && !transientMessage) {
      setPhase('gone')
    }
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [status])

  function startCollapse() {
    setPhase('collapsing')
    const reduceMotion = window.matchMedia('(prefers-reduced-motion: reduce)').matches
    if (collapseTimerRef.current) clearTimeout(collapseTimerRef.current)
    collapseTimerRef.current = setTimeout(() => setPhase('gone'), reduceMotion ? 0 : COLLAPSE_MS)
  }

  // 실패하면(부모가 errorMessage를 채우면) 낙관적으로 바꿨던 상태를 모두 되돌린다.
  useEffect(() => {
    if (!errorMessage) return
    if (timerRef.current) clearTimeout(timerRef.current)
    if (collapseTimerRef.current) clearTimeout(collapseTimerRef.current)
    setTransientMessage(null)
    setEditingOverride(null)
    if (!answeredAtMount.current) setPhase('shown')
  }, [errorMessage])

  const editing = editArea ? (editingOverride ?? status === 'negative') : false

  function showMessage(message: string, onEnd?: () => void) {
    setTransientMessage(message)
    if (timerRef.current) clearTimeout(timerRef.current)
    timerRef.current = setTimeout(() => {
      setTransientMessage(null)
      onEnd?.()
    }, MESSAGE_DURATION_MS)
  }

  function openEdit() {
    onBeforeOpenEdit?.()
    setEditingOverride(true)
  }

  function handlePositive() {
    if (pending || status === 'positive') return
    if (editArea) setEditingOverride(false)
    showMessage(thanksMessage, startCollapse)
    onPositive()
  }

  function handleNegative() {
    if (pending || (!editArea && status === 'negative')) return
    if (editArea) {
      openEdit()
      onNegative()
      startCollapse()
      return
    }
    if (collapseOnNegative) {
      onNegative()
      startCollapse()
      return
    }
    showMessage(thanksMessage, startCollapse)
    onNegative()
  }

  function markSaved() {
    showMessage(savedMessage)
    setEditingOverride(false)
  }

  function cancelEdit() {
    setEditingOverride(false)
  }

  const positiveOn = status === 'positive'
  const negativeOn = status === 'negative' || status === 'edited'
  const iconButton = (on: boolean, label: string, onClick: () => void, Icon: typeof ThumbsUpIcon) => (
    <button
      type="button"
      aria-label={label}
      aria-pressed={on}
      onClick={onClick}
      className={[
        'inline-flex h-10 w-10 items-center justify-center rounded-full bg-transparent hover:bg-[color-mix(in_srgb,var(--color-ink)_6%,transparent)]',
        on ? 'text-base-ink' : 'text-ink-3 hover:text-ink-2',
      ].join(' ')}
    >
      <Icon width={18} height={18} aria-hidden="true" fill={on ? 'currentColor' : 'none'} />
    </button>
  )

  const triggerButton =
    editArea && editTriggerLabel && !editing && (editTriggerAlwaysVisible || status !== 'edited') ? (
      <button
        type="button"
        onClick={openEdit}
        className="inline-flex min-h-10 items-center t-sub font-medium text-base-ink no-underline rounded-full px-2 hover:bg-[color-mix(in_srgb,var(--color-base)_10%,transparent)] focus-visible:bg-[color-mix(in_srgb,var(--color-base)_10%,transparent)]"
      >
        {editTriggerLabel}
      </button>
    ) : null

  return (
    <div className="flex flex-col gap-2">
      <div className="flex flex-col gap-2">
        {phase === 'gone' ? (
          transientMessage || triggerButton ? (
            <div className="flex flex-wrap items-center justify-end gap-1">
              {transientMessage ? <span className="t-cap mr-1 text-ink-2">{transientMessage}</span> : null}
              {triggerButton}
            </div>
          ) : null
        ) : (
        <div className={['grid-collapse', phase === 'collapsing' ? 'is-collapsed' : ''].join(' ')}>
        <div>
        <div className="flex flex-wrap items-center justify-end gap-1">
          {transientMessage ? <span className="t-cap mr-1 text-ink-2">{transientMessage}</span> : null}
          {triggerButton}
          <div className="group relative flex items-center" role="group" aria-label={question}>
            <span
              role="tooltip"
              className="t-cap pointer-events-none absolute bottom-full right-0 z-10 mb-1 hidden whitespace-nowrap rounded-md bg-ink px-2 py-1 text-white lg:group-focus-within:block lg:group-hover:block"
            >
              {question}
            </span>
            {iconButton(positiveOn, '도움이 됐어요', handlePositive, ThumbsUpIcon)}
            {iconButton(negativeOn, '도움이 안 됐어요', handleNegative, ThumbsDownIcon)}
          </div>
        </div>
        </div>
        </div>
        )}
        {editArea && editing ? editArea({ markSaved, cancel: cancelEdit }) : null}
      </div>

      {editArea && status === 'edited' && !editing ? (
        <div className="flex flex-wrap items-center gap-2">
          {editedMessage ? <span className="t-sub text-ink-2">{editedMessage}</span> : null}
          {editedActionLabel ? (
            <button
              type="button"
              onClick={openEdit}
              className="inline-flex min-h-11 items-center t-sub font-medium text-base-ink no-underline rounded-full px-2 -mx-2 hover:bg-[color-mix(in_srgb,var(--color-base)_10%,transparent)] focus-visible:bg-[color-mix(in_srgb,var(--color-base)_10%,transparent)]"
            >
              {editedActionLabel}
            </button>
          ) : null}
        </div>
      ) : null}

      {!editArea && status === 'negative' && negativeLink ? (
        <button
          type="button"
          onClick={negativeLink.onAction}
          className="inline-flex min-h-11 w-fit items-center gap-1.5 self-start t-sub font-medium text-base-ink no-underline rounded-full px-2 -mx-2 hover:bg-[color-mix(in_srgb,var(--color-base)_10%,transparent)] focus-visible:bg-[color-mix(in_srgb,var(--color-base)_10%,transparent)]"
        >
          {negativeLink.label}
        </button>
      ) : null}

      {errorMessage ? <Note variant="sand">{errorMessage}</Note> : null}
    </div>
  )
}
