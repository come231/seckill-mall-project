# 网关服务 Dockerfile
FROM eclipse-temurin:11-jre-alpine

LABEL maintainer="mall-seckill"

# 设置时区
ENV TZ=Asia/Shanghai
RUN ln -snf /usr/share/zoneinfo/$TZ /etc/localtime && echo $TZ > /etc/timezone

# 工作目录
WORKDIR /app

# 复制打包好的 jar 文件
COPY target/seckill-gateway-*.jar app.jar

# JVM 参数（可根据服务器配置调整）
ENV JAVA_OPTS="-server -Xms256m -Xmx256m -XX:+UseG1GC -XX:MaxGCPauseMillis=200"

# 暴露端口
#
# ⚠ 这里从写死的 8000 改成 8025：工作区 application.yml 第 2 行是 8000，而 git HEAD、
#   CLAUDE.md 和 vite 的 /robot 代理都按 8025 走（仓库里已知的不一致）。
#   容器里统一按 8025 来，由 compose 的 SERVER_PORT 覆盖 yml，不改源码。
#   留着 8000 的话，容器内实际监听 8025 而健康检查去探 8000 —— 恒为 unhealthy。
ENV SERVER_PORT=8025
EXPOSE 8025

# 健康检查
#
# 这是 **shell 形式**（不是 JSON 数组），运行时由 /bin/sh 展开 ${SERVER_PORT}，
# 所以上面端口改了它会自动跟着变；:-8025 保证裸 docker run 时也有默认值。
# （注意：Dockerfile 里的 ${...} 是**运行时**由容器 shell 展开的，
#   不是 compose 的变量插值 —— compose 不会去改 Dockerfile 的内容。）
HEALTHCHECK --interval=30s --timeout=3s --start-period=60s --retries=3 \
  CMD wget -q --spider "http://localhost:${SERVER_PORT:-8025}/actuator/health" || exit 1

# 启动命令
ENTRYPOINT exec java $JAVA_OPTS -jar app.jar
