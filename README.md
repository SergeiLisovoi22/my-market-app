# My Market App — Sprint 8

Продолжение принятого Sprint 7: Java 21, Gradle 8.8, Spring Boot 3.3, WebFlux, Thymeleaf, R2DBC/H2, Redis и OpenAPI. В Sprint 8 добавлены аутентификация покупателей и OAuth2 Client Credentials между приложениями.

## Архитектура

- `market-app`: публичный каталог, form login, индивидуальные корзины/заказы, CSV-импорт, Redis cache-aside, сгенерированный WebClient.
- `payment-service`: реактивный OAuth2 Resource Server, индивидуальные счета, атомарное списание.
- `openapi/payments.yaml`: общий контракт (версия 2.0.0). Gradle генерирует клиент и серверный контроллер с delegate API. Генерируемый код находится в `build/generated/openapi` и не коммитится.
- `keycloak/market-realm.json`: импортируемый realm `market`, confidential client `market-app` (только service account / client credentials), resource audience `payment-service`.
- `compose.yaml`: четыре контейнера — market, payment, redis, keycloak.

```mermaid
sequenceDiagram
    actor Buyer as Покупатель
    participant Market as Market App
    participant DB as H2
    participant KC as Keycloak
    participant Pay as Payment Service
    Buyer->>Market: POST /login + CSRF
    Market->>DB: Поиск пользователя, BCrypt
    Market-->>Buyer: SESSION cookie
    Buyer->>Market: GET /cart/items
    Market->>DB: Корзина текущего пользователя
    Market->>KC: client_credentials (при отсутствии действующего токена)
    KC-->>Market: Access token (JWT)
    Market->>Pay: GET /balance?accountId=alice + Bearer JWT
    Pay->>KC: JWKS (при необходимости)
    Pay-->>Market: Баланс alice
    Market-->>Buyer: Корзина и доступность покупки
```

Пользовательская WebSession и OAuth2 access token приложения — разные механизмы. Логин покупателя не передается в Keycloak для аутентификации. Market App получает сервисный токен через Spring Security `AuthorizedClientServiceReactiveOAuth2AuthorizedClientManager` и добавляет Bearer к запросам сгенерированного клиента. Payment Service проверяет подпись, срок действия, issuer, audience `payment-service` и `azp=market-app`. Запросы без валидного JWT получают 401, запросы с токеном другого клиента (при корректной аудитории) — 403. JWT не отправляется в браузер.

## Сборка и тестирование

Нужны JDK 21, Docker Desktop (Linux containers), доступ к Gradle/Maven при первой сборке. Команды из корня репозитория:

```powershell
.\gradlew.bat clean test
.\gradlew.bat :market-app:bootJar :payment-service:bootJar
```

Linux/macOS: `./gradlew clean test`, `./gradlew :market-app:bootJar :payment-service:bootJar`. Отдельная генерация: `:market-app:openApiGenerate :payment-service:openApiGenerate`. `build` собирает и тестирует оба модуля. Отчеты: `<module>/build/reports/tests/test/index.html`.

Интеграционные тесты магазина используют настоящий Redis в Testcontainers, реальные HTTP-запросы к MockWebServer (OAuth2 token endpoint проверяет client credentials, платежные запросы проверяют Bearer и accountId). Проверяются реальные вход и выход через форму, CSRF, недоступность приватных страниц и действий для анонимного пользователя, HTML, изоляция корзин/заказов/балансов, попытка подменить логин и открыть чужой заказ. Сохранены сценарии Sprint 6–7: поиск, пагинация, корзина, покупка, CSV, Redis TTL и инвалидация, пакетные чтения, отказ и недоступность платежей. В тестах платежного сервиса используется подписанный RSA JWT и локальный JWKS endpoint; проверяются подпись, срок действия, issuer, audience, клиент, независимость счетов и конкурентное списание. Для автоматических тестов отдельный Keycloak не нужен; реальное взаимодействие с Keycloak проверяется при запуске Compose.

## Запуск через Docker Compose

После сборки JAR:

```powershell
docker compose up --build -d
docker compose ps
docker compose logs -f keycloak
```

Дождитесь сообщения Keycloak о запуске (первый запуск может занять несколько десятков секунд). `Ctrl+C` прекращает просмотр логов, не останавливая контейнеры. Проверка готовности:

```powershell
Invoke-RestMethod 'http://localhost:8082/realms/market/.well-known/openid-configuration'
```

- Витрина: http://localhost:8080/items
- Вход: http://localhost:8080/login
- Payment Service: http://localhost:8081/balance?accountId=alice (без токена — HTTP 401)
- Keycloak: http://localhost:8082 (админ: `admin` / `admin-local-demo`, только локальный dev-режим)
- Redis: localhost:6379 (loopback).

Keycloak использует внешний issuer `http://localhost:8082/realms/market`, внутренние token/JWKS URL в Compose — `http://keycloak:8080/realms/market/...`. Поэтому проверка issuer не отключается даже внутри Docker-сети. Realm импортируется при первом запуске контейнера. Если нужно заново импортировать измененный realm, пересоздайте контейнер Keycloak (в текущей учебной конфигурации данные Keycloak не вынесены в постоянный volume).

Остановка: `docker compose down`. После изменения кода пересоберите JAR и выполните `docker compose up --build -d`.

## Локальный запуск приложений без их контейнеров

```powershell
docker compose up -d redis keycloak
# Дождитесь готовности Keycloak (см. выше).
.\gradlew.bat :payment-service:bootRun
# В другом терминале:
.\gradlew.bat :market-app:bootRun
```

