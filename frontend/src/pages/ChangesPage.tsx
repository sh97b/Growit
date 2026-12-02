import { useState, type ReactNode } from 'react'
import { Link } from 'react-router-dom'
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { AiLabel } from '../components/AiLabel'
import { Spinner } from '../components/AiProgress'
import { InfoTip } from '../components/InfoTip'
import { CompareInsightZones, CompareInsights } from '../components/CompareInsights'
import { Button } from '../components/Button'
import { ConditionChips, ConditionFilter } from '../components/ConditionFilter'
import { Dialog } from '../components/Dialog'
import { FeedbackRow } from '../components/FeedbackRow'
import { Loading } from '../components/Loading'
import { Note } from '../components/Note'
import { ReviewHeaderRow } from '../components/ReviewHeaderRow'
import { ReviewToolbar } from '../components/ReviewToolbar'
import { RecordPairCards } from '../components/RecordPairCards'
import { Tag } from '../components/Tag'
import { useCurrentUser } from '../hooks/useCurrentUser'
import { useHobbies } from '../hooks/useHobbies'
import { useIsDesktop } from '../hooks/useIsDesktop'
import { ApiError } from '../lib/api'
import {
  fetchAiUsage,
  fetchCompare,
  fetchCompareBasis,
  submitAiResultFeedback,
  type CompareResult,
  isStructuredCompare,
  type CompareTo,
} from '../lib/ai'
import { formatDurationMinutes, formatMonthDay } from '../lib/date'
import { fetchRecords } from '../lib/records'

const PERIODS: { value: CompareTo; label: string }[] = [
  { value: '1W', label: '1주 전' },
  { value: '2W', label: '2주 전' },
  { value: '1M', label: '한 달 전' },
  { value: '3M', label: '3개월 전' },
]

