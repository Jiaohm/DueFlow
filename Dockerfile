# W5-A：多阶段构建，docker compose up --build 即可从源码起全栈
FROM maven:3.9-eclipse-temurin-21 AS build
WORKDIR /build
# 【修改为】W5-A：容器内直连 Maven Central 返回 403，改用阿里云镜像；
# 本机开发仍用本地 settings，不受影响。
RUN mkdir -p /root/.m2 && printf '%s\n' \
    '<settings><mirrors><mirror><id>aliyun</id><mirrorOf>central</mirrorOf><url>https://maven.aliyun.com/repository/public</url></mirror></mirrors></settings>' \
    > /root/.m2/settings.xml
COPY pom.xml .
RUN mvn -q -DskipTests dependency:go-offline
COPY src ./src
RUN mvn -q -DskipTests package

FROM eclipse-temurin:21-jre
WORKDIR /app
COPY --from=build /build/target/*.jar app.jar
EXPOSE 8081
ENTRYPOINT ["java", "-jar", "app.jar"]
