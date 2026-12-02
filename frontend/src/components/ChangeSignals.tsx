import { formatDurationMinutes } from '../lib/date'
import { changeOf, percentText, type Change, type GrowthTrend } from '../lib/growthTrend'

type Summary = { recordedDays: number; records: number; minutes: number }

function SignalCard({ label, value, prevText, change }: { label: string; value: string; prevText: string; change: Change | null }) {
  return (
    <div className="ui-card flex min-h-0 flex-1 flex-col justify-center gap-0 !p-2 lg:gap-0.5 lg:!p-3 lg:!px-4">
      {/* 글자 크기는 토큰만 쓴다: 모바일(2×2 작은 카드)은 t-cap·t-key, 웹은 t-sub·t-stat. */}
      <p className="truncate text-ink-2">
        <span className="t-cap lg:hidden">{label}</span>
        <span className="t-sub hidden lg:inline">{label}</span>
      </p>
      <p className="truncate text-ink">
        <span className="t-key lg:hidden">{value}</span>
        <span className="t-stat hidden lg:inline">{value}</span>
      </p>
      <p className="t-cap flex items-baseline gap-x-1.5 truncate text-ink-2 lg:flex-wrap lg:gap-x-2">
        <span>
          이전 <span className="max-lg:hidden">4주 </span>
          {prevText}
        </span>
        {change ? (
          <span className="inline-flex items-baseline gap-1 text-ink">
            {change.kind === 'same' ? null : <span aria-hidden="true">{change.kind === 'up' ? '▲' : '▼'}</span>}
            <span>{change.text}</span>
            {change.kind === 'same' ? null : (
              <span className="sr-only">{change.kind === 'up' ? ' 많아요' : ' 적어요'}</span>
            )}
          </span>
        ) : null}
      </p>
    </div>
  )
}

/**
 * 변화 신호: 최근 4주와 이전 4주의 사실(숫자)만 나란히 보여 준다. 좋고 나쁨을 가르지 않아서 증감은 중립 색이다.
 * 기록이 부족하면(enoughData=false) 비교하지 않고 지금까지의 합계만 알려 준다.
 */
export function ChangeSignals({ trend, summary }: { trend: GrowthTrend; summary: Summary | undefined }) {
  const { recent4: recent, prev4: prev, enoughData } = trend.signals

  if (!enoughData) {
    return (
      <div className="ui-card flex min-h-0 flex-1 flex-col justify-center gap-3">
        <p className="t-key text-ink">기록이 조금 더 쌓이면 변화를 보여 드릴게요</p>
        <p className="t-sub text-ink-2">최근 4주와 이전 4주를 비교해요</p>
        {summary ? (
          <dl className="grid grid-cols-3 gap-2 border-t border-line pt-3">
            {(
              [
                ['기록한 날', `${summary.recordedDays}일`],
                ['기록', `${summary.records}개`],
                ['쌓인 시간', formatDurationMinutes(summary.minutes)],
              ] as const
            ).map(([label, value]) => (
              <div key={label} className="min-w-0">
                <dt className="t-cap text-ink-2">{label}</dt>
                <dd className="t-section text-ink">{value}</dd>
              </div>
            ))}
          </dl>
        ) : null}
      </div>
    )
  }

  const recentTried = recent.achievements + recent.triedCount
  const prevTried = prev.achievements + prev.triedCount
  const ratioChange: Change | null =
    recent.goodRatio == null || prev.goodRatio == null
      ? null
      : changeOf(Math.round(recent.goodRatio * 100), Math.round(prev.goodRatio * 100), (diff) => `${diff}%p`)

  return (
    <div className="flex min-h-0 flex-1 flex-col gap-3">
      <div className="grid grid-cols-2 gap-2 lg:contents">
      <SignalCard
        label="기록한 날"
        value={`${recent.days}일`}
        prevText={`${prev.days}일`}
        change={changeOf(recent.days, prev.days, (diff) => `${diff}일`)}
      />
      <SignalCard
        label="쌓인 시간"
        value={formatDurationMinutes(recent.minutes)}
        prevText={formatDurationMinutes(prev.minutes)}
        change={changeOf(recent.minutes, prev.minutes, formatDurationMinutes)}
      />
      <SignalCard label="좋은 감정 비율" value={percentText(recent.goodRatio)} prevText={percentText(prev.goodRatio)} change={ratioChange} />
      <SignalCard
        label="이어 간 일"
        value={`${recentTried}번`}
        prevText={`${prevTried}번`}
        change={changeOf(recentTried, prevTried, (diff) => `${diff}번`)}
      />
      </div>
      {recent.roadmapTotal > 0 ? (
        <p className="flex-none t-sub text-ink-2">
          로드맵 {recent.roadmapDone}/{recent.roadmapTotal} 체크 <span className="t-cap">(최근 4주)</span>
        </p>
      ) : null}
    </div>
  )
}
