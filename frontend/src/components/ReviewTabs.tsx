import { NavLink } from 'react-router-dom'

const TABS = [
  { to: '/records', label: '기록' },
  { to: '/changes', label: '변화' },
  { to: '/coach', label: '회고' },
] as const

export function ReviewTabs() {
  return (
    <div className="ui-tabs w-full lg:w-fit lg:self-center" role="group" aria-label="돌아보기">
      {TABS.map(({ to, label }) => (
        <NavLink
          key={to}
          to={to}
          className="ui-tab flex-1 lg:flex-none"
        >
          {label}
        </NavLink>
      ))}
    </div>
  )
}
