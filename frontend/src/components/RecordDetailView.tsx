import { useState } from 'react'
import { Link, useNavigate } from 'react-router-dom'
import { AiLabel } from './AiLabel'
import { AiProgressCard } from './AiProgress'
import { Button } from './Button'
import { ChangeLabel, ChangeTexts } from './ChangeTexts'
import { EvidenceChip } from './EvidenceChip'
import { RecordTagsSection } from './RecordTagsSection'
import { Loading } from './Loading'
import { NextActionStatus } from './NextActionStatus'
import { RoadmapSuggestionCard } from './RoadmapSuggestionCard'
import { Note } from './Note'
import { Tag } from './Tag'
import {
  ChevronLeftIcon,
  ChevronRightIcon,
  PencilIcon,
  RefreshIcon,
  TrashIcon,
} from './icons'
import { useCurrentUser } from '../hooks/useCurrentUser'
import { useHobbies } from '../hooks/useHobbies'
import { useDeleteRecord, useReanalyzeRecord, useRecord } from '../hooks/useRecords'
import { ApiError } from '../lib/api'
import { formatMonthDay } from '../lib/date'
import { FEELINGS } from '../lib/recordForm'
import { AI_LIMIT_NOTICE, AI_PROVIDER_DOWN_NOTICE, type RecordAnalysis, type RecordDetail } from '../lib/records'


type RecordDetailViewProps = {
  recordId: number
  /** page: 상세 화면(웹은 본문 | AI 정리 2열). panel: 기록 목록 옆 패널(한 열, 빵부스러기 없음). */
  variant?: 'page' | 'panel'
  /** 패널에서 삭제가 끝났을 때(패널을 닫고 목록을 갱신하는 일). 없으면 기록 목록 화면으로 이동한다. */
  onDeleted?: () => void
  /** 패널에서 이전·다음 기록을 눌렀을 때. 없으면 상세 주소로 이동하는 링크가 된다. */
  onOpenRecord?: (id: number) => void
}

/**
 * 기록 상세의 본문(내용·AI 달라진 점·태그·다음에 해 볼 일·수정·삭제). 상세 페이지와 기록 목록의 우측 패널이 같이 쓴다.
 */
