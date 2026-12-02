import { useEffect, useRef, useState } from 'react'
import { Link, useSearchParams } from 'react-router-dom'
import { keepPreviousData, useQuery } from '@tanstack/react-query'
import { ConditionChips, ConditionFilter } from '../components/ConditionFilter'
import { RANGE_LABEL, hobbySection, rangeSection } from '../lib/conditionSections'
import { RECORD_ROW_HEIGHT_WEB_PX, RecordRow } from '../components/RecordRow'
import { ListPane } from '../components/ListPane'
import { RecordDetailView } from '../components/RecordDetailView'
import { Loading } from '../components/Loading'
import { Pagination } from '../components/Pagination'
import { ReviewHeaderRow } from '../components/ReviewHeaderRow'
import { ReviewToolbar } from '../components/ReviewToolbar'
import { PlusIcon, XIcon } from '../components/icons'
import { useFilterBarQuery, resolveDateRange } from '../hooks/useFilterBarQuery'
import { useFitPageSize, useStablePageOnResize } from '../hooks/useFitPageSize'
import { useHobbies } from '../hooks/useHobbies'
import { useIsDesktop } from '../hooks/useIsDesktop'
import { addDays, formatMonthDay } from '../lib/date'
import { fetchRecord, fetchRecords } from '../lib/records'

const CARD_GAP_REM = 0.75

/** 검색어와 일치하는 부분을 <mark>로 강조한다(O1 D, 대소문자 구분 없음). */
function highlightMatch(text: string, query: string): React.ReactNode {
  if (!query) return text
  const lowerText = text.toLowerCase()
  const lowerQuery = query.toLowerCase()
  const index = lowerText.indexOf(lowerQuery)
  if (index === -1) return text
  return (
    <>
      {text.slice(0, index)}
      <mark className="rounded-sm bg-[color-mix(in_srgb,var(--color-base)_28%,white)] text-ink">
        {text.slice(index, index + query.length)}
      </mark>
      {text.slice(index + query.length)}
    </>
  )
}

