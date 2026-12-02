import { apiRequest } from './api'

export type Feeling = 'PROUD' | 'STUCK' | 'RELIEVED' | 'NEUTRAL'

export type AiStatus = 'NONE' | 'PENDING' | 'DONE' | 'FAILED' | 'SKIPPED'
export type ChangeFeedback = 'HELPFUL' | 'NOT_HELPFUL'
export type TagsFeedbackChoice = 'CONFIRMED' | 'DISPUTED'
export type TagsFeedback = 'CONFIRMED' | 'DISPUTED' | 'EDITED' | null

/** 하루 한도로 AI 정리를 건너뛴 기록에 보여 주는 안내(AI 꺼짐·실패와 구분). */
export const AI_LIMIT_NOTICE = '오늘은 AI 정리를 더 쓸 수 없어요. 기록은 안전하게 저장됐어요. 내일 다시 쓸 수 있어요.'

/** OpenAI 쪽 문제(결제·한도 소진, 인증, 모델 접근)로 AI 정리를 못 한 기록에 보여 주는 안내. */
export const AI_PROVIDER_DOWN_NOTICE = '지금은 AI 기능을 잠시 쓸 수 없어요. 기록은 안전하게 저장돼 있어요.'

export type RecordRelated = { id: number; recordDate: string; content: string }

/** 서버가 정한 AI 카드 종류. 카드가 없으면(NONE) change 자체가 null이다. 예전 응답에는 없다(text가 있으면 COMPARE, 없으면 COMFORT로 본다). */
export type ChangeCardKind = 'COMPARE' | 'STRENGTH' | 'COMFORT'

/** text(이전 기록과의 비교)와 support(잘한 점·응원)는 둘 중 하나가 없을 수 있다. 예전 결과는 text만 있다. */
export type RecordAnalysisChange = { text: string | null; support?: string | null; evidence: RecordRelated; cardKind?: ChangeCardKind }

/** 오늘 기록이 로드맵 항목을 해 본 것으로 보일 때의 제안. 답하거나 항목이 체크되면 사라진다. */
export type RecordRoadmapSuggestion = { itemId: number; text: string; stepTitle: string }

export type RecordAnalysis = {
  title: string | null
  tags: string[]
  relatedRecords: RecordRelated[]
  change: RecordAnalysisChange | null
  tagsFeedback: TagsFeedback
  changeFeedback: ChangeFeedback | null
  /** 예전 결과에는 없다. 없으면 화면에 내지 않는다. */
  nextAction?: NextAction | null
  /** 로드맵이 없거나 제안이 없으면 비어 있다. */
  roadmapSuggestion?: RecordRoadmapSuggestion | null
}

/** 기록 직후의 "다음에 해 볼 일". state가 null이면 아직 반응이 없는 제안이다. */
export type NextActionState = 'TRIED' | 'HOLD' | null

export type NextAction = {
  text: string
  minutes: number
  /** 해 봤어요(TRIED)·보류할래요(HOLD). 없으면(null) 아직 안 한 상태다. */
  state: NextActionState
  /** 왜 이 제안인지 한 줄. 예전 결과에는 없다. */
  reason?: string | null
  /** 근거 기록(저장된 기록에서 채운 값). 예전 결과에는 없다. */
  evidence?: RecordRelated | null
}

export type LatestNextAction = NextAction & { recordId: number; recordDate: string }

/** 목록 행의 "다음에 해 볼 일" 칩용(문장과 상태). 제안이 없거나 예전 응답이면 없다. */
export type RecordAnalysisSummary = {
  title: string | null
  tags: string[]
  nextAction?: { text: string; state: NextActionState } | null
}

export type RecordNeighbor = { id: number; recordDate: string }

export type RecordDetail = {
  id: number
  hobbyId: number
  recordDate: string
  content: string
  minutes: number | null
  difficulty: string | null
  /** 나아진 점(두 칸으로 쓴 기록만 값이 있다). 예전 응답에는 없다. */
  improvement?: string | null
  /** true면 difficulty=막힌 점·improvement=나아진 점, false(옛 기록)면 difficulty가 예전 한 칸 메모. 예전 응답에는 없다(옛 기록으로 본다). */
  notesSplit?: boolean
  feeling: Feeling | null
  /** 직접 추가한 감정을 쓴 기록만 값이 있다(감정 목록에서 지워도 남는다). */
  feelingLabel?: string | null
  feelingDirection?: 'GOOD' | 'NEUTRAL' | 'HARD' | null
  isMilestone: boolean
  aiStatus: AiStatus
  analysis: RecordAnalysis | null
  /** 분석이 FAILED일 때, 하루 한도로 건너뛴 경우에만 'LIMIT'. 예전 응답에는 없다. */
  aiFailReason?: 'LIMIT' | 'PROVIDER_DOWN' | null
  /** 유효 태그(직접 고친 것이 있으면 그것, 없으면 AI 태그)와 출처. 예전 응답에는 없다. */
  tags?: string[]
  tagsSource?: 'USER' | 'AI' | null
  previousRecord: RecordNeighbor | null
  nextRecord: RecordNeighbor | null
}