export function RecordDetailView({ recordId, variant = 'page', onDeleted, onOpenRecord }: RecordDetailViewProps) {
  const panel = variant === 'panel'
  const navigate = useNavigate()
  const { data: record, isLoading, isError, error } = useRecord(recordId)
  const { data: hobbies } = useHobbies(true)
  const { data: currentUser } = useCurrentUser()
  const deleteRecord = useDeleteRecord()
  const [confirmingDelete, setConfirmingDelete] = useState(false)

  if (isLoading) {
    return <Loading />
  }

  if (isError || !record) {
    const notFound = error instanceof ApiError && error.status === 404
    return (
      <div className="flex flex-col items-center gap-4 py-16 text-center">
        <p className="text-ink-2">
          {notFound ? '기록을 찾을 수 없어요. 지워졌거나 다른 계정의 기록이에요.' : '잠시 후 다시 시도해 주세요.'}
        </p>
        <Link to="/records" className="t-sub font-medium text-base-ink no-underline rounded-full px-2 -mx-2 hover:bg-[color-mix(in_srgb,var(--color-base)_10%,transparent)] focus-visible:bg-[color-mix(in_srgb,var(--color-base)_10%,transparent)]">
          지난 기록으로 가기
        </Link>
      </div>
    )
  }

  const hobbyName = hobbies?.find((hobby) => hobby.id === record.hobbyId)?.name ?? ''
  const feelingLabel = FEELINGS.find((item) => item.value === record.feeling)?.label ?? record.feelingLabel ?? undefined

  async function handleDelete() {
    await deleteRecord.mutateAsync(recordId)
    if (onDeleted) onDeleted()
    else navigate('/records', { replace: true })
  }

  const aiEnabled = currentUser?.aiEnabled ?? true
  const analysisSection = <AnalysisSection record={record} aiEnabled={aiEnabled} />
  // 웹 상세(2열)에서는 태그를 왼쪽 열로 옮기고 오른쪽 AI 열에서는 뺀다. 이어서 볼 기록은 접어 둔다.
  const sideAnalysis = <AnalysisSection record={record} aiEnabled={aiEnabled} hideTags collapseRelated />

  // 본문(메타·내용·감정·막힌 점·수정/삭제). tags는 태그 영역을 어디에 둘지(2열이면 이 안, 아니면 AI 정리 안) 정한다.
  const body = (tags: React.ReactNode) => (
    <div className="flex flex-col gap-3">
      <span className="t-sub font-medium text-ink-2">
        {formatMonthDay(record.recordDate)} · {hobbyName}
        {record.minutes != null ? ` · ${record.minutes}분` : ''}
      </span>
      <p className="font-serif t-section leading-[1.7] whitespace-pre-wrap">{record.content}</p>

      {feelingLabel ? (
        <div className="flex flex-wrap gap-2">
          <Tag variant="feel">{feelingLabel}</Tag>
        </div>
      ) : null}

      {record.notesSplit ? (
        <>
          {record.difficulty ? <NoteLine label="막힌 점" variant="hard" text={record.difficulty} /> : null}
          {record.improvement ? <NoteLine label="나아진 점" variant="topic" text={record.improvement} /> : null}
        </>
      ) : record.difficulty ? (
        <NoteLine label="메모" variant="feel" text={record.difficulty} />
      ) : null}

      {tags}

      <div className="flex gap-2 pt-1">
        <Button type="button" variant="secondary" size="sm" onClick={() => navigate(`/records/${record.id}/edit`)}>
          <PencilIcon width={16} height={16} />
          수정
        </Button>
        <Button type="button" variant="secondary" size="sm" onClick={() => setConfirmingDelete(true)}>
          <TrashIcon width={16} height={16} />
          삭제
        </Button>
      </div>
    </div>
  )

  const deleteConfirm = confirmingDelete ? (
    <Note variant="sand">
      <div className="flex flex-col gap-3">
        <p>이 기록을 지울까요? 지우면 되돌릴 수 없어요.</p>
        <div className="flex gap-2">
          <Button type="button" variant="secondary" size="sm" onClick={() => setConfirmingDelete(false)}>
            취소
          </Button>
          <Button type="button" size="sm" disabled={deleteRecord.isPending} onClick={handleDelete}>
            삭제하기
          </Button>
        </div>
      </div>
    </Note>
  ) : null

  const neighbors =
    record.previousRecord || record.nextRecord ? (
      <div className="flex items-center justify-between border-t border-line pt-3 t-sub font-medium">
        {record.previousRecord ? (
          <NeighborLink id={record.previousRecord.id} onOpenRecord={onOpenRecord}>
            <ChevronLeftIcon width={16} height={16} />
            이전 기록 · {formatMonthDay(record.previousRecord.recordDate)}
          </NeighborLink>
        ) : (
          <span />
        )}
        {record.nextRecord ? (
          <NeighborLink id={record.nextRecord.id} onOpenRecord={onOpenRecord}>
            다음 기록 · {formatMonthDay(record.nextRecord.recordDate)}
            <ChevronRightIcon width={16} height={16} />
          </NeighborLink>
        ) : (
          <span />
        )}
      </div>
    ) : null

  const main = (
    <>
      <nav className="t-sub text-ink-2">
        <Link to="/records" className="text-ink-2 no-underline">
          지난 기록
        </Link>{' '}
        › {formatMonthDay(record.recordDate)} 기록
      </nav>
      {body(
        <div className="hidden lg:block">
          <RecordTagsSection record={record} />
        </div>,
      )}
      {deleteConfirm}
      <hr className="border-line lg:hidden" />
      <div className="lg:hidden">{analysisSection}</div>
      {neighbors}
    </>
  )

  const side = <div className="hidden lg:flex lg:flex-col lg:gap-4">{sideAnalysis}</div>

  if (panel) {
    // 패널 컨테이너 폭이 640px 이상이면 2열(왼쪽: 본문·태그·수정/삭제, 오른쪽: AI 정리 — 비교 기록은 맨 아래 접힘), 미만이면 한 열.
    return (
      <div className="@container">
        <div className="flex flex-col gap-4 @min-[640px]:grid @min-[640px]:grid-cols-2 @min-[640px]:gap-x-5 @min-[640px]:gap-y-3">
          <div className="flex min-w-0 flex-col gap-3">
            {body(
              <div className="hidden @min-[640px]:block">
                <RecordTagsSection record={record} />
              </div>,
            )}
            {deleteConfirm}
          </div>
          <div className="min-w-0">
            <div className="flex flex-col gap-3 @min-[640px]:hidden">
              <hr className="border-line" />
              {analysisSection}
            </div>
            <div className="hidden flex-col gap-3 @min-[640px]:flex">{sideAnalysis}</div>
          </div>
          <div className="@min-[640px]:col-span-2">{neighbors}</div>
        </div>
      </div>
    )
  }

  return (
    <div className="flex flex-col gap-4 lg:min-h-0 lg:flex-1">
      {/* 웹: 왼쪽 55%(본문·메타·태그·수정/삭제) | 오른쪽 45%(AI 달라진 점·다음에 해 볼 일·비교). 각 열은 넘칠 때만 안에서 스크롤한다. */}
      <div className="flex flex-col gap-5 lg:grid lg:min-h-0 lg:flex-1 lg:grid-cols-[55fr_45fr] lg:gap-8">
        <div className="flex min-w-0 flex-col gap-4 lg:h-full lg:min-h-0 lg:overflow-y-auto lg:overflow-x-hidden lg:overscroll-contain scrollbar-thin-fade">{main}</div>
        <div className="min-w-0 lg:h-full lg:min-h-0 lg:overflow-y-auto lg:overflow-x-hidden lg:overscroll-contain scrollbar-thin-fade">{side}</div>
      </div>
    </div>
  )
}

