import { useQuery } from '@tanstack/react-query'
import { fetchGrowthTrend } from '../lib/growthTrend'

export function useGrowthTrend(hobbyId: number | null, weeks: number, enabled = true) {
  return useQuery({
    queryKey: ['growth-trend', hobbyId, weeks],
    queryFn: () => fetchGrowthTrend({ hobbyId, weeks }),
    enabled,
  })
}