export function ChangesPage() {
  const { data: currentUser, isLoading: userLoading } = useCurrentUser()
  const { data: activeHobbies, isLoading: hobbiesLoading } = useHobbies(false)
  const [hobbyId, setHobbyId] = useState<number | null>(null)
  // O1(B.1): 기본 기간은 1주 전("변화 보기" 버튼 없이 페이지 진입과 동시에 바로 비교를 불러온다).
  const [compareTo, setCompareTo] = useState<CompareTo>('1W')
  const [feedbackError, setFeedbackError] = useState<string | null>(null)
  // 웹: 긴 내용(변화 해석 전체·주 요약·지표 해석)은 인라인으로 펼치지 않고 Dialog로 보여 준다.
  const [dialog, setDialog] = useState<null | 'interpretation'>(null)
  // 주별 흐름은 기본 화면에서 빼고, 웹은 떠 있는 작은 패널(열림·위치를 기억), 모바일은 아래에서 올라오는 시트로 보여 준다.
  // 웹의 떠 있는 패널은 한 번에 하나만 연다(주 요약·지표 해석·주별 흐름).
  const isDesktop = useIsDesktop()
  const queryClient = useQueryClient()

  // 기본 분야 = 가장 최근에 기록을 쓴 분야(지시문 B.1). 사용자가 직접 고르면 그 선택을 우선한다.
  const recentRecordQuery = useQuery({ queryKey: ['records', 'recent'], queryFn: () => fetchRecords({ size: 1 }) })
  const recentHobbyId = recentRecordQuery.data?.items[0]?.hobbyId ?? null
  const hobby =
    activeHobbies?.find((h) => h.id === hobbyId) ??
    activeHobbies?.find((h) => h.id === recentHobbyId) ??
    activeHobbies?.[0] ??
    null
  const effectiveHobbyId = hobby?.id ?? null

  const compareKey = ['ai', 'compare', effectiveHobbyId, compareTo]
  const compareQuery = useQuery({
    queryKey: compareKey,
    queryFn: () => fetchCompare({ hobbyId: effectiveHobbyId!, compareTo }),
    enabled: effectiveHobbyId != null,
    retry: false,
  })
  const result = compareQuery.data ?? null

  // 이전·최근 카드와 숫자 칩은 AI와 무관한 기본 데이터라 해석(AI)보다 먼저, 따로 불러 즉시 그린다.
  const basisQuery = useQuery({
    queryKey: ['compare', 'basis', effectiveHobbyId, compareTo],
    queryFn: () => fetchCompareBasis({ hobbyId: effectiveHobbyId!, compareTo }),
    enabled: effectiveHobbyId != null,
    retry: false,
  })
  const basis = basisQuery.data && !basisQuery.data.locked ? basisQuery.data : null

  const feedbackMutation = useMutation({
    mutationFn: ({ id, value }: { id: number; value: 'HELPFUL' | 'NOT_HELPFUL' }) =>
      submitAiResultFeedback<CompareResult>(id, value),
  })

  const usageQuery = useQuery({ queryKey: ['ai', 'usage'], queryFn: fetchAiUsage })

  if (userLoading || hobbiesLoading) {
    return <Loading />
  }

  if (!currentUser?.aiEnabled) {
    return (
      <div className="flex flex-col gap-4">
        <ReviewHeaderRow title="나의 변화" />
        <Note variant="calm">
          <span>
            AI 정리가 꺼져 있어요. 켜면 기록을 비교해 달라진 점을 보여드려요.{' '}
            <Link to="/settings/ai" className="font-medium text-base-ink no-underline rounded-full px-2 -mx-2 hover:bg-[color-mix(in_srgb,var(--color-base)_10%,transparent)] focus-visible:bg-[color-mix(in_srgb,var(--color-base)_10%,transparent)]">
              켜기
            </Link>
          </span>
        </Note>
      </div>
    )
  }

  if (!activeHobbies || activeHobbies.length === 0) {
    return (
      <div className="flex flex-col gap-4">
        <ReviewHeaderRow title="나의 변화" />
        <Note variant="calm">활동 분야를 먼저 만들어 주세요.</Note>
      </div>
    )
  }

  function handleFeedback(value: 'HELPFUL' | 'NOT_HELPFUL') {
    if (!result?.id || feedbackMutation.isPending) return
    setFeedbackError(null)
    const previous = result
    queryClient.setQueryData<CompareResult>(compareKey, (prev) => (prev ? { ...prev, feedback: value } : prev))
    feedbackMutation.mutate(
      { id: result.id, value },
      {
        onError: (mutationError) => {
          queryClient.setQueryData<CompareResult>(compareKey, previous)
          setFeedbackError(mutationError instanceof ApiError ? mutationError.message : '잠시 후 다시 시도해 주세요')
        },
      },
    )
  }

  const hobbyOptions = activeHobbies.map((h) => ({ value: String(h.id), label: h.name }))
  const periodOptions = PERIODS.map((p) => ({ value: p.value, label: p.label }))

  // P1 3단계: 2행 = 왼쪽 안내 글자(결과가 있으면 기준일 안내, 없으면 비움) + 오른쪽 분야·기간
  // 드롭다운(기록·회고 탭과 같은 위치·모양). 남은 횟수는 1행 오른쪽(머리줄 액션)으로 옮긴다.
  const infoLine =
    basis && basis.anchoredToLatest
      ? `마지막 기록(${basis.currentDate ? formatMonthDay(basis.currentDate) : ''})을 기준으로 비교했어요`
      : basis && basis.pastIsOldest
        ? `${PERIODS.find((p) => p.value === compareTo)?.label ?? '이전'} 기록이 아직 없어서 가장 오래된 기록${basis.pastDate ? ` (${formatMonthDay(basis.pastDate)})` : ''}과 비교했어요`
        : ''

  const headerAction = usageQuery.data ? (
    <span className="text-caption-min text-ink-2">오늘 {usageQuery.data.remaining}회 남음</span>
  ) : null

  const showResult = !compareQuery.isFetching && !!result && !result.locked

  // ① 이전·최근 두 장. 결과를 기다리는 동안에는 같은 자리에 같은 크기의 자리표시를 둔다.
  const pairRow =
    basis ? (
      <RecordPairCards
        left={
          basis.previous
            ? { id: basis.previous.id, label: `${basis.pastDate ? formatMonthDay(basis.pastDate) : ''} 전후`, content: basis.previous.content }
            : null
        }
        right={
          basis.latest
            ? { id: basis.latest.id, label: `최근 · ${basis.currentDate ? formatMonthDay(basis.currentDate) : ''}`, content: basis.latest.content }
            : null
        }
      />
    ) : (
      <div className="grid grid-cols-1 gap-4 lg:grid-cols-2" aria-hidden="true">
        <div className="h-[132px] rounded-xl bg-surface motion-safe:animate-pulse" />
        <div className="h-[132px] rounded-xl bg-surface motion-safe:animate-pulse" />
      </div>
    )

  // ③ 숫자 비교 칩(서버가 계산한 값만 쓴다). 값은 줄바꿈하고 말줄임으로 자르지 않는다.
  const chip = (label: string, body: ReactNode) => (
    <div className="flex min-w-0 flex-col justify-center gap-1 rounded-xl bg-surface p-3">
      <span className="t-sub text-ink-2">{label}</span>
      {body}
    </div>
  )
  const metricChips = (() => {
    if (basisQuery.isLoading) {
      return (
        <div className="grid grid-cols-1 gap-2 lg:grid-cols-3" aria-hidden="true">
          {[0, 1, 2].map((index) => (
            <div key={index} className="h-[84px] rounded-xl bg-surface motion-safe:animate-pulse" />
          ))}
        </div>
      )
    }
    if (!basis?.numbers) return null
    const m = basis.numbers
    const minutesText =
      m.totalMinutes.past === 0 && m.totalMinutes.current === 0
        ? '기록 안 함'
        : `${m.totalMinutes.past === 0 ? '0분' : formatDurationMinutes(m.totalMinutes.past)} → ${m.totalMinutes.current === 0 ? '0분' : formatDurationMinutes(m.totalMinutes.current)}`
    return (
      <div className="grid grid-cols-1 gap-2 lg:grid-cols-3" aria-label="비교 숫자">
        {chip('기록한 날', <span className="t-key break-words text-ink">{m.recordedDays.past}일 → {m.recordedDays.current}일</span>)}
        {chip('쌓인 시간', <span className="t-key break-words text-ink">{minutesText}</span>)}
        {chip(
          '자주 나온 주제',
          m.topTags && m.topTags.length > 0 ? (
            <div className="ch-chip-tags flex flex-wrap gap-1">
              {m.topTags.slice(0, 2).map((topic) => (
                <Tag key={topic.tag} variant="topic">
                  {topic.tag} · {topic.count}
                </Tag>
              ))}
            </div>
          ) : (
            <span className="t-body text-ink-2">없어요</span>
          ),
        )}
      </div>
    )
  })()

  // ② 변화 해석 카드(웹·모바일 공용). 오른쪽 위에는 비교 기준을 알려 주는 ⓘ만 둔다.
  const interpretationCard = (
    <section
      aria-label="변화 해석"
      className="ch-interp relative flex min-h-0 min-w-0 flex-col gap-3 overflow-hidden rounded-2xl border border-[color-mix(in_srgb,var(--color-base)_28%,white)] bg-[color-mix(in_srgb,var(--color-base)_9%,white)] p-4 lg:flex-[0_1_auto] lg:p-5"
    >
      <div className="flex flex-none items-center justify-between gap-2">
        <AiLabel>변화 해석</AiLabel>
        <div className="flex items-center gap-1">
          {isDesktop && showResult ? (
            <button
              type="button"
              onClick={() => setDialog('interpretation')}
              className="t-sub inline-flex h-8 flex-none items-center rounded-full px-2 font-medium text-base-ink hover:bg-[color-mix(in_srgb,var(--color-base)_10%,transparent)]"
            >
              전체 보기
            </button>
          ) : null}
          {infoLine ? <InfoTip text={infoLine} /> : null}
        </div>
      </div>

      {compareQuery.isFetching ? (
        <div role="status" aria-live="polite" className="flex flex-col gap-3 lg:min-h-[200px]">
          <p className="t-body-lg flex items-center gap-2.5 font-medium text-ink">
            <Spinner className="text-base-ink" />
            AI가 기록을 읽고 있어요
          </p>
          <div className="grid grid-cols-1 gap-4 lg:grid-cols-3">
            {[0, 1, 2].map((index) => (
              <div key={index} className="flex flex-col gap-2.5 rounded-xl bg-white/60 p-3">
                <div className="h-4 w-1/2 rounded-full bg-rest motion-safe:animate-pulse" />
                <div className="h-4 w-full rounded-full bg-rest motion-safe:animate-pulse" />
                <div className="h-4 w-4/5 rounded-full bg-rest motion-safe:animate-pulse" />
              </div>
            ))}
          </div>
        </div>
      ) : null}

      {showResult && result ? (
        <>
          <div className={isDesktop ? 'ch-fade-auto' : ''}>
            {isStructuredCompare(result) ? (
              <CompareInsights result={result} />
            ) : (
              <p className="t-body-lg max-w-[70ch] break-words font-serif text-ink">{result.interpretation}</p>
            )}
          </div>
          <div className="flex-none">
            <FeedbackRow
              question="이 해석이 맞나요?"
              status={result.feedback === 'HELPFUL' ? 'positive' : result.feedback === 'NOT_HELPFUL' ? 'negative' : null}
              pending={feedbackMutation.isPending}
              onPositive={() => handleFeedback('HELPFUL')}
              onNegative={() => handleFeedback('NOT_HELPFUL')}
              errorMessage={feedbackError}
            />
          </div>
        </>
      ) : null}
    </section>
  )

  // O1(B.1): [변화 보기] 버튼 없이 페이지 진입·분야·기간 변경 즉시 자동으로 부른다. 불러오는 동안은
  // 카드 모양 스켈레톤을 보여주고(isFetching, 초기 로딩·분야/기간 변경 둘 다 포함) 왼쪽을 비워 두지 않는다.
  const comparison = (
    <div className="flex min-w-0 flex-col gap-5 lg:gap-2">
      {!compareQuery.isFetching && compareQuery.isError ? (
        <div className="flex flex-col gap-3">
          <Note variant="sand">
            {compareQuery.error instanceof ApiError ? compareQuery.error.message : '잠시 후 다시 시도해 주세요'}
          </Note>
          <button
            type="button"
            onClick={() => compareQuery.refetch()}
            className="inline-flex min-h-11 w-fit items-center t-sub font-medium text-base-ink no-underline rounded-full px-2 -mx-2 hover:bg-[color-mix(in_srgb,var(--color-base)_10%,transparent)] focus-visible:bg-[color-mix(in_srgb,var(--color-base)_10%,transparent)]"
          >
            다시 시도
          </button>
        </div>
      ) : null}

      {!compareQuery.isFetching && result?.locked && result.lockReason !== 'NO_PAST_RECORD' ? (
        <div className="flex flex-col items-start gap-3 rounded-2xl bg-surface p-7">
          <p className="text-ink">기록이 3개 쌓이면 비교가 열려요</p>
          <p className="t-sub font-medium text-ink-2">{result.currentCount ?? 0}/{result.requiredCount ?? 3}</p>
          <Link to="/records/new" className="inline-flex min-h-11 items-center t-sub font-medium text-base-ink no-underline rounded-full px-2 -mx-2 hover:bg-[color-mix(in_srgb,var(--color-base)_10%,transparent)] focus-visible:bg-[color-mix(in_srgb,var(--color-base)_10%,transparent)]">
            기록하기
          </Link>
        </div>
      ) : null}

      {!compareQuery.isFetching && result?.locked && result.lockReason === 'NO_PAST_RECORD' ? (
        <div className="flex flex-col items-start gap-3 rounded-2xl bg-surface p-7">
          <p className="text-ink">비교할 이전 기록이 아직 없어요. 기록이 며칠 더 쌓이면 비교가 열려요</p>
          <p className="t-sub text-ink-2">
            {result.oldestRecordDate ? `가장 오래된 기록 ${formatMonthDay(result.oldestRecordDate)}` : ''}
            {result.oldestRecordDate && result.latestRecordDate ? ' · ' : ''}
            {result.latestRecordDate ? `최근 기록 ${formatMonthDay(result.latestRecordDate)}` : ''}
          </p>
          <Link to="/records/new" className="inline-flex min-h-11 items-center t-sub font-medium text-base-ink no-underline rounded-full px-2 -mx-2 hover:bg-[color-mix(in_srgb,var(--color-base)_10%,transparent)] focus-visible:bg-[color-mix(in_srgb,var(--color-base)_10%,transparent)]">
            기록하기
          </Link>
        </div>
      ) : null}

      {!isDesktop && (compareQuery.isFetching || showResult || basis) ? (
        <div className="flex min-w-0 flex-col gap-4">
          {basisQuery.isLoading || basis ? pairRow : null}
          {interpretationCard}
          {metricChips}
        </div>
      ) : null}
    </div>
  )

  const conditionSection = {
    key: 'hobby',
    label: '분야',
    options: hobbyOptions,
    value: String(effectiveHobbyId ?? activeHobbies[0]?.id ?? ''),
    onChange: (value: string) => setHobbyId(Number(value)),
  }
  const periodSection = {
    key: 'compare',
    label: '비교 기간',
    options: periodOptions,
    value: compareTo,
    onChange: (value: string) => setCompareTo(value as CompareTo),
  }
  const conditionChips =
    compareTo !== '1W'
      ? [{ key: 'compare', label: `비교: ${PERIODS.find((p) => p.value === compareTo)?.label ?? ''}`, onRemove: () => setCompareTo('1W') }]
      : []
  const conditionNode = (
    <ConditionFilter
      sections={[conditionSection, periodSection]}
      // 분야는 항상 하나 선택돼 있어 조건으로 세고, 초록 강조와 [모두 해제]는 기간이 기본(1주 전)이 아닐 때만 켠다.
      activeLabels={[
        hobbyOptions.find((option) => option.value === conditionSection.value)?.label ?? '분야',
        ...conditionChips.map((chip) => chip.label.replace(/^비교: /, '')),
      ]}
      highlight={conditionChips.length > 0}
      canReset={conditionChips.length > 0}
      onReset={() => setCompareTo('1W')}
    />
  )
  const desktopHeader = (
    <ReviewToolbar
      title="나의 변화"
      condition={conditionNode}
      aside={headerAction}
    />
  )

  // ---- 웹(폭 1024 이상) 새 구성: 왼쪽 38% = 이전·최근 카드 + 숫자 비교 카드, 오른쪽 62% = 변화 해석 카드(전체 높이) ----
  const pairColumn = basisQuery.isLoading ? (
    <div className="flex flex-col gap-4" aria-hidden="true">
      <div className="h-[116px] rounded-xl bg-surface motion-safe:animate-pulse" />
      <div className="h-[116px] rounded-xl bg-surface motion-safe:animate-pulse" />
    </div>
  ) : basis ? (
    <RecordPairCards
      vertical
      left={
        basis.previous
          ? { id: basis.previous.id, label: `${basis.pastDate ? formatMonthDay(basis.pastDate) : ''} 전후`, content: basis.previous.content }
          : null
      }
      right={
        basis.latest
          ? { id: basis.latest.id, label: `최근 · ${basis.currentDate ? formatMonthDay(basis.currentDate) : ''}`, content: basis.latest.content }
          : null
      }
    />
  ) : null

  // 숫자 비교 카드 한 장: 행 세 개(라벨 sub 위, 값 22px 아래). 값은 한 줄로 두고 줄바꿈·말줄임으로 자르지 않는다.
  const numbersCard = (() => {
    if (basisQuery.isLoading) return <div className="h-[200px] rounded-2xl bg-surface motion-safe:animate-pulse" aria-hidden="true" />
    if (!basis?.numbers) return null
    const m = basis.numbers
    const minutesText =
      m.totalMinutes.past === 0 && m.totalMinutes.current === 0
        ? '기록 안 함'
        : `${m.totalMinutes.past === 0 ? '0분' : formatDurationMinutes(m.totalMinutes.past)} → ${m.totalMinutes.current === 0 ? '0분' : formatDurationMinutes(m.totalMinutes.current)}`
    const row = (label: string, body: ReactNode) => (
      <div className="flex min-w-0 flex-col gap-1">
        <span className="t-sub text-ink-2">{label}</span>
        {body}
      </div>
    )
    return (
      <section aria-label="비교 숫자" className="ch-num flex min-w-0 flex-col gap-3 rounded-2xl bg-surface p-4">
        {row('기록한 날', <span className="t-key whitespace-nowrap text-ink">{m.recordedDays.past}일 → {m.recordedDays.current}일</span>)}
        {row('쌓인 시간', <span className="t-key whitespace-nowrap text-ink">{minutesText}</span>)}
      </section>
    )
  })()

  // 자주 나온 주제는 숫자 카드와 따로 둔다. 칩은 "코드 전환 4"처럼 개수를 붙이고, 길면 칩 단위로 줄바꿈한다.
  const topicsCard = (() => {
    if (basisQuery.isLoading || !basis?.numbers) return null
    const topTags = basis.numbers.topTags ?? []
    return (
      <section aria-label="자주 나온 주제" className="ch-num flex min-w-0 flex-col gap-1.5 rounded-2xl bg-surface p-4">
        <span className="t-sub text-ink-2">자주 나온 주제</span>
        {topTags.length > 0 ? (
          <div className="flex flex-wrap gap-1.5">
            {topTags.slice(0, 3).map((topic) => (
              <Tag key={topic.tag} variant="topic">
                <span className="whitespace-nowrap">
                  {topic.tag} {topic.count}
                </span>
              </Tag>
            ))}
          </div>
        ) : (
          <span className="t-body text-ink-2">없어요</span>
        )}
      </section>
    )
  })()

  const interpretationWeb = (
    <section
      aria-label="변화 해석"
      className="flex min-h-0 min-w-0 flex-1 flex-col gap-3 overflow-hidden rounded-2xl border border-[color-mix(in_srgb,var(--color-base)_28%,white)] bg-[color-mix(in_srgb,var(--color-base)_9%,white)] p-5"
    >
      <div className="flex flex-none items-center justify-between gap-2">
        <AiLabel>변화 해석</AiLabel>
        <div className="flex min-w-0 items-center gap-2">
          {showResult && result && !result.locked ? (
            <FeedbackRow
              question="이 해석이 맞나요?"
              status={result.feedback === 'HELPFUL' ? 'positive' : result.feedback === 'NOT_HELPFUL' ? 'negative' : null}
              pending={feedbackMutation.isPending}
              onPositive={() => handleFeedback('HELPFUL')}
              onNegative={() => handleFeedback('NOT_HELPFUL')}
              errorMessage={feedbackError}
            />
          ) : null}
          {infoLine ? <InfoTip text={infoLine} /> : null}
        </div>
      </div>

      {compareQuery.isFetching ? (
        <div role="status" aria-live="polite" className="flex min-h-0 flex-1 flex-col gap-3 overflow-hidden">
          <p className="t-body-lg flex flex-none items-center gap-2.5 font-medium text-ink">
            <Spinner className="text-base-ink" />
            AI가 기록을 읽고 있어요
          </p>
          <div className="h-8 w-3/4 flex-none rounded-lg bg-white/60 motion-safe:animate-pulse" />
          {[0, 1, 2].map((index) => (
            <div key={index} className="flex flex-none flex-col gap-2.5 rounded-xl bg-white/60 p-3">
              <div className="h-4 w-1/3 rounded-full bg-rest motion-safe:animate-pulse" />
              <div className="h-4 w-full rounded-full bg-rest motion-safe:animate-pulse" />
              <div className="h-4 w-4/5 rounded-full bg-rest motion-safe:animate-pulse" />
            </div>
          ))}
        </div>
      ) : compareQuery.isError ? (
        <div className="flex flex-col items-start gap-3">
          <p className="t-body text-ink-2">
            {compareQuery.error instanceof ApiError ? compareQuery.error.message : '지금은 해석을 불러오지 못했어요. 기록은 그대로 안전해요.'}
          </p>
          <Button type="button" size="sm" variant="secondary" onClick={() => compareQuery.refetch()}>
            다시 시도
          </Button>
        </div>
      ) : result?.locked ? (
        <p className="t-body text-ink-2">
          {result.lockReason === 'NO_PAST_RECORD'
            ? '비교할 이전 기록이 아직 없어요. 기록이 며칠 더 쌓이면 비교가 열려요.'
            : `기록이 ${result.requiredCount ?? 3}개 쌓이면 비교가 열려요 (${result.currentCount ?? 0}/${result.requiredCount ?? 3})`}
        </p>
      ) : showResult && result ? (
        <>
          {isStructuredCompare(result) ? (
            <>
              <h3 className="t-key flex-none break-words text-ink">{result.headline}</h3>
              <div className="ch-zones min-h-0 flex-1 overflow-y-auto overscroll-contain">
                <CompareInsightZones result={result} />
              </div>
            </>
          ) : (
            <div className="min-h-0 flex-1 overflow-hidden">
              <p className="t-body-lg max-w-[70ch] break-words font-serif text-ink">{result.interpretation}</p>
            </div>
          )}
        </>
      ) : null}
    </section>
  )

  const dialogs =
    dialog === 'interpretation' && result ? (
      <Dialog onClose={() => setDialog(null)} labelledBy="changes-dialog-title">
        <h2 id="changes-dialog-title" className="font-serif t-section font-semibold">
          변화 해석
        </h2>
        <div className="mt-3">
          {isStructuredCompare(result) ? (
            <CompareInsights result={result} />
          ) : (
            <p className="t-body-lg max-w-[70ch] break-words font-serif text-ink">{result.interpretation}</p>
          )}
        </div>
        <div className="mt-5 flex justify-end">
          <Button type="button" variant="secondary" onClick={() => setDialog(null)}>
            닫기
          </Button>
        </div>
      </Dialog>
    ) : null

  if (isDesktop) {
    return (
      <div className="flex min-h-0 flex-1 flex-col gap-4">
        {desktopHeader}
        <ConditionChips chips={conditionChips} />
        {/* 도구줄 아래는 2열 그리드: 왼쪽 38%(최소 360px) 이전·최근·숫자 카드, 오른쪽 62% 변화 해석 카드.
            그리드 높이는 뷰포트에서 정해지고(container-type:size) 해석 항목은 그 높이에 맞춰 항목 단위로만 줄어든다. */}
        <div className="ch-grid grid min-h-0 flex-1 grid-rows-[minmax(0,1fr)] gap-4 overflow-hidden whitespace-normal break-words" style={{ gridTemplateColumns: 'minmax(360px, 38fr) minmax(0, 62fr)' }}>
          <div className="flex min-h-0 min-w-0 flex-col gap-4 overflow-hidden">
            {pairColumn}
            {numbersCard}
            {topicsCard}
          </div>
          <div className="flex min-h-0 min-w-0 flex-col">{interpretationWeb}</div>
        </div>
        {dialogs}
      </div>
    )
  }

  return (
    <div className="flex flex-col gap-4">
      <ReviewToolbar
        title="나의 변화"
        condition={conditionNode}
        aside={headerAction}
      />
      <ConditionChips chips={conditionChips} />
      {comparison}
      {dialogs}
    </div>
  )
}
