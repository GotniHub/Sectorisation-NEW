FROM node:22-alpine AS web
WORKDIR /app/frontend
COPY frontend/package.json frontend/package-lock.json ./
RUN npm ci --no-audit --no-fund
COPY frontend/index.html frontend/tsconfig.json ./
COPY frontend/src/ ./src/
COPY frontend/public/ ./public/
COPY frontend/scripts/build.mjs ./scripts/build.mjs
RUN npm run build

FROM maven:3.9.11-eclipse-temurin-21 AS backend
WORKDIR /app/backend
COPY backend/pom.xml ./
COPY backend/src/main/ ./src/main/
COPY --from=web /app/frontend/dist ./src/main/resources/static
RUN mvn --batch-mode --no-transfer-progress -Dmaven.test.skip=true package

FROM eclipse-temurin:21-jre
WORKDIR /app
RUN install -d -o 10001 -g 10001 /data /app/data
COPY --from=backend /app/backend/target/sectoris-api-1.0.0.jar /app/app.jar
COPY geoson.geojson /app/geoson.geojson
COPY deploy/supabase-prod-ca-2021.crt /app/certs/supabase-prod-ca-2021.crt
RUN keytool -importcert -noprompt -cacerts -storepass changeit -alias supabase-root-2021 -file /app/certs/supabase-prod-ca-2021.crt
ENV BIND_ADDRESS=0.0.0.0 SECTORIS_WORKBOOK=/data/workbook.xlsx SECTORIS_IMPORTED_WORKBOOK=/data/imported-workbook.xlsx SECTORIS_GEOGRAPHY=/app/geoson.geojson SECTORIS_STORAGE=/data/scenarios
EXPOSE 8080
USER 10001:10001
ENTRYPOINT ["java","-jar","/app/app.jar"]
