import { useState } from 'react'
import { useNavigate, useParams } from 'react-router-dom'
import { Button } from '../components/Button'
import { Loading } from '../components/Loading'
import { Note } from '../components/Note'
import { PageHeader, Split } from '../components/PageLayout'
import { RecentRecordsCard } from '../components/RecentRecordsCard'
import { RecordFormFields } from '../components/RecordFormFields'
import { TopicChips } from '../components/TopicChips'
import { useCustomFeelings } from '../hooks/useCustomFeelings'
import { useIsDesktop } from '../hooks/useIsDesktop'
import { useHobbies, type Hobby } from '../hooks/useHobbies'
import { useRecord, useUpdateRecord } from '../hooks/useRecords'
import { ApiError } from '../lib/api'
import { todayLocalDate, yesterdayLocalDate } from '../lib/date'
import type { DateMode } from '../lib/recordForm'
import type { Feeling, RecordDetail, RecordUpdatePayload } from '../lib/records'

const DEFAULT_ERROR_MESSAGE = '고치지 못했어요. 잠시 후 다시 시도해 주세요.'

export function RecordEditPage() {
  const { id } = useParams()
  const recordId = Number(id)
  const { data: record, isLoading: recordLoading, isError } = useRecord(recordId)
  const { data: activeHobbies, isLoading: hobbiesLoading } = useHobbies(false)

  if (recordLoading || hobbiesLoading) {
    return <Loading />
  }

  if (isError || !record) {
    return <p className="py-10 text-center t-sub text-ink-2">기록을 찾을 수 없어요.</p>
  }

  return <RecordEditForm key={record.id} record={record} activeHobbies={activeHobbies ?? []} />
}

