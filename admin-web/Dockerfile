# syntax=docker/dockerfile:1
# 多阶段构建：Node 24 + pnpm 构建静态资源 → Nginx 托管（生产反向代理配置由 deploy/nginx/nginx.conf 挂载）
FROM node:24-alpine AS build
WORKDIR /app
RUN npm install -g pnpm@12.31.0
COPY package.json pnpm-lock.yaml pnpm-workspace.yaml ./
RUN pnpm install --frozen-lockfile
COPY . .
RUN pnpm build

FROM nginx:1.27-alpine
ENV TZ=Asia/Shanghai
RUN rm -rf /usr/share/nginx/html/*
COPY --from=build /app/dist/ /usr/share/nginx/html/
EXPOSE 80
HEALTHCHECK --interval=30s --timeout=5s --start-period=10s --retries=3 \
    CMD wget -q -O /dev/null http://127.0.0.1/healthz || exit 1
CMD ["nginx", "-g", "daemon off;"]
