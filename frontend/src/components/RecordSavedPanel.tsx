import { useEffect, useRef, useState } from 'react'
import { useQuery } from '@tanstack/react-query'
import { Button } from './Button'
import { Note } from './Note'
import { AiLabel } from './AiLabel'
import { AiProgressCard } from './AiProgress'
import { ChangeFeedbackRow } from './ChangeFeedbackRow'
import { ChangeLabel, ChangeTexts } from './ChangeTexts'
import { NextActionCard } from './NextActionCard'
import { Split } from './PageLayout'
import { RecentWeekStrip } from './RecentWeekStrip'
import { RoadmapSuggestionCard } from './RoadmapSuggestionCard'
import { RecordPairCards } from './RecordPairCards'
import { CheckIcon } from './icons'
import { formatMonthDay } from '../lib/date'
import { AI_LIMIT_NOTICE, AI_PROVIDER_DOWN_NOTICE, fetchRecord, type RecordAnalysis, type RecordDetail } from '../lib/records'

const COMPARISON_CONTENT_MAX = 120

const POLL_TIMEOUT_MS = 30_000

export function RecordSavedPanel({
  record,
  hobbyName,
  isFirstRecord,
  onHome,
  onViewDetail,
  onEdit,
  onWriteAgain,
}: {
  record: RecordDetail
  hobbyName: string
  isFirstRecord: boolean
  onHome: () => void
  onViewDetail: () => void
  onEdit: () => void
  /** 모바일 전용: 방금 저장한 분야를 고른 채 기록 작성 화면을 연다. */
  onWriteAgain: () => void
}) {
  const deadlineRef = useRef<number | null>(null)
  if (deadlineRef.current === null) {
    deadlineRef.current = Date.now() + POLL_TIMEOUT_MS
  }
  const [timedOut, setTimedOut] = useState(false)

  // 같은 분야의 직전 기록이 있으면 AI를 기다리지 않고 바로 비교 카드를 보여준다(디자인에 없는 추가).
  // ['records', id]는 useRecord가 쓰는 키와 같아서, 나중에 그 기록 상세로 들어가면 캐시를 그대로 쓴다.
  // T2 3번(c): previousRecord.id를 한 번이라도 확인하면 이 화면에 머무는 동안 고정한다(ref). 캐시가
  // 나중에 어떤 이유로든 previousRecord를 잃어도(병합 누락 등) "첫 기록이에요"로 되돌아가지 않는다.
  const confirmedPreviousIdRef = useRef<number | null>(null)
  if (confirmedPreviousIdRef.current == null && record.previousRecord?.id != null) {
    confirmedPreviousIdRef.current = record.previousRecord.id
  }
  const previousId = confirmedPreviousIdRef.current ?? record.previousRecord?.id ?? null
  const previousQuery = useQuery({
    queryKey: ['records', previousId],
    queryFn: () => fetchRecord(previousId!),
    enabled: previousId != null,
  })

  // record는 부모(RecordSavedPage)의 useRecord(id)가 폴링하며 계속 갱신해 주는 값을 그대로 받는다.
  // 여기서 따로 같은 키로 또 폴링을 돌리면(과거에 그랬다) 두 폴러가 서로 다른 타임아웃을 들고
  // 따로 움직여 분석이 실제로 끝났는데도 이 화면만 멈춰 보이는 문제가 생길 수 있어 없앴다.
  useEffect(() => {
    if (record.aiStatus !== 'PENDING') return
    const remaining = deadlineRef.current! - Date.now()
    if (remaining <= 0) {
      setTimedOut(true)
      return
    }
    const timer = setTimeout(() => setTimedOut(true), remaining)
    return () => clearTimeout(timer)
  }, [record.aiStatus])

  const header = (
    <div className="flex flex-wrap items-center gap-2.5">
      <span className="flex h-8 w-8 flex-none items-center justify-center rounded-full bg-[color-mix(in_srgb,var(--color-base)_12%,white)] text-base-ink">
        <CheckIcon width={18} height={18} />
      </span>
      <h1 className="ui-page-title">기록을 저장했어요</h1>
      <span className="text-caption-min text-ink-2">
        {formatMonthDay(record.recordDate)} · {hobbyName}
      </span>
    </div>
  )

  // 웹: 오른쪽 끝에 [고치기][기록 상세 보기][홈으로(주 버튼)] 순서로 둔다. 모바일: 주 버튼은 "한 번 더 기록하기"이고
  // 나머지는 그 아래에 [홈으로][기록 상세 보기][고치기] 순서다(웹의 헤더 [기록하기]에 해당하는 길을 모바일에 만든다).
  const actionButtons = (
    <>
      <div className="hidden lg:flex lg:flex-row lg:justify-end lg:gap-2">
        <Button type="button" variant="secondary" onClick={onEdit}>
          고치기
        </Button>
        <Button type="button" variant="secondary" onClick={onViewDetail}>
          기록 상세 보기
        </Button>
        <Button type="button" onClick={onHome}>
          홈으로
        </Button>
      </div>
      <div className="flex flex-col gap-2 pb-4 lg:hidden">
        <Button type="button" block onClick={onWriteAgain}>
          한 번 더 기록하기
        </Button>
        <Button type="button" variant="secondary" block onClick={onHome}>
          홈으로
        </Button>
        <Button type="button" variant="secondary" block onClick={onViewDetail}>
          기록 상세 보기
        </Button>
        <Button type="button" variant="secondary" block onClick={onEdit}>
          고치기
        </Button>
      </div>
    </>
  )

  const change = record.aiStatus === 'DONE' ? (record.analysis?.change ?? null) : null

  // 오프라인 저장 화면이 아니라 서버에 저장된 기록의 화면이라, AI가 만든 제안이 있을 때만 보인다(없으면 카드 없음).
  const savedNextAction = record.aiStatus === 'DONE' ? (record.analysis?.nextAction ?? null) : null
  // 이미 해 봤거나 보류한 제안은 다시 내밀지 않는다(상태가 비어 있을 때만 보인다).
  const nextAction = savedNextAction && savedNextAction.state == null ? savedNextAction : null
  const nextActionBlock = nextAction ? <NextActionCard action={nextAction} /> : null
  // AI가 정리하는 동안(시간 초과 전까지)은 "달라진 점"·"다음에 해 볼 일" 자리에 눈에 띄는 진행 카드를 보여 준다.
  // 실패·꺼짐·시간 초과는 지금처럼 조용히 사라진다.
  const aiWorking = record.aiStatus === 'PENDING' && !timedOut
  // 하루 한도로 건너뛴 경우만 안내한다(실패·꺼짐·시간 초과는 지금처럼 조용히 사라진다).
  const limitBlock =
    record.aiStatus === 'FAILED' && record.aiFailReason === 'LIMIT' ? (
      <Note variant="calm">{AI_LIMIT_NOTICE}</Note>
    ) : record.aiStatus === 'FAILED' && record.aiFailReason === 'PROVIDER_DOWN' ? (
      <Note variant="calm">{AI_PROVIDER_DOWN_NOTICE}</Note>
    ) : null
  const progressBlock = aiWorking ? <AiProgressCard message="AI가 기록을 살펴보고 있어요" lines={3} /> : null
  const nextActionInMain = nextActionBlock ? <div className="lg:hidden">{nextActionBlock}</div> : null
  // 웹: 오른쪽 열이 최근 7일만 있어 비어 보여서 카드를 여기로 옮긴다. 간격은 왼쪽 열(gap-5)과 같게 둔다.
  const side = (
    <div className="hidden lg:flex lg:flex-col lg:gap-5">
      <RecentWeekStrip />
      {nextActionBlock}
      {aiWorking ? (
        <div aria-hidden="true" className="h-32 animate-pulse rounded-2xl bg-surface motion-reduce:animate-none" />
      ) : null}
    </div>
  )

  // 비교 카드가 이미 같은 근거 기록을 보여주므로, 여기서는 AI 문장과 피드백만 두고 근거 칩은 만들지 않는다.
  // 없으면 아예 그리지 않는다(접힌 칸도 부모의 gap 때문에 빈 간격이 남는다). 정리 중엔 진행 카드가 이 자리를 쓴다.
  const changeSentenceBlock = change ? (
    <div className="flex flex-col gap-3.5 rounded-2xl border border-[color-mix(in_srgb,var(--color-base)_28%,white)] bg-[color-mix(in_srgb,var(--color-base)_9%,white)] p-7">
      <ChangeLabel change={change} />
      <ChangeTexts change={change} large />
      <ChangeFeedbackRow record={record} analysis={record.analysis as RecordAnalysis} />
    </div>
  ) : null

  // 같은 분야의 직전 기록이 있으면: AI를 기다리지 않고 비교 카드를 바로 보여주고, AI는 도착하면 위에
  // 한 줄로 얹는다. 실패·시간 초과·꺼짐·달라진 점 없음은 비교 카드가 이미 있으니 조용히 사라진다
  // (화면이 완전히 비어 보이는 "실패" 모양은 비교 카드가 없을 때만 쓴다).
  if (previousId != null) {
    // change가 있으면 비교 카드의 왼쪽을 그 근거 기록으로 바꾸고 라벨도 "지난번" 대신 날짜로 바꾼다
    // (AI 문장 쪽에 이미 같은 근거 칩이 있어 아래 비교 카드와 중복으로 보이지 않게).
    // 근거가 이 기록 자신이면(비교할 이전 기록이 없던 경우) 왼쪽 카드는 직전 기록으로 둔다.
    const leftSource = change && change.evidence.id !== record.id ? change.evidence : previousQuery.data
    const left = leftSource
      ? {
          id: leftSource.id,
          label: change && change.evidence.id !== record.id ? formatMonthDay(leftSource.recordDate) : `지난번 · ${formatMonthDay(leftSource.recordDate)}`,
          content: leftSource.content,
          maxLength: COMPARISON_CONTENT_MAX,
        }
      : null

    const main = (
      <>
        {header}

        {progressBlock ?? changeSentenceBlock ?? limitBlock}

        <RoadmapSuggestionCard record={record} />

        {nextActionInMain}

        {!previousQuery.isLoading || change ? (
          <RecordPairCards
            left={left}
            right={{
              label: `오늘 · ${formatMonthDay(record.recordDate)}`,
              content: record.content,
              maxLength: COMPARISON_CONTENT_MAX,
            }}
          />
        ) : null}

        {actionButtons}

        {/* 모바일(폭 1024 미만)에도 최근 7일을 보여준다(T1-2) — 안내 카드 아래, 버튼 줄 아래. */}
        <div className="lg:hidden">
          <RecentWeekStrip />
        </div>
      </>
    )

    return (
      <div className="flex flex-col gap-6 lg:min-h-0 lg:flex-1">
        <Split
          main={main}
          side={side}
          className="lg:min-h-0 lg:flex-1"
        />
      </div>
    )
  }

  // 같은 분야에 이전 기록이 없으면(previousId == null) 첫 기록 안내를 저장 즉시 보여 주되, 분석이 진행 중이면
  // 진행 카드가, 끝나면 결과 카드가 그 위에 붙는다(과거엔 이 경로에서 진행 카드가 빠져 있었다).
  // 실패·꺼짐·시간 초과는 조용히 사라진다(isFirstRecord는 분기에 안 쓴다).
  void isFirstRecord
  const main = (
    <>
      {header}

      {/* 분석이 진행 중이면 첫 기록이어도 진행 카드를, 끝나면 결과 카드를 먼저 보이고 첫 기록 안내는 그 아래에 둔다. */}
      {progressBlock ?? changeSentenceBlock ?? limitBlock}

      <RoadmapSuggestionCard record={record} />

      <div className="flex flex-col gap-3.5 rounded-2xl border border-[color-mix(in_srgb,var(--color-base)_28%,white)] bg-[color-mix(in_srgb,var(--color-base)_9%,white)] p-7">
        <AiLabel>첫 기록이에요</AiLabel>
        <p className="t-key">
          오늘 쓴 기록이 첫 기록이에요.
          <br />
          다음 기록에서 이어서 볼게요.
        </p>
      </div>

      {nextActionInMain}

      {actionButtons}

      {/* 모바일(폭 1024 미만)에도 최근 7일을 보여준다(T1-2) — 안내 카드 아래, 버튼 줄 아래. */}
      <div className="lg:hidden">
        <RecentWeekStrip />
      </div>
    </>
  )

  return (
    <div className="flex flex-col gap-6 lg:min-h-0 lg:flex-1">
      <Split
        main={main}
        side={side}
        className="lg:min-h-0 lg:flex-1"
      />
    </div>
  )
}
