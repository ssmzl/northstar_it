# 前端镜像：Node 构建静态产物，Nginx 提供静态资源与 /api 反向代理
# 构建：docker build -t northstar-web:local ./frontend

# ---------- 构建阶段 ----------
FROM node:22-alpine AS build
WORKDIR /app

COPY package.json package-lock.json ./
RUN npm ci

COPY . .
# 与本地一致的完整构建：vue-tsc 类型检查 + vite build
RUN npm run build

# ---------- 运行阶段 ----------
FROM nginx:1.27-alpine

ENV TZ=Asia/Shanghai

COPY nginx.conf /etc/nginx/conf.d/default.conf
COPY --from=build /app/dist /usr/share/nginx/html

EXPOSE 80
