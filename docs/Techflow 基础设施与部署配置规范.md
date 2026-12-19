# TechFlow —— 基础设施、Docker Compose、Lua 与应用配置规范

**使用说明**：本文档提供可直接落盘的工程配置文件模板，编码 Agent 只需按路径写入对应文件，避免因配置漂移或 Nginx 缓冲导致 SSE / 跨容器连通失败。

---

## 一、`docker/docker-compose.yml`（双 Profile：低配 `core` / 全栈 `full`）

- 低配开发机/2C4G 云服务器运行：`docker compose --env-file ../.env --profile core up -d`
- 4C8G 全栈演示运行：`docker compose --env-file ../.env --profile core --profile full up -d --build`

```yaml
name: techflow

networks:
  tf-net:
    driver: bridge

volumes:
  mysql_data:
  redis_data:
  rabbitmq_data:
  es_data:
  qdrant_data:
  app_uploads:

services:
  mysql:
    image: mysql:8.0
    container_name: tf-mysql
    profiles: ["core", "full"]
    restart: unless-stopped
    environment:
      MYSQL_ROOT_PASSWORD: ${MYSQL_ROOT_PASSWORD:-root123456}
      MYSQL_DATABASE: ${MYSQL_DATABASE:-techflow}
      MYSQL_USER: ${MYSQL_USER:-techflow}
      MYSQL_PASSWORD: ${MYSQL_PASSWORD:-techflow123}
      TZ: Asia/Shanghai
    command: --character-set-server=utf8mb4 --collation-server=utf8mb4_0900_ai_ci --default-time-zone=+08:00
    ports:
      - "${MYSQL_PORT:-3306}:3306"
    volumes:
      - mysql_data:/var/lib/mysql
      - ./mysql/01_schema.sql:/docker-entrypoint-initdb.d/01_schema.sql:ro
      - ./mysql/02_seed.sql:/docker-entrypoint-initdb.d/02_seed.sql:ro
    healthcheck:
      test: ["CMD-SHELL", "mysqladmin ping -h localhost -u$$MYSQL_USER -p$$MYSQL_PASSWORD || exit 1"]
      interval: 10s
      timeout: 5s
      retries: 10
    networks: [tf-net]

  redis:
    image: redis:7.2-alpine
    container_name: tf-redis
    profiles: ["core", "full"]
    restart: unless-stopped
    command: redis-server --appendonly yes --maxmemory 256mb --maxmemory-policy allkeys-lru
    ports:
      - "${REDIS_PORT:-6379}:6379"
    volumes:
      - redis_data:/data
    healthcheck:
      test: ["CMD", "redis-cli", "ping"]
      interval: 10s
      timeout: 3s
      retries: 5
    networks: [tf-net]

  rabbitmq:
    image: rabbitmq:3.13-management-alpine
    container_name: tf-rabbitmq
    profiles: ["core", "full"]
    restart: unless-stopped
    environment:
      RABBITMQ_DEFAULT_USER: ${RABBITMQ_USER:-techflow}
      RABBITMQ_DEFAULT_PASS: ${RABBITMQ_PASSWORD:-techflow123}
    ports:
      - "${RABBITMQ_PORT:-5672}:5672"
      - "15672:15672"
    volumes:
      - rabbitmq_data:/var/lib/rabbitmq
    healthcheck:
      test: ["CMD", "rabbitmq-diagnostics", "-q", "ping"]
      interval: 15s
      timeout: 5s
      retries: 10
    networks: [tf-net]

  qdrant:
    image: qdrant/qdrant:v1.11.3
    container_name: tf-qdrant
    profiles: ["full"]
    restart: unless-stopped
    ports:
      - "6333:6333"
      - "${QDRANT_PORT:-6334}:6334"
    volumes:
      - qdrant_data:/qdrant/storage
    mem_limit: 512m
    networks: [tf-net]

  elasticsearch:
    image: elasticsearch:8.13.4
    container_name: tf-es
    profiles: ["full"]
    restart: unless-stopped
    environment:
      - discovery.type=single-node
      - xpack.security.enabled=false
      - ES_JAVA_OPTS=-Xms1g -Xmx1g
    ports:
      - "9200:9200"
    volumes:
      - es_data:/usr/share/elasticsearch/data
    mem_limit: 1800m
    healthcheck:
      test: ["CMD-SHELL", "curl -sf http://localhost:9200/_cluster/health || exit 1"]
      interval: 20s
      timeout: 5s
      retries: 10
    networks: [tf-net]

  backend:
    build:
      context: ../backend
      dockerfile: Dockerfile
    container_name: tf-backend
    profiles: ["app"]
    restart: unless-stopped
    env_file: ../.env
    environment:
      MYSQL_HOST: mysql
      REDIS_HOST: redis
      RABBITMQ_HOST: rabbitmq
      QDRANT_HOST: qdrant
      ES_URIS: http://elasticsearch:9200
    depends_on:
      mysql:
        condition: service_healthy
      redis:
        condition: service_healthy
      rabbitmq:
        condition: service_healthy
    volumes:
      - app_uploads:/app/uploads
    mem_limit: 1024m
    networks: [tf-net]

  frontend:
    build:
      context: ../frontend
      dockerfile: Dockerfile
    container_name: tf-frontend
    profiles: ["app"]
    restart: unless-stopped
    ports:
      - "80:80"
    depends_on:
      - backend
    networks: [tf-net]
```