Или `java -jar payment-service/build/libs/payment-service.jar` и в другом терминале `java -jar market-app/build/libs/market-app.jar`. Локальные настройки используют `localhost`, Compose переопределяет адреса инфраструктуры. Не запускайте одновременно контейнеры и локальные приложения на одних портах.

## Использование и ручная проверка

В БД заранее созданы две учебные учетные записи (пароли хранятся как BCrypt-хеши):

| Логин | Пароль |
|---|---|
| alice | alice-pass |
| bob | bob-pass |

1. Откройте `/items` без входа: доступны каталог, поиск, сортировка, карточки и изображения. Кнопки изменения корзины, заказы, импорт и покупка скрыты. Прямой GET `/cart/items` перенаправляет на вход, POST без CSRF отклоняется.
2. Войдите как alice, добавьте мяч за 1800 рублей, откройте корзину. Начальный баланс 100000 рублей. Купите товар: заказ создается, корзина очищается, баланс alice становится 98200.
3. Выйдите (POST `/logout` с CSRF, инвалидируется WebSession и удаляется SESSION cookie). Войдите как bob: корзина и история пустые, баланс 100000. Попытка открыть URL заказа alice возвращает 404. Можно добавить тот же товар независимо от alice.
4. Остановите платежи `docker compose stop payment`: при непустой корзине кнопка покупки недоступна, отображается сообщение. Восстановите `docker compose start payment` (балансы в памяти сбросятся).
5. Для проверки нехватки средств: `$env:PAYMENT_INITIAL_BALANCE = "100"`, затем `docker compose up -d --no-deps --force-recreate payment`. Товар дороже 100 рублей купить нельзя. Восстановление: `Remove-Item Env:PAYMENT_INITIAL_BALANCE` и повторное пересоздание payment.
6. Импорт CSV: `/admin/items/import` после входа. Пример в `samples/`. Формат UTF-8: `title;description;price;imgPath`, лимит 5 MiB. CSRF проверяется также для multipart. При ошибке в строке импорт откатывается; успешный импорт инвалидирует кеш.

### Проверка OAuth2 из PowerShell

```powershell
# Без токена: 401
curl.exe -i 'http://localhost:8081/balance?accountId=alice'

# Получение сервисного токена (только для локального учебного окружения).
$token = (Invoke-RestMethod -Method Post `
  -Uri 'http://localhost:8082/realms/market/protocol/openid-connect/token' `
  -ContentType 'application/x-www-form-urlencoded' `
  -Body @{grant_type='client_credentials'; client_id='market-app'; client_secret='market-local-demo-secret'}).access_token
Invoke-RestMethod 'http://localhost:8081/balance?accountId=alice' -Headers @{Authorization="Bearer $token"}
Invoke-RestMethod 'http://localhost:8081/balance?accountId=bob' -Headers @{Authorization="Bearer $token"}
```

Контракт: `GET /balance?accountId=alice`, `POST /payments` с JSON `{"accountId":"alice","amount":1800}`. Оба требуют сервисного JWT. Ответ платежа `{"approved":true,"balance":98200}`; при нехватке средств `approved=false`, баланс не меняется. Не используйте POST для проверки, если не хотите изменить баланс.

### Redis

```powershell
docker compose exec redis redis-cli PING
docker compose exec redis redis-cli --scan
```

Кешируются карточки и страницы каталога (ключ включает поиск, сортировку, размер и offset), TTL по умолчанию 2 минуты. Корзины, количества, заказы и балансы в Redis не кешируются. При недоступности Redis читаем БД. Корзина читает товары одним MGET и пакетно загружает недостающие. После импорта меняется namespace кеша, старые ключи истекают по TTL. При покупке цены читаются из БД.

## Модель данных и безопасность

`app_users(username, password_hash)` — неизменяемые логины, заранее загруженные в H2. `cart_lines` имеет FK на пользователя и уникальность `(username, item_id)`. `purchase_orders` имеет FK на пользователя, `order_lines` хранит снимки купленных товаров. Все операции корзины/заказов фильтруются по имени из контекста Spring Security, не из HTTP-параметров. Чужой заказ не раскрывается (404). При изменении корзины и покупке блокируется строка конкретного пользователя (`SELECT ... FOR UPDATE`) внутри реактивной транзакции. При отказе платежа локальные изменения откатываются. Платежный сервис доверяет идентификатору счета только от авторизованного приложения, а не от браузера. Каждый счет имеет свой `AtomicLong` и создается при первом обращении.

Настройки: `PAYMENT_INITIAL_BALANCE`, `PAYMENT_BASE_URL`, `PAYMENT_TIMEOUT` (по умолчанию PT5S), `REDIS_HOST`, `REDIS_PORT`, `CATALOG_CACHE_TTL`, `OAUTH_TOKEN_URI`, `OAUTH_ISSUER_URI`, `OAUTH_JWKS_URI`, `PAYMENT_CLIENT_SECRET`. Для смены demo client secret измените и realm Keycloak. Все значения паролей/секретов в репозитории — заведомо публичные учебные примеры; не использовать в реальной среде. Keycloak start-dev, HTTP и in-memory H2/балансы подходят только для задания; production потребует TLS, внешнего управления секретами, постоянного хранения, ограничения клиентских прав и миграций БД. При перезапуске приложений данные в памяти сбрасываются. Учетные записи фиксированы, регистрации нет.

Ограничения, сохраненные из Sprint 7: локальная транзакция не является распределенной; при потере ответа после списания или ошибке commit возможна рассинхронизация, поэтому автоматических повторов платежа нет. Дополнительная рекомендация ревьюера о подтверждении изменившейся цены отложена: покупка по-прежнему использует актуальную цену БД, которая может отличаться от показанной в кеше.
