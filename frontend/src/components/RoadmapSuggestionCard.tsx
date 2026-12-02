import { useEffect, useState } from 'react'
import { Button } from './Button'
import { useAnswerRoadmapSuggestion } from '../hooks/useRecords'
import { useSetItemDone } from '../hooks/useRoadmap'
import { ApiError } from '../lib/api'
import type { RecordDetail } from '../lib/records'

/**
 * 오늘 기록이 로드맵 항목을 해 본 것으로 보일 때만 나오는 작은 카드. 자동으로 체크하지 않고 사용자가 고른다.
 * 체크한 뒤에 단계가 모두 끝났으면 차분한 한 줄을 이 자리에 남긴다(카드가 답을 받아 사라져도 그 한 줄은 유지).
 */
type Phase = 'idle' | 'message' | 'fading' | 'collapsing' | 'gone'

const FADE_MS = 200
const COLLAPSE_MS = 200
/** 체크 안내("체크해 뒀어요.")를 보여 주는 시간. 단계 완료 문구는 읽을 시간이 더 필요해 길게 둔다. */
const MESSAGE_MS = 1000
const STEP_MESSAGE_MS = 2500

function prefersReducedMotion(): boolean {
  return typeof window !== 'undefined' && window.matchMedia('(prefers-reduced-motion: reduce)').matches
}

export function RoadmapSuggestionCard({ record }: { record: RecordDetail }) {
  const suggestion = record.analysis?.roadmapSuggestion ?? null
  const setDone = useSetItemDone(record.hobbyId)
  const answer = useAnswerRoadmapSuggestion()
  const [doneMessage, setDoneMessage] = useState<string | null>(null)
  const [errorMessage, setErrorMessage] = useState<string | null>(null)
  // 답을 저장하면 서버 응답에서 제안이 사라지므로, 접히는 동안의 모양은 이 화면 안의 상태로만 이어 간다.
  const [phase, setPhase] = useState<Phase>('idle')

  // 안내 → 페이드(200ms) → 높이 접기(200ms) → 사라짐. 움직임 줄이기면 단계 사이를 기다리지 않는다.
  useEffect(() => {
    const reduced = prefersReducedMotion()
    let timer: number | undefined
    if (phase === 'message') {
      timer = window.setTimeout(() => setPhase('fading'), doneMessage && doneMessage !== CHECKED_MESSAGE ? STEP_MESSAGE_MS : MESSAGE_MS)
    } else if (phase === 'fading') {
      timer = window.setTimeout(() => setPhase('collapsing'), reduced ? 0 : FADE_MS)
    } else if (phase === 'collapsing') {
      timer = window.setTimeout(() => setPhase('gone'), reduced ? 0 : COLLAPSE_MS)
    }
    return () => window.clearTimeout(timer)
  }, [phase, doneMessage])

  function check() {
    if (!suggestion) return
    setErrorMessage(null)
    setDone.mutate(
      { id: suggestion.itemId, done: true },
      {
        onSuccess: (roadmap) => {
          setDoneMessage(roadmap.completedStepMessage ?? CHECKED_MESSAGE)
          setPhase('message')
          answer.mutate({ recordId: record.id, value: 'CHECKED' })
        },
        onError: (error) => setErrorMessage(error instanceof ApiError ? error.message : '잠시 후 다시 시도해 주세요'),
      },
    )
  }

  function dismiss() {
    setErrorMessage(null)
    setPhase('collapsing')
    answer.mutate(
      { recordId: record.id, value: 'DISMISSED' },
      {
        // 저장에 실패하면 카드를 그대로 두고 차분히 알린다.
        onError: (error) => {
          setPhase('idle')
          setErrorMessage(error instanceof ApiError ? error.message : '잠시 후 다시 시도해 주세요')
        },
      },
    )
  }

  if (phase === 'gone') return null
  if (phase === 'idle' && !suggestion) return null

  const collapsed = phase === 'collapsing'
  const faded = phase === 'fading' || phase === 'collapsing'

  return (
    <div className={['grid-collapse', collapsed ? 'is-collapsed' : ''].join(' ')}>
      <div>
        <div className={['transition-opacity duration-200 motion-reduce:transition-none', faded ? 'opacity-0' : 'opacity-100'].join(' ')}>
          {doneMessage && phase !== 'idle' ? (
            <p role="status" className="rounded-2xl bg-surface px-5 py-4 text-body-min leading-[1.6] text-ink">
              {doneMessage}
            </p>
          ) : suggestion ? (
            <div className="flex flex-col gap-3 rounded-2xl bg-surface p-5">
              <p className="break-words text-body-min leading-[1.6] text-ink">
                &apos;{suggestion.text}&apos; 항목을 해 본 것 같아요. 체크해 둘까요?
              </p>
              <p className="text-caption-min text-ink-2">{suggestion.stepTitle}</p>
              <div className="flex flex-col gap-2 lg:flex-row">
                <Button type="button" size="sm" className="min-h-11 lg:min-h-9" disabled={setDone.isPending || phase !== 'idle'} onClick={check}>
                  체크해 둘게요
                </Button>
                <Button
                  type="button"
                  size="sm"
                  variant="secondary"
                  className="min-h-11 lg:min-h-9"
                  disabled={answer.isPending || phase !== 'idle'}
                  onClick={dismiss}
                >
                  아니에요
                </Button>
              </div>
              {errorMessage ? <p className="text-caption-min text-ink-2">{errorMessage}</p> : null}
            </div>
          ) : null}
        </div>
      </div>
    </div>
  )
}

const CHECKED_MESSAGE = '체크해 뒀어요.'
