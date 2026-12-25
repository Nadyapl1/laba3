# Внутренние закупки — REST API (вариант 24)

Учебный backend для автоматизации внутренних закупок организации. Приложение
покрывает путь от потребности сотрудника до исполнения закупочного заказа:
заявка на закупку → допуск поставщика → коммерческие предложения → выбор
победителя и заказ → подтверждение, поставка или отмена.

## Стек и запуск

- Java 17, Spring Boot 4.0.9, Maven;
- Spring Web (REST), Spring Security + JWT, Spring Data JPA, Hibernate;
- PostgreSQL, HTTPS на порту `8443`.

Перед запуском задайте переменные окружения (или положите их в `.env` в корне
проекта — файл подключается через `optional:file:.env[.properties]`):

```properties
DB_URL=jdbc:postgresql://localhost:5432/your_database
DB_USERNAME=your_db_user
DB_PASSWORD=your_db_password
JWT_SECRET=<Base64-строка, после декодирования не короче 32 байт>
KEYSTORE_PASSWORD=<пароль от certificates/server-keystore.p12>
JWT_ACCESS_EXPIRATION=900000
JWT_REFRESH_EXPIRATION=604800000
```

Запуск из IDE или из терминала:

```bash
mvn spring-boot:run
# либо
mvn -DskipTests package
java -jar target/laba-1-0.0.1-SNAPSHOT.jar
```

Схема создаётся/обновляется Hibernate (`spring.jpa.hibernate.ddl-auto=update`).
В проекте используются внешние ключи, `NOT NULL`, уникальность `users.email` и
денежные поля `NUMERIC(12,2)`.

### Первый администратор и авторизация

Публичный `POST /api/auth/register` создаёт только пользователя с ролью `USER`,
а управление справочниками и пользователями доступно `MANAGER`/`ADMIN`.
Для чистой базы один раз создайте администратора:

1. `POST /api/auth/register` с телом
   `{"name":"Администратор","email":"admin@example.com","password":"Admin123!"}`.
2. В PostgreSQL выполните
   `UPDATE users SET role = 'ADMIN' WHERE email = 'admin@example.com';`.
3. Войдите через `POST /api/auth/login` и передавайте полученный `accessToken`
   в заголовке `Authorization: Bearer <accessToken>`.

Готовый сценарий запросов — в файле [requests.http](requests.http). Он
рассчитан на чистую базу и выполняется сверху вниз в HTTP-клиенте IntelliJ IDEA.
Для самоподписанного сертификата разрешите его в настройках HTTP-клиента.
Пароли из коллекции (`Admin123!`, `Buyer123!`) — только демонстрационные.

## Предметная модель

| Сущность | Поля | Смысл и связи |
|---|---|---|
| `User` | `id`, `name`, `email`, `password`, `role`, `enabled` | Пользователь системы (`USER`, `MANAGER`, `ADMIN`). Автор заявок. `email` уникален, `password` хранится в виде BCrypt-хэша и не возвращается в JSON. |
| `PurchaseRequest` | `id`, `authorId`, `description`, `maxAmount`, `status` | Заявка на закупку. Автор — пользователь `authorId` (`purchase_requests.author_id → users.id`). Предельная сумма — `maxAmount`. |
| `Supplier` | `id`, `name`, `category`, `approved` | Поставщик: название, категория поставок, признак допуска `approved`. |
| `CommercialOffer` | `id`, `purchaseRequestId`, `supplierId`, `price`, `deliveryDays`, `validUntil` | Коммерческое предложение по заявке от поставщика: цена, срок поставки в днях, срок действия. Внешние ключи на заявку и поставщика. |
| `PurchaseOrder` | `id`, `purchaseRequestId`, `commercialOfferId`, `status`, `confirmedAt`, `deliveredAt`, `cancelledAt` | Закупочный заказ: заявка, выбранное предложение, статус исполнения и серверные отметки времени этапов. Внешние ключи на заявку и предложение. |

Связи: пользователь **1 → N** заявок; заявка **1 → N** предложений; поставщик
**1 → N** предложений; заявка **1 → N** заказов (активным может быть только
один, отменённые остаются в истории); предложение **1 → N** заказов.
Служебная таблица `user_sessions` хранит JWT-сессии (access/refresh-токены,
сроки, статус) и не входит в предметную модель закупок.

## REST API

Базовый URL: `https://localhost:8443`. Для каждой основной сущности доступны
пять CRUD-операций (для `users` — только `ADMIN`, для поставщиков, предложений
и заказов — `MANAGER`/`ADMIN`; свои заявки пользователь видит и меняет сам):

| Ресурс | Коллекция |
|---|---|
| Пользователи | `/api/users` |
| Поставщики | `/api/suppliers` |
| Заявки на закупку | `/api/purchase-requests` |
| Коммерческие предложения | `/api/commercial-offers` |
| Закупочные заказы | `/api/purchase-orders` |