/** 막힌 점·나아진 점·옛 메모 한 줄: 작은 색 라벨 + 내용. 라벨 색(호박·초록)만으로 구분하지 않고 글자도 함께 쓴다. */
function NoteLine({ label, variant, text }: { label: string; variant: 'hard' | 'topic' | 'feel'; text: string }) {
  return (
    <p className="flex items-baseline gap-2 t-sub leading-[1.6] text-ink-2">
      <span className="flex-none">
        <Tag variant={variant}>{label}</Tag>
      </span>
      <span className="min-w-0 whitespace-pre-wrap break-words">{text}</span>
    </p>
  );
}

function NeighborLink({ id, onOpenRecord, children }: { id: number; onOpenRecord?: (id: number) => void; children: React.ReactNode }) {
  const className = 'inline-flex min-h-11 items-center gap-1 bg-transparent p-0 text-ink no-underline'
  return onOpenRecord ? (
    <button type="button" onClick={() => onOpenRecord(id)} className={className}>
      {children}
    </button>
  ) : (
    <Link to={`/records/${id}`} className={className}>
      {children}
    </Link>
  )
}

/**
 * "아쉬워요" 안내 링크를 따로 두지 않는다. 같은 페이지 아래에 태그 맞아요/달라요·태그 고치기
 * 영역이 이미 보이므로, 저장 직후 화면과 달리 여기서 또 안내 링크를 만들면 중복이 된다.
 */
function ChangeBlock({ analysis, compact }: { analysis: RecordAnalysis; compact: boolean }) {
  const change = analysis.change
  if (!change) return null

  return (
    <div className={['flex flex-col rounded-2xl border border-[color-mix(in_srgb,var(--color-base)_28%,white)] bg-[color-mix(in_srgb,var(--color-base)_9%,white)]', compact ? 'gap-2 p-4' : 'gap-3.5 p-6'].join(' ')}>
      <ChangeLabel change={change} />
      <ChangeTexts change={change} />
      <div>
        <EvidenceChip record={change.evidence} />
      </div>
    </div>
  )
}

/**
 * AI 정리가 없는 기록(꺼짐·건너뜀·실패·아직 안 함)도 태그는 직접 달 수 있어야 해서, 정리 결과 카드 아래에
 * 태그 영역을 따로 붙인다. 정리가 끝난 기록은 AnalysisBody 안의 태그 영역을 쓴다.
 */
function AnalysisSection({ record, aiEnabled, hideTags = false, collapseRelated = false }: { record: RecordDetail; aiEnabled: boolean; hideTags?: boolean; collapseRelated?: boolean }) {
  const body = <AnalysisBody record={record} aiEnabled={aiEnabled} hideTags={hideTags} collapseRelated={collapseRelated} />
  if (hideTags || record.aiStatus === 'PENDING' || (record.aiStatus === 'DONE' && record.analysis)) return body
  return (
    <div className="flex flex-col gap-3">
      {body}
      <RecordTagsSection record={record} />
    </div>
  )
}

