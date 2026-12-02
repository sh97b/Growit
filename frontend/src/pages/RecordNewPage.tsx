import { useEffect, useRef, useState } from 'react'
import { Link, useNavigate, useSearchParams } from 'react-router-dom'
import { useQuery, useQueryClient } from '@tanstack/react-query'
import { Button } from '../components/Button'
import { EmptyState } from '../components/EmptyState'
import { HobbyInlineCreate } from '../components/HobbyInlineCreate'
import { Loading } from '../components/Loading'
import { Note } from '../components/Note'
import { PageHeader, Split } from '../components/PageLayout'
import { RecentRecordsCard } from '../components/RecentRecordsCard'
import { RecordFormFields } from '../components/RecordFormFields'
import { TopicChips } from '../components/TopicChips'
import { CheckCircleIcon, PencilIcon, RefreshIcon, SparkleIcon } from '../components/icons'
import { useCurrentUser } from '../hooks/useCurrentUser'
import { useHobbies } from '../hooks/useHobbies'
import { useLatestNextAction } from '../hooks/useLatestNextAction'
import { ApiError } from '../lib/api'
import { formatMonthDay, todayLocalDate, yesterdayLocalDate } from '../lib/date'
import { queueOfflineRecord, type OfflineQueueItem } from '../lib/offlineQueue'
import type { DateMode } from '../lib/recordForm'
import {
  clearRecordDraft,
  isRecordDraftEmpty,
  loadRecordDraft,
  saveRecordDraft,
  type RecordDraft,
} from '../lib/recordDraft'
import { createRecord, fetchRecords, markNextActionTried, type Feeling } from '../lib/records'

const DEFAULT_ERROR_MESSAGE = '저장하지 못했어요. 쓴 글은 이 기기에 남아 있어요.'
const DRAFT_SAVE_DELAY_MS = 500