export type RecordSummary = {
  id: number
  hobbyId: number
  recordDate: string
  content: string
  minutes: number | null
  difficulty: string | null
  /** 나아진 점(두 칸으로 쓴 기록만 값이 있다). 예전 응답에는 없다. */
  improvement?: string | null
  /** true면 difficulty=막힌 점·improvement=나아진 점, false(옛 기록)면 difficulty가 예전 한 칸 메모. 예전 응답에는 없다(옛 기록으로 본다). */
  notesSplit?: boolean
  feeling: Feeling | null
  /** 직접 추가한 감정을 쓴 기록만 값이 있다(감정 목록에서 지워도 남는다). */
  feelingLabel?: string | null
  feelingDirection?: 'GOOD' | 'NEUTRAL' | 'HARD' | null
  isMilestone: boolean
  aiStatus: AiStatus
  analysis: RecordAnalysisSummary | null
  tags?: string[]
  tagsSource?: 'USER' | 'AI' | null
}

export type RecordListResult = { items: RecordSummary[]; totalCount: number }

export function fetchRecords(
  params: {
    hobbyId?: number
    from?: string
    to?: string
    q?: string
    page?: number
    size?: number
    /** 제안 상태 필터: OPEN(해 볼 일 남음)·TRIED·HOLD. */
    nextAction?: 'OPEN' | 'TRIED' | 'HOLD'
  } = {},
) {
  const query = new URLSearchParams()
  if (params.hobbyId != null) query.set('hobbyId', String(params.hobbyId))
  if (params.from) query.set('from', params.from)
  if (params.to) query.set('to', params.to)
  if (params.q) query.set('q', params.q)
  if (params.page != null) query.set('page', String(params.page))
  if (params.size != null) query.set('size', String(params.size))
  if (params.nextAction) query.set('nextAction', params.nextAction)
  const qs = query.toString()
  return apiRequest<RecordListResult>(`/api/records${qs ? `?${qs}` : ''}`)
}

export function fetchRecord(id: number) {
  return apiRequest<RecordDetail>(`/api/records/${id}`)
}

export type RecordCreatePayload = {
  hobbyId: number
  recordDate: string
  content: string
  minutes?: number
  difficulty?: string
  /** 나아진 점. 새 화면은 항상 이 키를 보낸다(비면 null). 키가 없는 옛 형식(오프라인 대기열 등)은 서버가 옛 한 칸 요청으로 처리한다. */
  improvement?: string | null
  feeling?: Feeling
  /** 직접 추가한 감정의 id(feeling과 함께 보내지 않는다). */
  customFeelingId?: number
}

export function createRecord(payload: RecordCreatePayload) {
  return apiRequest<RecordDetail>('/api/records', {
    method: 'POST',
    body: payload,
  })
}

export type RecordUpdatePayload = {
  hobbyId?: number
  recordDate?: string
  content?: string
  minutes?: number | null
  difficulty?: string | null
  /** 나아진 점. 키가 있으면 두 칸 모드가 된다(안 보내면 그대로). */
  improvement?: string | null
  feeling?: Feeling | null
  /** 안 보내면 유지, null이면 비움, 값이 있으면 그 감정으로 바꾼다. */
  customFeelingId?: number | null
}

export function updateRecord(id: number, payload: RecordUpdatePayload) {
  return apiRequest<RecordDetail>(`/api/records/${id}`, {
    method: 'PATCH',
    body: payload,
  })
}

/** 가장 최근 기록의 다음에 해 볼 일. 없으면(204) undefined. */
export function fetchLatestNextAction(hobbyId?: number | null) {
  const query = hobbyId != null ? `?hobbyId=${hobbyId}` : ''
  return apiRequest<LatestNextAction | undefined>(`/api/records/next-action/latest${query}`)
}

/** value가 null이면 상태를 해제한다(아직 안 했어요). */
export function setNextActionState(recordId: number, value: NextActionState) {
  return apiRequest<LatestNextAction>(`/api/records/${recordId}/next-action/state`, {
    method: 'PUT',
    body: { value },
  })
}

export function answerRoadmapSuggestion(recordId: number, value: 'CHECKED' | 'DISMISSED') {
  return apiRequest<void>(`/api/records/${recordId}/roadmap-suggestion/answer`, {
    method: 'PUT',
    body: { value },
  })
}

export function markNextActionTried(recordId: number) {
  return setNextActionState(recordId, 'TRIED')
}

export function deleteRecord(id: number) {
  return apiRequest<void>(`/api/records/${id}`, { method: 'DELETE' })
}

export function reanalyzeRecord(id: number) {
  return apiRequest<RecordDetail>(`/api/records/${id}/analysis`, { method: 'POST' })
}

export type AnalysisFeedbackPayload = { change?: ChangeFeedback; tags?: TagsFeedbackChoice }

export function submitAnalysisFeedback(id: number, payload: AnalysisFeedbackPayload) {
  return apiRequest<RecordDetail>(`/api/records/${id}/analysis/feedback`, {
    method: 'PUT',
    body: payload,
  })
}

export type UserTagsResult = { tags: string[]; tagsSource: 'USER' | 'AI' | null }

export function saveUserTags(id: number, tags: string[]) {
  return apiRequest<UserTagsResult>(`/api/records/${id}/tags`, { method: 'PUT', body: { tags } })
}

export function editAnalysisTags(id: number, tags: string[]) {
  return apiRequest<RecordDetail>(`/api/records/${id}/analysis/tags`, {
    method: 'PATCH',
    body: { tags },
  })
}