export function RecordsPage() {
  const [page, setPage] = useState(0)
  const isDesktop = useIsDesktop()
  // 웹: 열린 기록은 ?record=<id>에 둔다(새로고침해도 유지). 열고 닫기는 history에 쌓지 않는다(replace).
  const [searchParams, setSearchParams] = useSearchParams()
  const openId = isDesktop ? Number(searchParams.get('record')) || null : null
  const lastOpenIdRef = useRef<number | null>(null)
  if (openId != null) lastOpenIdRef.current = openId
  const panelRecordId = openId ?? lastOpenIdRef.current
  function openRecord(id: number) {
    setSearchParams(
      (prev) => {
        const next = new URLSearchParams(prev)
        next.set('record', String(id))
        return next
      },
      { replace: true },
    )
  }
  function closePanel() {
    setSearchParams(
      (prev) => {
        const next = new URLSearchParams(prev)
        next.delete('record')
        return next
      },
      { replace: true },
    )
  }
  const filter = useFilterBarQuery()
  const { from, to } = resolveDateRange(filter.range)

  // 고정 개수 대신 목록 영역의 실제 높이에 맞춰 한 페이지 개수를 계산한다. 기록 줄 높이가 모두 같아서(RecordRow) 잴 필요 없이 고정값을 쓴다.
  // 모바일은 페이지 스크롤을 유지하므로 1열 5개를 그대로 쓴다.
  const { containerRef, pageSize: fitPageSize, containerHeight, ready: fitReady } = useFitPageSize({
    itemHeightRem: RECORD_ROW_HEIGHT_WEB_PX / 16,
    itemHeightPx: RECORD_ROW_HEIGHT_WEB_PX,
    gapRem: CARD_GAP_REM,
    // 마지막 줄 아래 여백 최소 12px(페이지 표시는 ListPane 푸터가 따로 차지한다).
    reservePx: 12,
    columns: 1,
    min: 4,
    max: 12,
    defaultSize: 6,
  })
  const pageSize = isDesktop ? fitPageSize : 5
  // 기본은 4줄이고 화면이 커지면 한 줄씩 늘어난다. 4줄이 112px로는 안 들어가는 낮은 화면에서는 줄 높이를 최소 90px까지 줄여 4줄을 맞춘다.
  const rootFontPx = typeof document === 'undefined' ? 16 : parseFloat(getComputedStyle(document.documentElement).fontSize) || 16
  const rowGapPx = CARD_GAP_REM * rootFontPx
  const rowHeightPx = containerHeight > 0 ? Math.min(RECORD_ROW_HEIGHT_WEB_PX, Math.max(90, Math.floor((containerHeight - 12 - (pageSize - 1) * rowGapPx) / pageSize))) : RECORD_ROW_HEIGHT_WEB_PX
  useStablePageOnResize(page, setPage, pageSize)
  const { data: activeHobbies } = useHobbies(false)
  const { data: allHobbies } = useHobbies(true)

  useEffect(() => {
    setPage(0)
  }, [filter.hobbyId, filter.q, filter.range.range, filter.range.from, filter.range.to, filter.nextState])

  const hobbyNameById = new Map((allHobbies ?? []).map((hobby) => [hobby.id, hobby.name]))

  const totalQuery = useQuery({
    queryKey: ['records', 'total'],
    queryFn: () => fetchRecords({ page: 0, size: 1 }),
  })

  // 다른 화면(변화 탭의 근거 등)에서 기록을 바로 열어 왔을 때는 첫 페이지를 그리지 않고, 그 기록이 있는 페이지를 먼저 알아낸 뒤 바로 그 페이지를 보여 준다.
  const [locateReadyFor, setLocateReadyFor] = useState<number | null>(null)
  const filtersOn = filter.hasActiveFilter || filter.nextState != null
  const locatePending = openId != null && !filtersOn && locateReadyFor !== openId

  const listQuery = useQuery({
    queryKey: ['records', 'list', filter.hobbyId, filter.q, from, to, page, pageSize, filter.nextState],
    queryFn: () =>
      fetchRecords({
        hobbyId: filter.hobbyId ?? undefined,
        q: filter.q || undefined,
        from,
        to,
        page,
        size: pageSize,
        nextAction: filter.nextState ?? undefined,
      }),
    placeholderData: keepPreviousData,
    enabled: !locatePending,
  })

  // 서버에 순번 조회가 없어서, 그 기록보다 새 기록의 수로 페이지를 짐작하고(같은 날 순서 때문에 모자랄 수 있다) 안 보이면 다음 페이지를 최대 3번 더 본다.
  // 한 기록(openId)당 한 번만 한다 — 이미 찾았거나 처리한 기록은 이후 사용자가 페이지를 넘겨도 다시 끌어오지 않는다.
  const listItemIds = listQuery.data?.items.map((item) => item.id)
  const listItemIdsRef = useRef(listItemIds)
  listItemIdsRef.current = listItemIds
  const pageSizeRef = useRef(pageSize)
  pageSizeRef.current = pageSize
  useEffect(() => {
    if (openId == null || !fitReady || locateReadyFor === openId) return
    // 줄 수 측정이 끝난 뒤에 짐작해야 페이지가 맞는다. 이미 목록에 있거나 조건이 걸려 있으면 옮길 필요가 없다.
    if (filtersOn || listItemIdsRef.current?.includes(openId)) {
      setLocateReadyFor(openId)
      return
    }
    let cancelled = false
    void fetchRecord(openId)
      .then((record) => fetchRecords({ from: addDays(record.recordDate, 1), size: 1 }))
      .then((newer) => {
        if (cancelled) return
        setPage(Math.floor(newer.totalCount / pageSizeRef.current))
        setLocateReadyFor(openId)
      })
      .catch(() => {
        if (!cancelled) setLocateReadyFor(openId)
      })
    return () => {
      cancelled = true
    }
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [openId, fitReady])

  const scan = useRef<{ id: number; tries: number; done: boolean } | null>(null)
  useEffect(() => {
    if (openId == null || locateReadyFor !== openId || !listItemIds || listQuery.isPlaceholderData) return
    if (scan.current?.id !== openId) scan.current = { id: openId, tries: 0, done: false }
    const state = scan.current
    if (state.done) return
    if (listItemIds.includes(openId) || filtersOn) {
      state.done = true
    } else if (state.tries < 3) {
      state.tries += 1
      setPage((prev) => prev + 1)
    } else {
      state.done = true
    }
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [openId, locateReadyFor, listQuery.data, listQuery.isPlaceholderData])

  // Esc로 패널을 닫는다.
  useEffect(() => {
    if (openId == null) return
    function onKey(event: KeyboardEvent) {
      if (event.key === 'Escape') closePanel()
    }
    window.addEventListener('keydown', onKey)
    return () => window.removeEventListener('keydown', onKey)
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [openId])

  // 패널이 열리고 닫히면(목록 폭이 바뀌어 줄바꿈이 달라진다) 전환이 끝난 뒤 줄 수를 다시 계산한다.
  useEffect(() => {
    const timer = setTimeout(() => window.dispatchEvent(new Event('resize')), 260)
    return () => clearTimeout(timer)
  }, [openId])

  // P1 2단계: 검색·필터로 총 페이지가 줄어들어 현재 페이지가 범위를 벗어나면 마지막 페이지로 보정한다.
  useEffect(() => {
    const total = listQuery.data?.totalCount
    if (total == null) return
    const lastPage = Math.max(0, Math.ceil(total / pageSize) - 1)
    if (page > lastPage) setPage(lastPage)
  }, [listQuery.data?.totalCount, pageSize, page])

  if (totalQuery.isLoading) {
    return <Loading />
  }

  // 위치를 찾는 동안에는 캐시에 남은 첫 페이지도 보여 주지 않는다(그 기록이 이미 보이는 경우만 예외).
  const listLoading = listQuery.isLoading || (locatePending && !listQuery.data?.items.some((item) => item.id === openId))
  const noRecordsAtAll = (totalQuery.data?.totalCount ?? 0) === 0
  const records = listQuery.data?.items ?? []
  const totalCount = listQuery.data?.totalCount ?? 0
  const totalPages = Math.ceil(totalCount / pageSize)

  if (noRecordsAtAll) {
    return (
      <div className="flex flex-col gap-4 lg:min-h-0 lg:flex-1">
        <ReviewHeaderRow title="지난 기록" />
        <div className="flex max-w-[45rem] flex-col items-start gap-4 rounded-2xl bg-surface p-5">
          <p className="t-body-lg text-ink">아직 기록이 없어요. 첫 기록이 여기에 쌓여요.</p>
          <Link
            to="/records/new"
            className="inline-flex min-h-11 w-full items-center justify-center gap-2 rounded-lg bg-base px-5 text-body-min font-medium text-white no-underline lg:w-auto"
          >
            <PlusIcon width={18} height={18} />
            기록하기
          </Link>
        </div>
      </div>
    )
  }

  const hasAnyFilter = filter.hasActiveFilter || filter.nextState != null
  const NEXT_LABEL = { OPEN: '해 볼 일 남음', TRIED: '해 봤어요', HOLD: '보류' } as const
  const filterChips = [
    ...(filter.hobbyId != null ? [{ key: 'hobby', label: hobbyNameById.get(filter.hobbyId) ?? '분야', onRemove: () => filter.setHobbyId(null) }] : []),
    ...(filter.range.range !== 'ALL'
      ? [{ key: 'range', label: RANGE_LABEL[filter.range.range] ?? '기간', onRemove: () => filter.setRange({ range: 'ALL', from: '', to: '' }) }]
      : []),
    ...(filter.nextState ? [{ key: 'next', label: `제안: ${NEXT_LABEL[filter.nextState]}`, onRemove: () => filter.setNextState(null) }] : []),
  ]
  const NEXT_OPTIONS = [
    { value: 'ALL', label: '전체' },
    { value: 'OPEN', label: '해 볼 일 남음' },
    { value: 'TRIED', label: '해 봤어요' },
    { value: 'HOLD', label: '보류' },
  ]
  const toolbar = (
    <ReviewToolbar
      title="지난 기록"
      search={{ value: filter.q, onChange: filter.setQ, placeholder: '기록 내용 검색' }}
      condition={
        <ConditionFilter
          sections={[
            hobbySection(filter.hobbyId, activeHobbies ?? [], filter.setHobbyId),
            rangeSection(filter.range, filter.setRange),
            {
              key: 'next',
              label: '제안 상태',
              options: NEXT_OPTIONS,
              value: filter.nextState ?? 'ALL',
              onChange: (value) => filter.setNextState(value === 'ALL' ? null : (value as 'OPEN' | 'TRIED' | 'HOLD')),
            },
          ]}
          activeLabels={filterChips.map((chip) => chip.label.replace(/^제안: /, ''))}
          onReset={() => {
            filter.setHobbyId(null)
            filter.setRange({ range: 'ALL', from: '', to: '' })
            filter.setNextState(null)
          }}
        />
      }
    />
  )
  const chipsRow = <ConditionChips chips={filterChips} />

  const main = (
    <>
      {chipsRow}

      <ListPane
        listRef={containerRef}
        className="lg:min-h-0 lg:flex-1"
        footer={<Pagination page={page} totalPages={totalPages} onChange={setPage} />}
        onSwipePrev={page > 0 ? () => setPage(page - 1) : undefined}
        onSwipeNext={page < totalPages - 1 ? () => setPage(page + 1) : undefined}
      >
        {listLoading ? <Loading /> : null}

        {!listLoading && totalCount === 0 ? (
          <div className="flex flex-col items-start gap-2 rounded-2xl bg-surface p-5">
            <p className="t-sub text-ink-2">조건에 맞는 기록이 없어요.</p>
            {hasAnyFilter ? (
              <button
                type="button"
                onClick={filter.reset}
                className="inline-flex min-h-9 items-center t-sub font-medium text-base-ink no-underline rounded-full px-2 -mx-2 hover:bg-[color-mix(in_srgb,var(--color-base)_10%,transparent)] focus-visible:bg-[color-mix(in_srgb,var(--color-base)_10%,transparent)]"
              >
                초기화
              </button>
            ) : null}
          </div>
        ) : null}

        {!listLoading && totalCount > 0 ? (
          <div className="grid grid-cols-1 content-start gap-2 lg:gap-3" style={{ ['--row-h' as string]: `${rowHeightPx}px` }}>
            {records.map((record) => {
              const tags = record.tags ?? record.analysis?.tags ?? []
              const nextAction = record.analysis?.nextAction
              return (
                <RecordRow
                  key={record.id}
                  recordId={record.id}
                  to={`/records/${record.id}`}
                  headLabel={`${formatMonthDay(record.recordDate)} · ${hobbyNameById.get(record.hobbyId) ?? ''}`}
                  content={highlightMatch(record.content, filter.q)}
                  tags={tags}
                  nextAction={nextAction ? { text: nextAction.text, state: nextAction.state } : null}
                  selected={openId === record.id}
                  onLinkClick={(event) => {
                    // 웹: 페이지 이동 대신 우측 패널로 연다(같은 기록을 다시 누르면 닫는다). 새 탭 열기 같은 보조 클릭은 그대로 둔다.
                    if (!isDesktop || event.metaKey || event.ctrlKey || event.shiftKey || event.button !== 0) return
                    event.preventDefault()
                    if (openId === record.id) closePanel()
                    else openRecord(record.id)
                  }}
                />
              )
            })}
          </div>
        ) : null}
      </ListPane>
    </>
  )

  const panelOpen = openId != null

  return (
    <div className="flex flex-col gap-4 lg:min-h-0 lg:flex-1">
      {toolbar}
      <div className="flex flex-col gap-5 lg:min-h-0 lg:flex-1 lg:flex-row lg:items-stretch lg:gap-0">
        <div className="flex min-w-0 flex-col gap-5 lg:h-full lg:min-h-0 lg:flex-1 lg:overflow-y-auto lg:overflow-x-hidden lg:overscroll-contain scrollbar-thin-fade">{main}</div>
        {isDesktop ? (
          // 오른쪽 열: 닫혀 있으면 폭 0(목록이 본문 전체를 쓴다), 기록을 누르면 상세 패널(목록 38% : 패널 62%, 패널 최소 640px)이 밀려 나온다.
          <div
            className="relative min-w-0 flex-none overflow-hidden transition-[width,margin] duration-[220ms] ease-out motion-reduce:transition-none"
            style={{ width: panelOpen ? 'max(62%, 640px)' : 0, marginLeft: panelOpen ? '1.5rem' : 0 }}
          >
            <section
              inert={!panelOpen}
              aria-hidden={!panelOpen}
              aria-label="기록 상세"
              className={[
                'absolute inset-0 flex min-h-0 flex-col overflow-hidden rounded-2xl border border-line-2 bg-white transition-[opacity,transform] duration-[220ms] ease-out motion-reduce:transition-none',
                panelOpen ? 'translate-x-0 opacity-100' : 'pointer-events-none translate-x-full opacity-0',
              ].join(' ')}
            >
              <div className="flex flex-none items-center justify-between gap-2 border-b border-line px-4 py-2">
                <h2 className="text-card-title">기록 상세</h2>
                <button
                  type="button"
                  onClick={closePanel}
                  aria-label="기록 상세 닫기"
                  className="inline-flex h-10 w-10 items-center justify-center rounded-full text-ink-2 hover:bg-surface"
                >
                  <XIcon width={18} height={18} />
                </button>
              </div>
              <div className="min-h-0 flex-1 overflow-y-auto overflow-x-hidden overscroll-contain p-4 scrollbar-thin-fade">
                {panelRecordId != null ? (
                  <RecordDetailView
                    key={panelRecordId}
                    recordId={panelRecordId}
                    variant="panel"
                    onOpenRecord={openRecord}
                    onDeleted={closePanel}
                  />
                ) : null}
              </div>
            </section>
          </div>
        ) : null}
      </div>
    </div>
  )
}