export function RecordNewPage() {
  const navigate = useNavigate()
  const [searchParams] = useSearchParams()
  const queryClient = useQueryClient()
  const { data: currentUser, isLoading: userLoading } = useCurrentUser()
  const { data: hobbies, isLoading: hobbiesLoading } = useHobbies(false)
  const recentQuery = useQuery({ queryKey: ['records', 'recent'], queryFn: () => fetchRecords({ size: 1 }) })

  const activeHobbies = hobbies ?? []
  const [hobbyId, setHobbyId] = useState<number | null>(null)
  // 지난 제안 칩은 지금 고른 분야의 가장 최근 제안만 보여 준다(분야를 바꾸면 그 분야 것으로 바뀐다).
  const effectiveHobbyId = (activeHobbies.find((hobby) => hobby.id === hobbyId) ?? activeHobbies[0])?.id ?? null
  const latestNextActionQuery = useLatestNextAction(effectiveHobbyId, { enabled: effectiveHobbyId != null })

  const [hobbyPickerOpen, setHobbyPickerOpen] = useState(false)
  const [content, setContent] = useState('')
  const [moreOpen, setMoreOpen] = useState(false)
  const [dateMode, setDateMode] = useState<DateMode>('today')
  const [customDate, setCustomDate] = useState(todayLocalDate())
  const [minutes, setMinutes] = useState<number | null>(null)
  const [difficulty, setDifficulty] = useState('')
  const [improvement, setImprovement] = useState('')
  const [feeling, setFeeling] = useState<Feeling | null>(null)
  const [customFeelingId, setCustomFeelingId] = useState<number | null>(null)
  const [draftRestored, setDraftRestored] = useState(false)
  const [suggestionOn, setSuggestionOn] = useState(true)
  const [dismissedSuggestionId, setDismissedSuggestionId] = useState<number | null>(null)

  const [submitting, setSubmitting] = useState(false)
  const [saveError, setSaveError] = useState<string | null>(null)
  const [offlineSaved, setOfflineSaved] = useState<OfflineQueueItem | null>(null)

  const initializedRef = useRef(false)

  useEffect(() => {
    if (initializedRef.current) return
    if (hobbiesLoading || recentQuery.isLoading || userLoading) return
    initializedRef.current = true

    const savedDraft = currentUser ? loadRecordDraft(currentUser.id) : null
    // 예전 주제 칩이 글 칸에 "러닝: "처럼 이름만 채워 두었던 초안 찌꺼기는 빈 글로 본다(자동 저장돼 남아 있을 수 있다).
    const draft = savedDraft && /^\S{1,12}:\s*$/.test(savedDraft.content.trim()) ? { ...savedDraft, content: '' } : savedDraft
    const activeIds = new Set(activeHobbies.map((hobby) => hobby.id))
    const recentHobbyId = recentQuery.data?.items[0]?.hobbyId ?? null

    const requestedHobbyId = Number(searchParams.get('hobbyId'))
    const defaultHobbyId =
      Number.isFinite(requestedHobbyId) && activeIds.has(requestedHobbyId)
        ? requestedHobbyId
        : draft?.hobbyId != null && activeIds.has(draft.hobbyId)
        ? draft.hobbyId
        : recentHobbyId != null && activeIds.has(recentHobbyId)
          ? recentHobbyId
          : (activeHobbies[0]?.id ?? null)

    setHobbyId(defaultHobbyId)
    if (draft) {
      setContent(draft.content)
      setMinutes(draft.minutes)
      setDifficulty(draft.difficulty)
      setImprovement(draft.improvement ?? '')
      setFeeling(draft.feeling)
      if (!isRecordDraftEmpty(draft)) {
        setDraftRestored(true)
        setMoreOpen(draft.minutes != null || draft.difficulty !== '' || (draft.improvement ?? '') !== '' || draft.feeling != null)
      }
    }
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [hobbiesLoading, recentQuery.isLoading, userLoading])

  useEffect(() => {
    if (!initializedRef.current || !currentUser) return
    const draft: RecordDraft = { hobbyId, content, minutes, difficulty, improvement, feeling }
    const timer = setTimeout(() => {
      if (isRecordDraftEmpty(draft)) {
        clearRecordDraft(currentUser.id)
      } else {
        saveRecordDraft(currentUser.id, draft)
      }
    }, DRAFT_SAVE_DELAY_MS)
    return () => clearTimeout(timer)
  }, [hobbyId, content, minutes, difficulty, improvement, feeling, currentUser])

  if (userLoading || hobbiesLoading || recentQuery.isLoading) {
    return <Loading />
  }

  if (activeHobbies.length === 0) {
    return (
      <EmptyState
        title="아직 활동 분야가 없어요"
        description="기록을 쓰려면 먼저 활동 분야를 하나 만들어 주세요."
        action={
          <div className="flex w-full max-w-xs flex-col items-center gap-3">
            <div className="w-full">
              <HobbyInlineCreate onCreated={(hobby) => setHobbyId(hobby.id)} autoFocus />
            </div>
            <Link
              to="/settings/hobbies"
              className="t-sub font-medium text-base-ink no-underline rounded-full px-2 -mx-2 hover:bg-[color-mix(in_srgb,var(--color-base)_10%,transparent)] focus-visible:bg-[color-mix(in_srgb,var(--color-base)_10%,transparent)]"
            >
              활동 분야 관리로 가기
            </Link>
          </div>
        }
      />
    )
  }

  const selectedHobby = activeHobbies.find((hobby) => hobby.id === hobbyId) ?? activeHobbies[0]
  const today = todayLocalDate()
  const recordDate = dateMode === 'today' ? today : dateMode === 'yesterday' ? yesterdayLocalDate() : customDate
  // 지난 제안: 가장 최근 기록의 다음에 해 볼 일 중 아직 반응이 없는 것. 닫으면 이 화면에서는 다시 안 보인다.
  const latestNextAction = latestNextActionQuery.data
  const suggestion =
    latestNextAction && latestNextAction.state == null && latestNextAction.recordId !== dismissedSuggestionId
      ? latestNextAction
      : null

  async function handleSave() {
    if (submitting || !selectedHobby) return
    const trimmedContent = content.trim()
    if (!trimmedContent) {
      setSaveError('한 일을 입력해 주세요')
      return
    }
    setSaveError(null)
    setSubmitting(true)
    try {
      const created = await createRecord({
        hobbyId: selectedHobby.id,
        recordDate,
        content: trimmedContent,
        minutes: minutes ?? undefined,
        difficulty: difficulty.trim() || undefined,
        improvement: improvement.trim() || null,
        feeling: feeling ?? undefined,
        customFeelingId: customFeelingId ?? undefined,
      })
      if (currentUser) clearRecordDraft(currentUser.id)
      if (suggestion && suggestionOn) {
        markNextActionTried(suggestion.recordId)
          .then(() => queryClient.invalidateQueries({ queryKey: ['records', 'next-action'] }))
          .catch(() => {
            // 반응 저장이 실패해도 기록 저장 자체는 이미 성공했으니 조용히 넘어간다.
          })
      }
      queryClient.invalidateQueries({ queryKey: ['records'] })
      queryClient.invalidateQueries({ queryKey: ['hobbies'] })
      queryClient.invalidateQueries({ queryKey: ['stats'] })
      navigate(`/records/${created.id}/saved`, { replace: true })
    } catch (error) {
      if (!(error instanceof ApiError) && currentUser) {
        const item = queueOfflineRecord(
          currentUser.id,
          {
            hobbyId: selectedHobby.id,
            recordDate,
            content: trimmedContent,
            minutes: minutes ?? undefined,
            difficulty: difficulty.trim() || undefined,
            improvement: improvement.trim() || null,
            feeling: feeling ?? undefined,
            customFeelingId: customFeelingId ?? undefined,
          },
          selectedHobby.name,
        )
        clearRecordDraft(currentUser.id)
        setOfflineSaved(item)
        return
      }
      setSaveError(error instanceof ApiError ? error.message : DEFAULT_ERROR_MESSAGE)
    } finally {
      setSubmitting(false)
    }
  }

  function toggleMinutes(preset: number) {
    setMinutes((prev) => (prev === preset ? null : preset))
  }

  function handleMinutesInput(value: string) {
    if (value === '') {
      setMinutes(null)
      return
    }
    const parsed = Number(value)
    if (Number.isNaN(parsed)) return
    setMinutes(Math.max(0, Math.min(1440, Math.round(parsed))))
  }

  function selectCustomFeeling(id: number | null) {
    setCustomFeelingId(id)
    if (id != null) setFeeling(null)
  }

  function toggleFeeling(value: Feeling) {
    setCustomFeelingId(null)
    setFeeling((prev) => (prev === value ? null : value))
  }

  if (offlineSaved) {
    return (
      <div className="flex flex-col gap-6 lg:mx-auto lg:max-w-[45rem]">
        <div className="flex flex-col gap-1">
          <div className="flex items-center gap-2.5">
            <span className="flex h-8 w-8 flex-none items-center justify-center rounded-full bg-[color-mix(in_srgb,var(--color-base)_12%,white)] text-base-ink">
              <CheckCircleIcon width={18} height={18} />
            </span>
            <h1 className="font-serif t-section font-semibold">기기에 저장했어요</h1>
          </div>
          <span className="pl-[2.625rem] t-sub text-ink-2">
            {formatMonthDay(offlineSaved.recordDate)} · {offlineSaved.hobbyName} · 연결되면 자동으로 올려요
          </span>
        </div>
        <div className="flex flex-col gap-1 rounded-xl bg-surface p-4">
          <p className="text-ink">AI 한 줄은 연결된 뒤에 보여드려요.</p>
        </div>
        <button
          type="button"
          onClick={() => navigate('/')}
          className="inline-flex min-h-11 w-full items-center justify-center rounded-lg bg-base px-5 text-body-min font-medium text-white lg:w-fit"
        >
          홈으로
        </button>
      </div>
    )
  }

  const sideContent = (
    <>
      <TopicChips />
      <RecentRecordsCard limit={3} showAllLink={false} />
    </>
  )

  const main = (
    <>
      <RecordFormFields
        activeHobbies={activeHobbies}
        hobbyId={selectedHobby.id}
        hobbyPickerOpen={hobbyPickerOpen}
        onToggleHobbyPicker={() => setHobbyPickerOpen((open) => !open)}
        onHobbyChange={(id) => {
          setHobbyId(id)
          setHobbyPickerOpen(false)
        }}
        content={content}
        onContentChange={setContent}
        moreOpen={moreOpen}
        onToggleMore={() => setMoreOpen((open) => !open)}
        dateMode={dateMode}
        onDateModeChange={setDateMode}
        customDate={customDate}
        onCustomDateChange={setCustomDate}
        today={today}
        minutes={minutes}
        onToggleMinutes={toggleMinutes}
        onMinutesInput={handleMinutesInput}
        difficulty={difficulty}
        improvement={improvement}
        onImprovementChange={setImprovement}
        onDifficultyChange={setDifficulty}
        feeling={feeling}
        onToggleFeeling={toggleFeeling}
        customFeelingId={customFeelingId}
        onSelectCustomFeeling={selectCustomFeeling}
        submitting={submitting}
        banner={
          draftRestored ? (
            <div className="flex w-fit items-center gap-2 rounded-[0.625rem] bg-[color-mix(in_srgb,var(--color-base)_9%,white)] px-3 py-2 t-sub text-ink">
              <PencilIcon width={16} height={16} />
              쓰던 글이 남아 있어요
            </div>
          ) : null
        }
        suggestionChip={
          suggestion ? (
            <div className="flex flex-wrap gap-2">
              <button
                type="button"
                aria-pressed={suggestionOn}
                aria-label={`지난 제안: ${suggestion.text}`}
                onClick={() => setSuggestionOn((prev) => !prev)}
                className={[
                  'inline-flex min-h-11 items-center gap-1.5 rounded-lg border px-4 t-sub font-medium',
                  suggestionOn
                    ? 'border-base bg-[color-mix(in_srgb,var(--color-base)_9%,white)] text-base-ink'
                    : 'border-line-2 bg-white text-ink-2',
                ].join(' ')}
              >
                <SparkleIcon width={14} height={14} />
                {suggestion.text}
              </button>
              <button
                type="button"
                aria-label="지난 제안 닫기"
                onClick={() => setDismissedSuggestionId(suggestion.recordId)}
                className="inline-flex min-h-11 min-w-11 items-center justify-center rounded-lg text-ink-3"
              >
                <span aria-hidden="true">×</span>
              </button>
            </div>
          ) : null
        }
      />

      {saveError ? (
        <div className="flex flex-col gap-3">
          <Note variant="sand">{saveError}</Note>
          <div className="flex flex-col items-start gap-1 lg:items-end">
            <Button type="button" block disabled={submitting} onClick={handleSave} className="lg:w-auto lg:self-end">
              <RefreshIcon width={16} height={16} />
              다시 저장
            </Button>
            <button
              type="button"
              onClick={() => setSaveError(null)}
              className="mx-auto inline-flex min-h-11 items-center t-sub font-medium text-base-ink no-underline rounded-full px-2 hover:bg-[color-mix(in_srgb,var(--color-base)_10%,transparent)] focus-visible:bg-[color-mix(in_srgb,var(--color-base)_10%,transparent)]"
            >
              나중에 저장
            </button>
          </div>
        </div>
      ) : (
        <Button type="button" block disabled={submitting} onClick={handleSave} className="lg:w-auto lg:self-end">
          {moreOpen ? '저장하기' : '한 줄만 저장하기'}
        </Button>
      )}
    </>
  )

  return (
    <div className="flex flex-col gap-4 lg:min-h-0 lg:flex-1 lg:gap-4">
      <PageHeader title="오늘의 기록" />
      <Split
        main={main}
        side={<div className="hidden lg:flex lg:flex-col lg:gap-5">{sideContent}</div>}
        className="lg:min-h-0 lg:flex-1"
      />
    </div>
  )
}
