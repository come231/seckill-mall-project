# 用户服务 Dockerfile
FROM eclipse-temurin:11-jre-alpine

LABEL maintainer="mall-seckill"

ENV TZ=Asia/Shanghai
RUN ln -snf /usr/share/zoneinfo/$TZ /etc/localtime && echo $TZ > /etc/timezone

WORKDIR /app

COPY target/seckill-user-*.jar app.jar

ENV JAVA_OPTS="-server -Xms192m -Xmx192m -XX:MaxMetaspaceSize=160m -XX:+UseG1GC -XX:MaxGCPauseMillis=200"

# 端口取自 seckill-user/src/main/resources/application.yml 第 2 行（8110）
EXPOSE 8110

HEALTHCHECK --interval=30s --timeout=3s --start-period=60s --retries=3 \
  CMD wget -q --spider http://localhost:8110/actuator/health || exit 1

ENTRYPOINT exec java $JAVA_OPTS -jar app.jar
