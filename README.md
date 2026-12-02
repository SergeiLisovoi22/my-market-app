# My Market App — Sprint 7

Продолжение Sprint 6: реактивная витрина интернет-магазина на Java 21, Spring Boot 3.3, WebFlux, Thymeleaf и R2DBC (H2). В Sprint 7 добавлены Redis cache-aside, отдельный сервис платежей и генерация клиентского/серверного кода по OpenAPI.

## Структура

- `market-app` — витрина, корзина, оформление и история заказов, CSV-импорт, клиент платежей, кеш.
- `payment-service` — отдельное приложение WebFlux, баланс и списание средств.
- `openapi/payments.yaml` — общий контракт OpenAPI 3.0.3. Gradle генерирует WebClient-клиент в `market-app/build/generated/openapi`, контроллер с delegate API — в `payment-service/build/generated/openapi`. Генерируемые файлы не коммитятся. Реализация бизнес-операций — `PaymentOperations` / `BalanceService`.
- `compose.yaml` — витрина, платежи и Redis.

## Сборка и тестирование

Нужны JDK 21, Docker (например, Docker Desktop с Linux containers) и доступ к репозиториям Gradle/Maven при первой сборке. Redis для интеграционных тестов автоматически создаётся Testcontainers на случайном порту; запущенные вручную Redis или платежи не нужны. Docker должен быть запущен до выполнения тестов.

Windows PowerShell (из корня репозитория):

```powershell
.\gradlew.bat clean test
.\gradlew.bat :market-app:bootJar :payment-service:bootJar
```

Linux/macOS:

```bash
./gradlew clean test
./gradlew :market-app:bootJar :payment-service:bootJar
```

`build` собирает оба подпроекта и запускает их проверки. Для отдельной генерации: `:market-app:openApiGenerate :payment-service:openApiGenerate`. Отчёты: `<module>/build/reports/tests/test/index.html`.

Тесты магазина: сценарии предыдущего спринта (каталог, пагинация, корзина, заказы, CSV, кодирование URL, ограничения БД), реальные Redis cache hit/miss и TTL, инвалидация после импорта, пакетная загрузка, fallback на БД при сбое Redis, реальные HTTP-запросы сгенерированным клиентом к MockWebServer (успешная оплата, отказ и недоступность; точные суммы и откат заказа). Полные контексты магазина используют общую тестовую инфраструктуру. В сервисе платежей проверяются HTTP-контракт, списание/отказ, валидация и конкурентные операции.

## Запуск через Docker Compose

После сборки JAR:

```bash
docker compose up --build -d
docker compose ps
docker compose logs -f market payment
```

- Витрина: http://localhost:8080/items
- Баланс: http://localhost:8081/balance
- Redis: localhost:6379 (порт опубликован только на loopback).

Остановка: `docker compose down`. Для повторного запуска после изменения исходников сначала пересоберите JAR и используйте `docker compose up --build -d`.

## Запуск локально без контейнеров приложений

В трёх терминалах (первый для Redis, остальные для Java-приложений):

```powershell
docker compose up -d redis
.\gradlew.bat :payment-service:bootRun
# В другом терминале:
.\gradlew.bat :market-app:bootRun
```

Linux/macOS — замените `.\gradlew.bat` на `./gradlew`. Можно также выполнить `java -jar payment-service/build/libs/payment-service.jar` и в другом терминале `java -jar market-app/build/libs/market-app.jar`.

Ручной запуск контейнеров (альтернатива Compose, после сборки JAR):

```bash
docker network create market-net
docker build -t market-app:sprint7 market-app
docker build -t payment-service:sprint7 payment-service
docker run -d --name market-redis --network market-net redis:7.4-alpine
docker run -d --name market-payment --network market-net -p 8081:8081 payment-service:sprint7
docker run -d --name market-web --network market-net -p 8080:8080 -e REDIS_HOST=market-redis -e PAYMENT_BASE_URL=http://market-payment:8081 market-app:sprint7
```

Остановка и удаление ручных контейнеров: `docker rm -f market-web market-payment market-redis`, затем `docker network rm market-net`. Не запускайте одновременно ручные контейнеры и Compose на одних портах.

## Использование

Откройте `/items`, выберите товары, меняйте количество в каталоге/карточке/корзине. Поддерживаются поиск по названию и описанию, сортировка, размеры страниц 2, 5, 10, 20, 50, 100. В корзине отображается сумма и доступный баланс. Если баланс достаточен, кнопка «Купить» активна. После успешного платежа создаётся заказ, корзина очищается, открывается страница заказа. История доступна по `/orders`.