`GET` коллекции/элемента — `200`, `POST` — `201` и созданный объект, `PATCH` —
`200` и обновлённый объект (меняются только переданные поля), `DELETE` — `204`.
Ошибки: `400` — неверные данные, `401` — нет/просрочен токен, `403` — нет прав,
`404` — объект не найден, `409` — бизнес-правило или состояние не позволяет
операцию. Текущее время и автора/статус при создании заявки устанавливает
сервер, значения из тела запроса для них игнорируются.

## Бизнес-операции

Все переходы статусов выполняются в сервисах в `@Transactional`: при ошибке
изменения откатываются, после успешной операции связанные данные остаются
согласованными. `PATCH` оставлен для CRUD; для допустимых переходов статусов
используйте операции ниже.

| № | Операция | Когда допустима | Результат | Затрагиваемые таблицы |
|---|---|---|---|---|
| 1 | `POST /api/purchase-requests/{id}/submit-for-approval` | заявка в `OPEN`, описание заполнено, сумма > 0; автор или `MANAGER`/`ADMIN` | заявка → `PENDING_APPROVAL` | `purchase_requests` |
| 2 | `POST /api/suppliers/{id}/approve` | поставщик ещё не допущен (`approved` не `true`) | поставщик → `approved = true` | `suppliers` |
| 3 | `POST /api/purchase-orders/accept-offer/{offerId}` | предложение не истекло (`validUntil` позже серверного времени), цена > 0 и ≤ суммы заявки, срок поставки > 0, поставщик допущен, заявка в `PENDING_APPROVAL`, у заявки нет активного заказа | создаётся заказ `CREATED`, заявка → `ACCEPTED` | `purchase_requests`, `purchase_orders` (проверяются `commercial_offers`, `suppliers`) |
| 4 | `POST /api/purchase-requests/{id}/select-best-offer` | заявка в `PENDING_APPROVAL`, нет активного заказа, есть хотя бы одно допустимое предложение | автоматически выбирается лучшее предложение (минимальная цена, при равенстве — меньший срок поставки, затем меньший `id`), создаётся заказ `CREATED`, заявка → `ACCEPTED` | `purchase_requests`, `purchase_orders` (проверяются `commercial_offers`, `suppliers`) |
| 5 | `POST /api/purchase-orders/{id}/confirm` | заказ в `CREATED`, заявка в `ACCEPTED`; `MANAGER`/`ADMIN` | заказ → `CONFIRMED`, заявка → `IN_PROGRESS`, `confirmedAt` = серверное время | `purchase_orders`, `purchase_requests` |
| 6 | `POST /api/purchase-orders/{id}/receive` | заказ в `CONFIRMED`, заявка в `IN_PROGRESS`; `MANAGER`/`ADMIN` | заказ → `DELIVERED`, заявка → `COMPLETED`, `deliveredAt` = серверное время | `purchase_orders`, `purchase_requests` |
| 7 | `POST /api/purchase-orders/{id}/cancel` | заказ в `CREATED` или `CONFIRMED`, заявка в `ACCEPTED` или `IN_PROGRESS`; `MANAGER`/`ADMIN` | заказ → `CANCELLED`, заявка возвращается в `OPEN`, `cancelledAt` = серверное время; заявку можно снова отправить на согласование и провести новый выбор | `purchase_orders`, `purchase_requests` |

Операции **3–7 затрагивают две таблицы и более** (создают заказ и меняют статус
заявки либо согласованно переводят два статуса). Операции 1–2 — тоже
законченные бизнес-действия, но над одной сущностью. Итого семь операций.

Жизненный цикл:

```text
Заявка:     OPEN ──submit──> PENDING_APPROVAL ──accept-offer / select-best-offer──> ACCEPTED
ACCEPTED ──confirm──> IN_PROGRESS ──receive──> COMPLETED
ACCEPTED / IN_PROGRESS ──cancel──> OPEN (можно подать заново)

Заказ:      CREATED ──confirm──> CONFIRMED ──receive──> DELIVERED
CREATED / CONFIRMED ──cancel──> CANCELLED
```

Примеры запретов: повторно одобрить поставщика — `409`; принять истёкшее
предложение или предложение поставщика без допуска — `409`; выбрать победителя
без подходящих предложений — `409`; получить заказ до подтверждения или
отменить уже доставленный — `409`. Отменённые заказы не блокируют повторный
выбор по заявке, а доставленные и завершённые — блокируют.

## Структура проекта

- `controller` — HTTP-маршруты, коды ответов, `@PreAuthorize`, `ResponseEntity`;
- `service` — бизнес-правила, расчёты и транзакционные операции;
- `repository` — доступ к PostgreSQL через Spring Data JPA;
- `model` — JPA-сущности и ограничения схемы;
- `security` — JWT-фильтр, выпуск/проверка токенов, проверка владельца заявки;
- `dto` — входные модели регистрации/входа и ответ с токенами.