function AnalysisBody({ record, aiEnabled, hideTags, collapseRelated }: { record: RecordDetail; aiEnabled: boolean; hideTags: boolean; collapseRelated: boolean }) {
  const reanalyze = useReanalyzeRecord()
  // 실패·미완료 분석은 자동으로 다시 하지 않는다. 누를 때만 AI를 부르고, 하루 한도가 있다는 것만 작게 알린다.
  const retry = aiEnabled ? (
    <div className="flex flex-col gap-0.5">
      <button
        type="button"
        disabled={reanalyze.isPending}
        onClick={() => reanalyze.mutate(record.id)}
        className="inline-flex min-h-11 w-fit items-center gap-1.5 t-sub font-medium text-base-ink no-underline rounded-full px-2 -mx-2 hover:bg-[color-mix(in_srgb,var(--color-base)_10%,transparent)] focus-visible:bg-[color-mix(in_srgb,var(--color-base)_10%,transparent)] disabled:opacity-40"
      >
        <RefreshIcon width={16} height={16} />
        AI 정리 다시 하기
      </button>
      <p className="t-cap text-ink-3">AI 정리는 하루에 쓸 수 있는 횟수가 정해져 있어요.</p>
      {reanalyze.isError ? (
        <p className="t-cap text-ink-2">{reanalyze.error instanceof ApiError ? reanalyze.error.message : '잠시 후 다시 시도해 주세요'}</p>
      ) : null}
    </div>
  ) : null


  if (record.aiStatus === 'PENDING') {
    return <AiProgressCard message="AI가 기록을 살펴보고 있어요" lines={3} />
  }

  if (record.aiStatus === 'FAILED' && record.aiFailReason === 'LIMIT') {
    return <Note variant="calm">{AI_LIMIT_NOTICE}</Note>
  }

  if (record.aiStatus === 'FAILED' && record.aiFailReason === 'PROVIDER_DOWN') {
    return (
      <div className="flex flex-col gap-2">
        <Note variant="calm">{AI_PROVIDER_DOWN_NOTICE}</Note>
        {retry}
      </div>
    )
  }

  if (record.aiStatus === 'FAILED') {
    return (
      <div className="flex flex-col gap-3">
        <Note variant="sand">지금은 AI 정리를 할 수 없었어요. 기록은 그대로 남아 있어요.</Note>
        {aiEnabled ? (
          retry
        ) : (
          <Link to="/settings/ai" className="inline-flex min-h-11 w-fit items-center t-sub font-medium text-base-ink no-underline rounded-full px-2 -mx-2 hover:bg-[color-mix(in_srgb,var(--color-base)_10%,transparent)] focus-visible:bg-[color-mix(in_srgb,var(--color-base)_10%,transparent)]">
            설정에서 AI 정리 켜기
          </Link>
        )}
      </div>
    )
  }

  if (record.aiStatus === 'SKIPPED') {
    return (
      <Note variant="calm">
        <span>
          AI 정리가 꺼져 있어요.{' '}
          <Link to="/settings/ai" className="font-medium text-base-ink no-underline rounded-full px-2 -mx-2 hover:bg-[color-mix(in_srgb,var(--color-base)_10%,transparent)] focus-visible:bg-[color-mix(in_srgb,var(--color-base)_10%,transparent)]">
            설정에서 켤 수 있어요
          </Link>
        </span>
      </Note>
    )
  }

  if (record.aiStatus === 'NONE' || !record.analysis) {
    return (
      <div className="flex flex-col gap-2">
        <Note variant="calm">이 기록은 아직 정리되지 않았어요.</Note>
        {retry}
      </div>
    )
  }

  const analysis = record.analysis

  return (
    <div className="flex flex-col gap-3">
      {analysis.title && !collapseRelated ? <h2 className="text-card-title">{analysis.title}</h2> : null}
      <ChangeBlock analysis={analysis} compact={collapseRelated} />
      <RoadmapSuggestionCard record={record} />
      {analysis.nextAction ? <NextActionStatus record={record} action={analysis.nextAction} compact={collapseRelated} /> : null}

      {collapseRelated ? null : <AiLabel>AI 정리</AiLabel>}

      {hideTags ? null : <RecordTagsSection record={record} />}

      {analysis.relatedRecords.length > 0 ? (
        collapseRelated ? (
          <details className="group rounded-xl border border-line bg-white px-3">
            <summary className="flex min-h-11 cursor-pointer items-center justify-between gap-2 t-sub font-medium text-ink">
              이어서 볼 기록 {analysis.relatedRecords.length}개
              <span aria-hidden="true" className="text-ink-2 group-open:rotate-180">▾</span>
            </summary>
            <div className="flex flex-col gap-2 pb-3">
              {analysis.relatedRecords.map((related) => (
                <EvidenceChip key={related.id} record={related} block />
              ))}
            </div>
          </details>
        ) : (
          <div className="flex flex-col gap-2 pt-2">
            <h2 className="text-card-title">이어서 볼 기록</h2>
            <div className="flex flex-col gap-2">
              {analysis.relatedRecords.map((related) => (
                <EvidenceChip key={related.id} record={related} block />
              ))}
            </div>
          </div>
        )
      ) : null}
    </div>
  )
}
