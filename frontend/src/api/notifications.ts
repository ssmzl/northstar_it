import { get, post } from '@/api/http'
import type { NotificationQuery, NotificationVO, PageResult, UnreadCountVO } from '@/api/types'

/** 本人通知分页 */
export function fetchNotifications(query: NotificationQuery): Promise<PageResult<NotificationVO>> {
  return get<PageResult<NotificationVO>>('/notifications', query)
}

/** 未读数量 */
export function fetchUnreadCount(): Promise<UnreadCountVO> {
  return get<UnreadCountVO>('/notifications/unread-count')
}

/** 标记单条已读 */
export function markNotificationRead(id: number): Promise<void> {
  return post<void>(`/notifications/${id}/read`)
}

/** 全部标记已读 */
export function markAllNotificationsRead(): Promise<void> {
  return post<void>('/notifications/read-all')
}
