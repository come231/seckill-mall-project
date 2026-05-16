# 商品服务 Dockerfile
FROM eclipse-temurin:11-jre-alpine

LABEL maintainer="mall-seckill"

ENV TZ=Asia/Shanghai
RUN ln -snf /usr/share/zoneinfo/$TZ /etc/localtime && echo $TZ > /etc/timezone

WORKDIR /app

COPY target/seckill-product-*.jar app.jar

ENV JAVA_OPTS="-server -Xms512m -Xmx512m -XX:+UseG1GC -XX:MaxGCPauseMillis=200"

EXPOSE 8030

HEALTHCHECK --interval=30s --timeout=3s --start-period=60s --retries=3 \
  CMD wget -q --spider http://localhost:8030/actuator/health || exit 1

ENTRYPOINT exec java $JAVA_OPTS -jar app.jar
