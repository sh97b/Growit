import { forwardRef, type ButtonHTMLAttributes } from 'react'

type Variant = 'primary' | 'secondary' | 'ghost'
type Size = 'md' | 'sm'

type ButtonProps = ButtonHTMLAttributes<HTMLButtonElement> & {
  variant?: Variant
  size?: Size
  block?: boolean
}

// 높이·모서리·글자는 .ui-btn이 정한다(index.css). size는 가로 여백만 다르다.
const variantClasses: Record<Variant, string> = {
  primary: 'ui-btn--primary',
  secondary: 'ui-btn--secondary',
  ghost: 'ui-btn--ghost',
}

const sizeClasses: Record<Size, string> = {
  md: 'min-w-[4.5rem]',
  sm: 'min-w-[3.5rem]',
}

export const Button = forwardRef<HTMLButtonElement, ButtonProps>(function Button(
  { variant = 'primary', size = 'md', block = false, className = '', ...props },
  ref,
) {
  return (
    <button
      ref={ref}
      className={[
        'ui-btn',
        variantClasses[variant],
        sizeClasses[size],
        block ? 'w-full' : '',
        className,
      ]
        .filter(Boolean)
        .join(' ')}
      {...props}
    />
  )
})
