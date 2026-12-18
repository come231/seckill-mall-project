# ============================================================================
# 前端 + 反向代理镜像（两阶段）
#
# ⚠ 构建上下文必须是**仓库根目录**（docker-compose.yml 里 context: .）：
#   下面既要 seckill-vue/ 又要 docker/nginx/，上下文指到 seckill-vue/ 就看不到 nginx.conf。
#   代价是根上下文很大 —— 所以根目录有一份 .dockerignore 把 node_modules/、target/、
#   nginx-1.26.3/ 这些挡在外面，否则每次构建要往 daemon 传好几个 G。
#
#   用法（compose 会自动带上这些参数）：
#     docker build -f docker/nginx/Dockerfile -t mall-seckill/nginx:local .
# ============================================================================

# ------------------------------ 阶段 1：构建 Vue ------------------------------
FROM node:22-alpine AS web
WORKDIR /web

# 国内网络下 registry.npmjs.org 常常超时，默认走 npmmirror（可用 --build-arg 换回官方源）
ARG NPM_REGISTRY=https://registry.npmmirror.com

# 先只拷依赖清单再装依赖：只要清单没变，这一层就命中缓存，改业务代码不用重装 node_modules
COPY seckill-vue/package.json ./
COPY seckill-vue/package-lock.json* seckill-vue/pnpm-lock.yaml* seckill-vue/yarn.lock* ./
RUN npm config set registry "$NPM_REGISTRY" \
 && if [ -f package-lock.json ]; then npm ci; else npm install; fi

COPY seckill-vue/ ./
RUN npm run build

# ------------------------------ 阶段 2：nginx ------------------------------
# 与宿主机本地那套 nginx-1.26.3 版本对齐，行为一致好排障
FROM nginx:1.27-alpine

LABEL maintainer="mall-seckill"

ENV TZ=Asia/Shanghai
RUN apk add --no-cache tzdata \
 && ln -snf /usr/share/zoneinfo/$TZ /etc/localtime && echo $TZ > /etc/timezone

# 覆盖镜像自带的默认站点（同名覆盖，不需要先 rm）
COPY docker/nginx/nginx.conf /etc/nginx/conf.d/default.conf

# 前端产物
COPY --from=web /web/dist /usr/share/nginx/html

# 配置语法自检：写错的话**构建就失败**，好过起容器后 nginx 反复重启却看不出原因
RUN nginx -t

EXPOSE 80

# alpine 自带 busybox wget
# ⚠ 必须写 127.0.0.1 而不是 localhost：容器内的 localhost 会先解析到 ::1，
#   而 nginx 只监听 IPv4（0.0.0.0:80），wget 连 [::1]:80 会被拒绝，
#   表现为容器一直 unhealthy（其实站点正常，宿主机 8088 可访问）。
HEALTHCHECK --interval=30s --timeout=3s --start-period=10s --retries=3 \
  CMD wget -q --spider http://127.0.0.1/ || exit 1
