import { useState } from 'react'
import { FeedbackRow } from './FeedbackRow'
import { PencilIcon, PlusIcon, XIcon } from './icons'
import { Tag } from './Tag'
import { useSaveUserTags, useSubmitAnalysisFeedback } from '../hooks/useRecords'
import { ApiError } from '../lib/api'
import type { RecordDetail } from '../lib/records'

const TAG_MAX_LENGTH = 12
const TAGS_MAX_COUNT = 5

/** 서버가 허용하는 글자(한글·영문·숫자·밑줄·공백)만 남았는지. 서버가 최종 검사하고, 여기서는 안내용이다. */
const TAG_ALLOWED = /^[가-힣ㄱ-ㅎㅏ-ㅣa-zA-Z0-9_ ]+$/

/**
 * 기록 상세의 태그 영역. 서버가 주는 유효 태그(직접 고친 것 > AI 태그)를 칩으로 보이고, ✎로 편집 모드를 연다.
 * AI 분석이 꺼졌거나 실패한 기록도 태그를 직접 달 수 있다. 변경은 바로 저장하고 실패하면 이전 목록으로 되돌린다.
 */
export function RecordTagsSection({ record }: { record: RecordDetail }) {
  const saveTags = useSaveUserTags()
  const feedback = useSubmitAnalysisFeedback()
  const serverTags = record.tags ?? record.analysis?.tags ?? []
  const [editing, setEditing] = useState(false)
  const [draft, setDraft] = useState<string[]>([])
  const [input, setInput] = useState('')
  const [error, setError] = useState<string | null>(null)
  const [feedbackError, setFeedbackError] = useState<string | null>(null)

  const shown = editing ? draft : serverTags
  const tagsFeedback = record.analysis?.tagsFeedback ?? null
  const askable = record.aiStatus === 'DONE' && record.analysis != null && record.tagsSource !== 'USER' && serverTags.length > 0

  function openEdit() {
    setDraft(serverTags)
    setInput('')
    setError(null)
    setEditing(true)
  }

  function persist(next: string[], previous: string[]) {
    setDraft(next)
    saveTags.mutate(
      { id: record.id, tags: next },
      {
        onError: (mutationError) => {
          setDraft(previous)
          setError(mutationError instanceof ApiError ? mutationError.message : '저장하지 못했어요. 잠시 후 다시 시도해 주세요')
        },
      },
    )
  }

  function remove(index: number) {
    setError(null)
    persist(
      draft.filter((_, i) => i !== index),
      draft,
    )
  }

  function add(raw: string) {
    const tag = raw.trim().replace(/^#+/, '').trim().replace(/\s+/g, ' ')
    if (!tag) {
      setInput('')
      return
    }
    if (tag.length > TAG_MAX_LENGTH) {
      setError(`태그는 ${TAG_MAX_LENGTH}자까지 적을 수 있어요`)
      return
    }
    if (!TAG_ALLOWED.test(tag)) {
      setError('태그에는 한글·영문·숫자·밑줄만 쓸 수 있어요')
      return
    }
    if (draft.some((existing) => existing.toLowerCase() === tag.toLowerCase())) {
      setInput('')
      setError(null)
      return
    }
    if (draft.length >= TAGS_MAX_COUNT) {
      setError(`태그는 ${TAGS_MAX_COUNT}개까지 달 수 있어요`)
      return
    }
    setError(null)
    setInput('')
    persist([...draft, tag], draft)
  }

  function handleConfirm() {
    if (feedback.isPending) return
    setFeedbackError(null)
    feedback.mutate(
      { id: record.id, payload: { tags: 'CONFIRMED' } },
      { onError: (e) => setFeedbackError(e instanceof ApiError ? e.message : '잠시 후 다시 시도해 주세요') },
    )
  }

  function handleDispute() {
    if (feedback.isPending) return
    setFeedbackError(null)
    openEdit()
    feedback.mutate(
      { id: record.id, payload: { tags: 'DISPUTED' } },
      { onError: (e) => setFeedbackError(e instanceof ApiError ? e.message : '잠시 후 다시 시도해 주세요') },
    )
  }

  return (
    <div className="flex flex-col gap-2">
      <div className="flex flex-wrap items-center gap-2">
        {shown.map((tag, index) =>
          editing ? (
            <button
              key={tag}
              type="button"
              onClick={() => remove(index)}
              aria-label={`${tag} 태그 지우기`}
              className="inline-flex min-h-11 items-center gap-1.5 rounded-lg border border-line-2 bg-white px-4 t-sub font-medium text-ink"
            >
              {tag}
              <XIcon width={14} height={14} aria-hidden="true" />
            </button>
          ) : (
            <Tag key={tag} variant="topic">
              {tag}
            </Tag>
          ),
        )}
        {editing && shown.length < TAGS_MAX_COUNT ? (
          <div className="flex items-center gap-1.5">
            <input
              value={input}
              onChange={(event) => {
                const value = event.target.value
                if (value.includes(',')) {
                  add(value.split(',')[0])
                  return
                }
                setInput(value)
              }}
              onKeyDown={(event) => {
                if (event.key === 'Enter') {
                  event.preventDefault()
                  add(input)
                }
              }}
              placeholder="+ 태그 추가"
              aria-label="태그 추가"
              maxLength={TAG_MAX_LENGTH + 1}
              autoFocus
              className="h-11 w-32 rounded-lg border border-input bg-white px-3 t-sub text-ink outline-none"
            />
            <button
              type="button"
              onClick={() => add(input)}
              aria-label="태그 추가하기"
              className="inline-flex h-11 w-11 items-center justify-center rounded-lg border border-line-2 bg-white text-ink"
            >
              <PlusIcon width={16} height={16} aria-hidden="true" />
            </button>
          </div>
        ) : null}
        {!editing && serverTags.length === 0 ? (
          <button
            type="button"
            onClick={openEdit}
            className="inline-flex min-h-11 items-center gap-1 rounded-lg border border-dashed border-line-2 bg-transparent px-3 t-sub font-medium text-ink-2"
          >
            <PlusIcon width={14} height={14} aria-hidden="true" />
            태그 추가
          </button>
        ) : null}
        {!editing ? (
          <button
            type="button"
            onClick={openEdit}
            aria-label="태그 편집"
            className="inline-flex h-11 w-11 items-center justify-center rounded-full bg-transparent text-ink-3 hover:bg-[color-mix(in_srgb,var(--color-ink)_6%,transparent)] hover:text-ink-2"
          >
            <PencilIcon width={16} height={16} aria-hidden="true" />
          </button>
        ) : null}
      </div>

      {editing ? (
        <div className="flex flex-col gap-2">
          <p className="t-cap text-ink-2">
            {TAG_MAX_LENGTH}자까지, 최대 {TAGS_MAX_COUNT}개예요. Enter나 쉼표(,)로 추가해요. 쓰신 글은 바뀌지 않아요.
          </p>
          {error ? <p className="t-sub text-ink-2">{error}</p> : null}
          <div>
            <button
              type="button"
              onClick={() => setEditing(false)}
              className="inline-flex min-h-11 items-center rounded-lg border border-line-2 bg-white px-4 t-sub font-medium text-ink"
            >
              완료
            </button>
          </div>
        </div>
      ) : (
        <>
          {record.tagsSource === 'USER' ? <p className="t-cap text-ink-2">내가 고른 태그예요</p> : null}
          {askable ? (
            <FeedbackRow
              question="태그가 맞나요?"
              status={tagsFeedback === 'CONFIRMED' ? 'positive' : tagsFeedback === 'DISPUTED' ? 'negative' : null}
              pending={feedback.isPending}
              onPositive={handleConfirm}
              onNegative={handleDispute}
              errorMessage={feedbackError}
              collapseOnNegative
            />
          ) : null}
        </>
      )}
    </div>
  )
}