> **关于 IK 分词器**：在 `full` 环境下如需中文 `ik_max_word` 分词，建议编写一个极简 `docker/elasticsearch/Dockerfile`（`FROM elasticsearch:8.13.4` 并安装对应版本 `analysis-ik` 插件），或在无插件环境下先回退为 `standard` 分词并记录说明。

---

## 二、`docker/nginx/nginx.conf`（含 SSE 关闭缓冲与上传大小限制）

```nginx
server {
    listen 80;
    server_name _;
    client_max_body_size 25m;

    # Vue 3 SPA 静态资源
    location / {
        root /usr/share/nginx/html;
        index index.html;
        try_files $uri $uri/ /index.html;
    }

    # AI 流式对话 SSE 必须关闭缓冲与缓存
    location /api/v1/ai/chat/stream {
        proxy_pass http://backend:8080;
        proxy_http_version 1.1;
        proxy_set_header Connection "";
        proxy_set_header Host $host;
        proxy_set_header X-Real-IP $remote_addr;
        proxy_set_header X-Forwarded-For $proxy_add_x_forwarded_for;
        proxy_buffering off;
        proxy_cache off;
        chunked_transfer_encoding on;
        proxy_read_timeout 180s;
    }

    # 常规 REST API
    location /api/ {
        proxy_pass http://backend:8080;
        proxy_set_header Host $host;
        proxy_set_header X-Real-IP $remote_addr;
        proxy_set_header X-Forwarded-For $proxy_add_x_forwarded_for;
        proxy_read_timeout 60s;
    }

    # Swagger UI（生产环境可按需限制内网 IP）
    location ~ ^/(swagger-ui|v3/api-docs) {
        proxy_pass http://backend:8080;
        proxy_set_header Host $host;
    }
}
```

---

## 三、`backend/Dockerfile` 与 `frontend/Dockerfile`

### `backend/Dockerfile`

```dockerfile
FROM maven:3.9-eclipse-temurin-21 AS builder
WORKDIR /build
COPY pom.xml .
RUN mvn -B -q dependency:go-offline
COPY src ./src
RUN mvn -B -DskipTests clean package

FROM eclipse-temurin:21-jre-alpine
WORKDIR /app
RUN mkdir -p /app/uploads
COPY --from=builder /build/target/*.jar app.jar
ENV JAVA_OPTS="-Xms256m -Xmx512m -XX:+UseG1GC"
EXPOSE 8080
ENTRYPOINT ["sh", "-c", "java $JAVA_OPTS -jar app.jar"]
```

### `frontend/Dockerfile`

```dockerfile
FROM node:20-alpine AS builder
WORKDIR /build
COPY package*.json ./
RUN npm ci
COPY . .
RUN npm run build

FROM nginx:1.27-alpine
COPY --from=builder /build/dist /usr/share/nginx/html
EXPOSE 80
```

---

## 四、`backend/src/main/resources/application.yml`

