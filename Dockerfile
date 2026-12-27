# The same steps as in the README, for a host that builds from Git.
FROM node:22-alpine AS frontend
WORKDIR /app/frontend
COPY frontend/package.json frontend/package-lock.json ./
RUN npm ci --no-audit --no-fund
COPY frontend/ ./
RUN npm run build

FROM eclipse-temurin:25-jdk AS backend
WORKDIR /app/backend
COPY backend/ ./
COPY --from=frontend /app/frontend/dist ../frontend/dist
RUN ./mvnw -B -q package -DskipTests \
    && mv target/scale-rodeo-*-SNAPSHOT.jar app.jar \
    && java -Djarmode=tools -jar app.jar extract --destination /app/out

FROM eclipse-temurin:25-jre
WORKDIR /app
COPY --from=backend /app/out ./
# A free host has a tenth of a processor. This starts the app once, without a database, and saves what Java had to work out.
RUN java -XX:+UseSerialGC -XX:TieredStopAtLevel=1 -XX:AOTCacheOutput=app.aot \
    -Dspring.context.exit=onRefresh -Dspring.sql.init.mode=never -jar app.jar
USER nobody
ENTRYPOINT ["java", "-XX:MaxRAMPercentage=50", "-XX:+UseSerialGC", "-XX:TieredStopAtLevel=1", "-XX:AOTCache=app.aot", "-jar", "app.jar"]