Импорт CSV: `/admin/items/import`, пример `samples/`. Формат UTF-8, разделитель `;`, заголовок `title;description;price;imgPath`. Лимит 5 MiB. При ошибке в любой строке данные не сохраняются.

### API платежей

Суммы — целые рубли (`int64`, неотрицательные). Оба endpoint реактивные, JSON. Начальный баланс по умолчанию 100000 рублей. Пример PowerShell (POST действительно списывает средства):

```powershell
Invoke-RestMethod http://localhost:8081/balance
Invoke-RestMethod http://localhost:8081/payments -Method Post -ContentType 'application/json' -Body '{"amount":1200}'
```

`GET /balance` → `{"balance":100000}`. `POST /payments` с `{"amount":1200}` → `{"approved":true,"balance":98800}`. При недостатке средств возвращается `200` с `approved:false` и неизменным балансом; отрицательная или отсутствующая сумма — `400`. Нулевая сумма разрешена (цена бесплатного товара допустима в существующей модели). Атомарный compare-and-set не позволяет конкурирующим платежам увести баланс в минус.

При отказе платежа покупка откатывается, HTTP `/buy` возвращает 409. При недоступности/невалидном ответе/таймауте платежного сервиса — 503. В корзине отображается сообщение и кнопка disabled. Проверка при POST обязательна независимо от состояния кнопки. Проверка недоступности через Compose: добавить товар, `docker compose stop payment`, обновить корзину, затем `docker compose start payment` и снова обновить.

### Кеширование

`CatalogCache` использует реактивный Redis (`ReactiveStringRedisTemplate`), JSON и cache-aside. Ключ страницы содержит поиск (SHA-256), сортировку, размер и смещение; значение — список товаров и общее количество подходящих товаров. Отдельные ключи хранят карточки. Кеш корзины содержит только данные товаров, а количество берётся из H2. Для корзины MGET + один пакетный SELECT для промахов, без N+1. TTL по умолчанию 2 минуты. После успешного импорта меняется пространство имён: старые ключи больше не читаются и исчезают по TTL. Новый namespace при запуске защищает от данных старой in-memory H2. При недоступности Redis читаем из БД (не кешируем ошибки БД). Поиск и сортировка при cache miss выполняются в SQL, как в Sprint 6.

Пример наблюдения:

```bash
docker compose exec redis redis-cli --scan --pattern 'market:catalog:*'
```

Для выбранного ключа можно выполнить `docker compose exec redis redis-cli TTL <key>`. После повторной загрузки одной и той же страницы TTL не должен сбрасываться. Импорт делает предыдущие ключи недоступными для новых чтений; они физически истекают по TTL. Не используется глобальный FLUSHDB.

### Настройки и ограничения учебной реализации

| Переменная среды | По умолчанию |
| --- | --- |
| `REDIS_HOST` / `REDIS_PORT` | `localhost` / `6379` |
| `CATALOG_CACHE_TTL` | `PT2M` |
| `PAYMENT_BASE_URL` | `http://localhost:8081` |
| `PAYMENT_TIMEOUT` | `PT2S` |
| `PAYMENT_INITIAL_BALANCE` | `100000` |

Compose задаёт внутренние адреса сервисов. Для низкого баланса используйте `$env:PAYMENT_INITIAL_BALANCE='100'; docker compose up -d --force-recreate payment` в PowerShell; удалите переменную и пересоздайте сервис для возврата к умолчанию.

H2 и баланс — в памяти; перезапуски сбрасывают состояние соответствующего приложения. Один экземпляр приложения и один учебный общий счёт, без авторизации/реальных платежей. Инвалидация namespace локальная для экземпляра магазина. При изменении корзины и оформлении заказа используются актуальные цены БД и прежняя блокировка строки корзины. Заказ, позиции и очистка корзины выполняются в одной R2DBC-транзакции; удалённое списание выполняется последней операцией до commit, отказ откатывает локальные записи. HTTP-вызов не входит в ACID-транзакцию: успешное списание с последующим сбоем локального commit или потерянный ответ могут нарушить согласованность. Автоматического retry списания нет. Для production потребовались бы устойчивые идентификаторы операций, идемпотентность, журнал платежей и компенсация/сверка (например, Saga); это не реализовано в учебной эмуляции.