function RecordEditForm({ record, activeHobbies }: { record: RecordDetail; activeHobbies: Hobby[] }) {
  const navigate = useNavigate()
  // 웹은 상세가 목록 옆 패널이라, 저장·취소 뒤에는 패널이 닫힌 목록으로 돌아간다.
  const isDesktop = useIsDesktop()
  const updateRecord = useUpdateRecord()

  const [hobbyId, setHobbyId] = useState(record.hobbyId)
  const [hobbyPickerOpen, setHobbyPickerOpen] = useState(false)
  const [content, setContent] = useState(record.content)
  const [moreOpen, setMoreOpen] = useState(false)
  const [dateMode, setDateMode] = useState<DateMode>('custom')
  const [customDate, setCustomDate] = useState(record.recordDate)
  const [minutes, setMinutes] = useState<number | null>(record.minutes)
  // 옛 기록(notesSplit=false)의 difficulty는 예전 한 칸 메모다. 두 입력은 비워 두고 메모는 안내 박스로 보여 준다.
  const legacyMemo = !record.notesSplit && (record.difficulty ?? '').trim() !== '' ? (record.difficulty as string) : null
  const [legacyOpen, setLegacyOpen] = useState(legacyMemo != null)
  const [difficulty, setDifficulty] = useState(record.notesSplit ? (record.difficulty ?? '') : '')
  const [improvement, setImprovement] = useState(record.improvement ?? '')
  const [feeling, setFeeling] = useState<Feeling | null>(record.feeling)
  // 직접 추가한 감정: 기록에는 이름이 복사돼 있어서, 지금 목록에 같은 이름이 있으면 그 칩을 선택한 것으로 보여 준다.
  // undefined는 아직 건드리지 않았다는 뜻이라 저장할 때 바꾸지 않는다.
  const customFeelingsQuery = useCustomFeelings()
  const initialCustomFeelingId =
    record.feelingLabel != null ? (customFeelingsQuery.data?.find((item) => item.label === record.feelingLabel)?.id ?? null) : null
  const [customChoice, setCustomChoice] = useState<number | null | undefined>(undefined)
  const customFeelingId = customChoice === undefined ? initialCustomFeelingId : customChoice
  const [contentError, setContentError] = useState<string | null>(null)
  const [saveError, setSaveError] = useState<string | null>(null)

  const includesCurrentHobby = activeHobbies.some((hobby) => hobby.id === hobbyId)
  const pickerHobbies = includesCurrentHobby
    ? activeHobbies
    : [...activeHobbies, { id: record.hobbyId, name: '(보관됨)', goal: null, recordCount: 0, archived: true }]
  const today = todayLocalDate()
  const recordDate = dateMode === 'today' ? today : dateMode === 'yesterday' ? yesterdayLocalDate() : customDate

  const changes: RecordUpdatePayload = {}
  if (hobbyId !== record.hobbyId) changes.hobbyId = hobbyId
  if (recordDate !== record.recordDate) changes.recordDate = recordDate
  const trimmedContent = content.trim()
  if (trimmedContent !== record.content) changes.content = trimmedContent
  if (minutes !== record.minutes) changes.minutes = minutes
  const trimmedDifficulty = difficulty.trim() || null
  const trimmedImprovement = improvement.trim() || null
  if (record.notesSplit) {
    if (trimmedDifficulty !== (record.difficulty ?? null)) changes.difficulty = trimmedDifficulty
    if (trimmedImprovement !== (record.improvement ?? null)) changes.improvement = trimmedImprovement
  } else {
    // 옛 기록: 메모를 옮기거나 두 칸에 새로 쓴 경우에만 두 칸 모드로 바꾼다. 그대로 저장하면 옛 메모와 notes_split이 그대로 남는다.
    const moved = legacyMemo != null && !legacyOpen
    if (moved || trimmedDifficulty != null || trimmedImprovement != null) {
      changes.difficulty = trimmedDifficulty
      changes.improvement = trimmedImprovement
    }
  }
  if (feeling !== record.feeling) changes.feeling = feeling
  if (customChoice !== undefined && customChoice !== initialCustomFeelingId) changes.customFeelingId = customChoice
  const hasChanges = Object.keys(changes).length > 0

  async function handleSave() {
    if (!content.trim()) {
      setContentError('한 일을 입력해 주세요')
      return
    }
    setContentError(null)
    setSaveError(null)
    try {
      await updateRecord.mutateAsync({ id: record.id, payload: changes })
      navigate(isDesktop ? '/records' : `/records/${record.id}`, { replace: true })
    } catch (error) {
      setSaveError(error instanceof ApiError ? error.message : DEFAULT_ERROR_MESSAGE)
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
    setCustomChoice(id)
    if (id != null) setFeeling(null)
  }

  function toggleFeeling(value: Feeling) {
    if (customFeelingId != null) setCustomChoice(null)
    setFeeling((prev) => (prev === value ? null : value))
  }

  const main = (
    <>
      <RecordFormFields
        activeHobbies={pickerHobbies}
        hobbyId={hobbyId}
        hobbyPickerOpen={hobbyPickerOpen}
        onToggleHobbyPicker={() => setHobbyPickerOpen((open) => !open)}
        onHobbyChange={(nextId) => {
          setHobbyId(nextId)
          setHobbyPickerOpen(false)
        }}
        content={content}
        onContentChange={(value) => {
          setContent(value)
          if (contentError) setContentError(null)
        }}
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
        onDifficultyChange={setDifficulty}
        improvement={improvement}
        onImprovementChange={setImprovement}
        legacyNote={
          legacyMemo != null && legacyOpen
            ? {
                text: legacyMemo,
                onMoveToDifficulty: () => {
                  setDifficulty((prev) => (prev.trim() ? `${prev.trim()} ${legacyMemo}` : legacyMemo))
                  setLegacyOpen(false)
                },
                onMoveToImprovement: () => {
                  setImprovement((prev) => (prev.trim() ? `${prev.trim()} ${legacyMemo}` : legacyMemo))
                  setLegacyOpen(false)
                },
              }
            : null
        }
        feeling={feeling}
        onToggleFeeling={toggleFeeling}
        customFeelingId={customFeelingId}
        onSelectCustomFeeling={selectCustomFeeling}
        submitting={updateRecord.isPending}
      />

      {contentError ? <Note variant="sand">{contentError}</Note> : null}
      {saveError ? <Note variant="sand">{saveError}</Note> : null}

      <div className="flex gap-3 lg:flex-row-reverse">
        <Button
          type="button"
          disabled={!hasChanges || updateRecord.isPending}
          onClick={handleSave}
          className="flex-1 lg:flex-none"
        >
          저장
        </Button>
        <Button
          type="button"
          variant="secondary"
          onClick={() => navigate(isDesktop ? '/records' : `/records/${record.id}`)}
          className="flex-1 lg:flex-none"
        >
          취소
        </Button>
      </div>
    </>
  )

  const side = (
    <div className="hidden lg:flex lg:flex-col lg:gap-5">
      <TopicChips />
      <RecentRecordsCard limit={3} showAllLink={false} />
    </div>
  )

  return (
    <div className="flex flex-col gap-4 lg:min-h-0 lg:flex-1">
      <PageHeader title="기록 수정" />
      <Split main={main} side={side} className="lg:min-h-0 lg:flex-1" />
    </div>
  )
}
