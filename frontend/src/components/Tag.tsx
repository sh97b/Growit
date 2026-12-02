import type { ReactNode } from 'react'

type TagVariant = 'topic' | 'hard' | 'feel' | 'plain'

const variantClasses: Record<TagVariant, string> = {
  plain: 'bg-rest text-ink-2',
  topic: 'bg-tag-topic-bg text-tag-topic-fg',
  hard: 'bg-tag-hard-bg text-tag-hard-fg',
  feel: 'bg-tag-feel-bg text-tag-feel-fg',
}

export function Tag({ variant, children }: { variant: TagVariant; children: ReactNode }) {
  return (
    <span
      className={[
        'ui-chip',
        variantClasses[variant],
      ].join(' ')}
    >
      {children}
    </span>
  )
}
