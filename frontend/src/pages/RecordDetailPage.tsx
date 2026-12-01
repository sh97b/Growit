import { Navigate, useParams } from 'react-router-dom'
import { RecordDetailView } from '../components/RecordDetailView'
import { useIsDesktop } from '../hooks/useIsDesktop'

/**
 * 기록 상세 주소(/records/:id). 모바일과 외부 링크용으로 남겨 두고, 웹(폭 1024 이상)에서는 기록 목록의 우측 패널이
 * 열린 화면(/records?record=id)으로 바꿔 보낸다.
 */
export function RecordDetailPage() {
  const { id } = useParams()
  const recordId = Number(id)
  const isDesktop = useIsDesktop()

  if (isDesktop && Number.isFinite(recordId) && recordId > 0) {
    return <Navigate to={`/records?record=${recordId}`} replace />
  }
  return <RecordDetailView recordId={recordId} />
}
