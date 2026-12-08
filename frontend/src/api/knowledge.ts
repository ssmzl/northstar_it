import { del, get, post, put, upload } from '@/api/http'
import type {
  KnowledgeCategoryCreatePayload,
  KnowledgeCategoryNodeVO,
  KnowledgeCategoryUpdatePayload,
  KnowledgeDocumentDetailVO,
  KnowledgeDocumentListItemVO,
  KnowledgeDocumentQuery,
  KnowledgeDocumentUpdatePayload,
  KnowledgeDocumentUploadVO,
  KnowledgeSearchPayload,
  KnowledgeSearchResultVO,
  PageResult,
} from '@/api/types'

/** 知识分类树 */
export function fetchCategoryTree(): Promise<KnowledgeCategoryNodeVO[]> {
  return get<KnowledgeCategoryNodeVO[]>('/knowledge/categories/tree')
}

/** 创建知识分类 */
export function createCategory(payload: KnowledgeCategoryCreatePayload): Promise<KnowledgeCategoryNodeVO> {
  return post<KnowledgeCategoryNodeVO>('/knowledge/categories', payload)
}

/** 修改知识分类 */
export function updateCategory(id: number, payload: KnowledgeCategoryUpdatePayload): Promise<void> {
  return put<void>(`/knowledge/categories/${id}`, payload)
}

/** 删除知识分类 */
export function deleteCategory(id: number): Promise<void> {
  return del<void>(`/knowledge/categories/${id}`)
}

/** 上传知识文档：解析与向量入库异步完成 */
export function uploadDocument(formData: FormData): Promise<KnowledgeDocumentUploadVO> {
  return upload<KnowledgeDocumentUploadVO>('/knowledge/documents', formData)
}

/** 知识文档分页 */
export function fetchDocuments(
  query: KnowledgeDocumentQuery,
): Promise<PageResult<KnowledgeDocumentListItemVO>> {
  return get<PageResult<KnowledgeDocumentListItemVO>>('/knowledge/documents', query)
}

/** 知识文档详情 */
export function fetchDocument(id: number): Promise<KnowledgeDocumentDetailVO> {
  return get<KnowledgeDocumentDetailVO>(`/knowledge/documents/${id}`)
}

/** 修改文档标题与分类 */
export function updateDocument(id: number, payload: KnowledgeDocumentUpdatePayload): Promise<void> {
  return put<void>(`/knowledge/documents/${id}`, payload)
}

/** 启停文档 */
export function setDocumentEnabled(id: number, enabled: boolean): Promise<void> {
  return put<void>(`/knowledge/documents/${id}/enabled`, { enabled })
}

/** 删除文档 */
export function deleteDocument(id: number): Promise<void> {
  return del<void>(`/knowledge/documents/${id}`)
}

/** 重新解析文档 */
export function reparseDocument(id: number): Promise<void> {
  return post<void>(`/knowledge/documents/${id}/reparse`)
}

/** 知识检索调试 */
export function searchKnowledge(payload: KnowledgeSearchPayload): Promise<KnowledgeSearchResultVO> {
  return post<KnowledgeSearchResultVO>('/knowledge/search', payload)
}
