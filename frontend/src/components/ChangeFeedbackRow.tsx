import { useState } from 'react'
import { FeedbackRow } from './FeedbackRow'
import { ApiError } from '../lib/api'
import { useSubmitAnalysisFeedback } from '../hooks/useRecords'
import type { RecordAnalysis, RecordDetail } from '../lib/records'

/**
 * "달라진 점" 카드의 피드백 줄. 변화 탭·회고 등 다른 AI 피드백과 같은 FeedbackRow(질문 + [맞아요][달라요])를 쓴다.
 * 누르면 즉시 선택이 바뀌고(낙관적 갱신), 저장에 실패하면 hook이 되돌린 뒤 차분한 안내를 보여 준다.
 */
export function ChangeFeedbackRow({ record, analysis }: { record: RecordDetail; analysis: RecordAnalysis }) {
  const feedback = useSubmitAnalysisFeedback()
  const [errorMessage, setErrorMessage] = useState<string | null>(null)

  function submit(value: 'HELPFUL' | 'NOT_HELPFUL') {
    setErrorMessage(null)
    feedback.mutate(
      { id: record.id, payload: { change: value } },
      {
        onError: (mutationError) => {
          setErrorMessage(mutationError instanceof ApiError ? mutationError.message : '잠시 후 다시 시도해 주세요')
        },
      },
    )
  }

  // 응원 한마디만 있는 카드에는 피드백을 묻지 않는다.
  if (!analysis.change?.text) return null

  return (
    <FeedbackRow
      question="이 달라진 점이 도움이 됐나요?"
      status={analysis.changeFeedback === 'HELPFUL' ? 'positive' : analysis.changeFeedback === 'NOT_HELPFUL' ? 'negative' : null}
      pending={feedback.isPending}
      onPositive={() => submit('HELPFUL')}
      onNegative={() => submit('NOT_HELPFUL')}
      errorMessage={errorMessage}
    />
  )
}
