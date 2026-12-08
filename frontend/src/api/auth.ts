import { get, post, put } from '@/api/http'
import type {
  ChangePasswordPayload,
  CurrentUserVO,
  LoginPayload,
  LoginResponse,
  TokenResponse,
} from '@/api/types'

/** 登录：返回令牌与最小用户信息 */
export function login(payload: LoginPayload): Promise<LoginResponse> {
  return post<LoginResponse>('/auth/login', payload)
}

/** 刷新令牌：不返回用户信息，前端沿用既有用户态 */
export function refresh(refreshToken: string): Promise<TokenResponse> {
  return post<TokenResponse>('/auth/refresh', { refreshToken })
}

/** 注销：服务端吊销刷新令牌 */
export function logout(refreshToken: string): Promise<void> {
  return post<void>('/auth/logout', { refreshToken })
}

/** 当前用户：权限码与数据范围由服务端计算 */
export function fetchMe(): Promise<CurrentUserVO> {
  return get<CurrentUserVO>('/auth/me')
}

/** 修改密码 */
export function changePassword(payload: ChangePasswordPayload): Promise<void> {
  return put<void>('/auth/password', payload)
}
