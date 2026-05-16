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
EXPOSE 8000

# 健康检查
HEALTHCHECK --interval=30s --timeout=3s --start-period=60s --retries=3 \
  CMD wget -q --spider http://localhost:8000/actuator/health || exit 1

# 启动命令
ENTRYPOINT exec java $JAVA_OPTS -jar app.jar
