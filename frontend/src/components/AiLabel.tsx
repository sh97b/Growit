import type { ReactNode } from 'react'
import { SparkleIcon } from './icons'

/** icon을 주면 별(반짝임) 대신 그 아이콘을 쓴다(잘한 점 칩의 체크 원). */
export function AiLabel({ children, icon }: { children: ReactNode; icon?: ReactNode }) {
  return (
    <span className="inline-flex w-fit items-center gap-1.5 self-start rounded-md bg-[color-mix(in_srgb,var(--color-base)_12%,white)] px-2.5 py-1 text-caption-min font-semibold text-ink">
      {icon ?? <SparkleIcon width={14} height={14} />}
      {children}
    </span>
  )
}