```yaml
server:
  port: ${SERVER_PORT:8080}

spring:
  application:
    name: techflow-backend
  profiles:
    active: ${SPRING_PROFILES_ACTIVE:dev}
  servlet:
    multipart:
      max-file-size: ${MAX_UPLOAD_MB:20}MB
      max-request-size: ${MAX_UPLOAD_MB:20}MB
  datasource:
    url: jdbc:mysql://${MYSQL_HOST:localhost}:${MYSQL_PORT:3306}/${MYSQL_DATABASE:techflow}?useUnicode=true&characterEncoding=utf8&serverTimezone=Asia/Shanghai&allowPublicKeyRetrieval=true&useSSL=false
    username: ${MYSQL_USER:techflow}
    password: ${MYSQL_PASSWORD:techflow123}
    driver-class-name: com.mysql.cj.jdbc.Driver
    hikari:
      maximum-pool-size: 20
      minimum-idle: 5
  data:
    redis:
      host: ${REDIS_HOST:localhost}
      port: ${REDIS_PORT:6379}
      password: ${REDIS_PASSWORD:}
      timeout: 3000ms
  rabbitmq:
    host: ${RABBITMQ_HOST:localhost}
    port: ${RABBITMQ_PORT:5672}
    username: ${RABBITMQ_USER:techflow}
    password: ${RABBITMQ_PASSWORD:techflow123}
    publisher-confirm-type: correlated
    publisher-returns: true
    listener:
      simple:
        acknowledge-mode: manual
        prefetch: 10
        retry:
          enabled: false # 由消费者代码显式控制退避重试与死信队列
  elasticsearch:
    uris: ${ES_URIS:http://localhost:9200}
  ai:
    openai:
      base-url: ${LLM_BASE_URL:https://api.openai.com}
      api-key: ${LLM_API_KEY:placeholder}
      chat:
        options:
          model: ${LLM_CHAT_MODEL:gpt-4o-mini}
          temperature: 0.3
      embedding:
        base-url: ${EMBEDDING_BASE_URL:https://api.openai.com}
        api-key: ${EMBEDDING_API_KEY:placeholder}
        options:
          model: ${EMBEDDING_MODEL:text-embedding-3-small}
    vectorstore:
      qdrant:
        host: ${QDRANT_HOST:localhost}
        port: ${QDRANT_PORT:6334}
        api-key: ${QDRANT_API_KEY:}
        collection-name: ${QDRANT_COLLECTION:techflow_kb_chunks}
        initialize-schema: true

mybatis-plus:
  mapper-locations: classpath*:/mapper/**/*.xml
  configuration:
    map-underscore-to-camel-case: true
  global-config:
    db-config:
      logic-delete-field: deleted
      logic-delete-value: 1
      logic-not-delete-value: 0

techflow:
  jwt:
    secret: ${JWT_SECRET:replace_with_at_least_32_bytes_random_secret_key}
    access-ttl-seconds: ${JWT_ACCESS_TTL_SECONDS:7200}
    refresh-ttl-seconds: ${JWT_REFRESH_TTL_SECONDS:604800}
  cache:
    l1-enabled: true
    article-ttl-seconds: 1800
    article-ttl-jitter-seconds: 300
    null-ttl-seconds: 120
  search:
    engine: ${SEARCH_ENGINE:mysql} # mysql | es
  storage:
    upload-dir: ${UPLOAD_DIR:./uploads}
    max-upload-mb: ${MAX_UPLOAD_MB:20}
  init-admin:
    username: ${INIT_ADMIN_USERNAME:admin}
    password: ${INIT_ADMIN_PASSWORD:AdminChangeMe123!}
  ai:
    agent-max-steps: 4
    rag-top-k: 5

springdoc:
  api-docs:
    path: /v3/api-docs
  swagger-ui:
    path: /swagger-ui.html
```

---

## 五、两个 Redis Lua 脚本源码

### 1. `backend/src/main/resources/lua/claim_quota.lua`

```lua
-- KEYS[1]: tf:campaign:stock:{campaignId}
-- KEYS[2]: tf:campaign:users:{campaignId}
-- ARGV[1]: userId
-- 返回: 1=抢领成功, 0=库存不足, -1=用户已领取

if redis.call('SISMEMBER', KEYS[2], ARGV[1]) == 1 then
    return -1
end

local stockRaw = redis.call('GET', KEYS[1])
if not stockRaw then
    return 0
end

local stock = tonumber(stockRaw)
if not stock or stock <= 0 then
    return 0
end

redis.call('DECR', KEYS[1])
redis.call('SADD', KEYS[2], ARGV[1])
return 1
```

### 2. `backend/src/main/resources/lua/sliding_window_rate_limit.lua`

```lua
-- KEYS[1]: tf:ratelimit:{scope}:{identifier}
-- ARGV[1]: currentTimeMillis
-- ARGV[2]: windowMillis
-- ARGV[3]: limitCount
-- ARGV[4]: uniqueMember (e.g. timestamp + random)
-- 返回: 1=放行, 0=限流拦截

local now = tonumber(ARGV[1])
local window = tonumber(ARGV[2])
local limit = tonumber(ARGV[3])
local minScore = now - window

redis.call('ZREMRANGEBYSCORE', KEYS[1], 0, minScore)
local currentCount = redis.call('ZCARD', KEYS[1])

if currentCount >= limit then
    return 0
end

redis.call('ZADD', KEYS[1], now, ARGV[4])
redis.call('PEXPIRE', KEYS[1], window + 1000)
return 1
```
