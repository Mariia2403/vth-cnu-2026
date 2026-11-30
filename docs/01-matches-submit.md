# 01 — POST /api/v1/matches/submit: Activity Diagram зі Swim Lanes

**Завдання:** Лабораторна №2, п. 1.1 (Лекція 4, слайди 20 і 33, Завдання 01)
**Автор:** Шендрик Марія, КН-23

Наскрізний процес фіксації результату матчу: від натискання кнопки у SPA до запису в `analytics_db`.
Діаграма побудована за реальним кодом `MatchController.submitMatch()`, `RosterServiceClient`, `RankCalculatorClient` і `RosterController`.

![Activity Diagram: POST /matches/submit](01-matches-submit.png)

## Доріжки (Swim Lanes)

| Доріжка | Відповідальність |
|---|---|
| Frontend SPA (Client) | Бере `_links.submit_match`, надсилає запит із Bearer-токеном, показує результат і робить Re-GET ростеру |
| match-analytics-service | Оркестратор: перевіряє токен і статус ростеру, викликає Rank, архівує ростер, зберігає матч, робить компенсацію |
| roster-service | Віддає ростер (HAL), перевіряє JWT, архівує / розархівовує ростер |
| rank-calculator-service | Обчислює `deltaRR` і `tierStatus` (stateless, без БД) |
| analytics_db | Таблиці `matches` і `match_players`, запис в одній транзакції |

## REST-виклики

| № | Хто → кому | Виклик | Навіщо |
|---|---|---|---|
| 1 | SPA → analytics | `POST /api/v1/matches/submit` | Відправка результату матчу |
| 2 | analytics → roster | `GET /api/v1/rosters/{id}` | Перевірка статусу ростеру (fail-fast) |
| 3 | analytics → rank | `POST /internal/v1/calculate-rating` | Розрахунок рейтингу |
| 4 | analytics → roster | `POST /api/v1/rosters/{id}/archive` | Архівація ростеру (до запису в БД) |
| 5 | analytics → roster | `POST /api/v1/rosters/{id}/unarchive` | **Компенсаційний відкат**, якщо запис у БД не вдався |
| 6 | SPA → roster | `GET /api/v1/rosters/{id}` | Re-GET: оновити стан і `_links` на екрані |

Виклики 2–5 мають `@Retryable(attempts = 3, delay = 1s, multiplier = 2.0)`: тимчасові збої мережі повторюються з експоненційною затримкою.

## Guard conditions (умови розгалуження)

| Умова | Результат |
|---|---|
| Немає заголовка `Authorization` або він не `Bearer …` | **401 Unauthorized** (перевіряє сам analytics) |
| Токен невалідний (roster-service повертає 401) | **400 Bad Request** — analytics перетворює помилку на «Could not verify roster status» |
| Ростер не знайдено (roster-service повертає 404) | **400 Bad Request** |
| `status == ARCHIVED` | **409 Conflict** — матч уже зафіксовано (захист від дубля) |
| `status == DRAFT` (не LOCKED) | **400 Bad Request** |
| `status == LOCKED` | Продовження процесу |
| `archive()` повертає 409 (паралельний запит встиг раніше) | **409 Conflict** |
| Помилка запису в БД | ROLLBACK → компенсація `unarchive` → **500 Internal Server Error** |
| Усе успішно | **200 OK** `{ matchId, deltaRR, tierStatus }` |

## Чому порядок саме такий (Saga з компенсацією)

`roster_db` і `analytics_db` — різні бази (Database per Service), тому одна спільна транзакція неможлива.
Сервіс спершу **архівує ростер**, а потім **зберігає матч**:
- якщо архівація не вдалась, у БД нічого не записано, тож відкатувати нічого;
- якщо не вдався запис у БД, виконується **компенсуюча дія** `unarchive`, щоб ростер не «застряг» в ARCHIVED без матчу.

Це спрощений варіант патерну **Saga** (послідовність локальних транзакцій із компенсаціями замість однієї розподіленої).

## Спостереження з коду

1. **403 у цьому потоці не виникає.** `GET /rosters/{id}` і `/archive` перевіряють лише наявність валідного Bearer-токена, але не роль капітана. 403 (`FORBIDDEN_NOT_CAPTAIN`) повертають інші дії ростеру (`lock`, `transferCaptain`).
2. **Невалідний токен дає 400, а не 401.** roster-service відповідає 401, але analytics загортає будь-яку помилку (крім 404) у 400. Семантично точніше було б прокидати 401 далі.
3. **`unarchive` повертає ростер у DRAFT, а не в LOCKED.** Після компенсації капітан має знову зафіксувати склад (Lock-In) перед повторною відправкою.
4. **Збій rank-calculator після 3 спроб** не перехоплюється в контролері, тож клієнт отримує помилку 5xx. Компенсація не потрібна, бо ростер ще не заархівовано.

## Код діаграми (PlantUML)

```plantuml
@startuml 01-matches-submit
title POST /api/v1/matches/submit — Activity Diagram (Swim Lanes)
skinparam defaultFontName Arial
skinparam ActivityBackgroundColor #FDFDFD
skinparam ActivityBorderColor #555555
skinparam SwimlaneTitleFontStyle bold

|Frontend SPA (Client)|
start
:Капітан натискає **Submit Match**;
:Бере **_links.submit_match** з ростеру
(HATEOAS: URL і метод дає бекенд);
:POST /api/v1/matches/submit
Authorization: Bearer <token>
{ rosterId, playerId, mapName, isWin, ... };

|match-analytics-service|
if ([Authorization є і починається з "Bearer "?]) then (ні)
  :**401 Unauthorized**
  "Missing or invalid Bearer token";
  end
else (так)
endif

:GET /api/v1/rosters/{id}
(RosterServiceClient, @Retryable 3x);

|roster-service|
if ([JWT-фільтр: токен валідний?]) then (ні)
  :401 INVALID_TOKEN;
  |match-analytics-service|
  :**400 Bad Request**
  "Could not verify roster status";
  end
else (так)
endif
|roster-service|
if ([ростер знайдено?]) then (ні)
  :404 ROSTER_NOT_FOUND;
  |match-analytics-service|
  :**400 Bad Request**
  "Roster not found";
  end
else (так)
  |roster-service|
  :200 OK + HAL-ростер { status, _links };
endif

|match-analytics-service|
if ([status == ARCHIVED?]) then (так)
  :**409 Conflict**
  "Match already submitted";
  end
elseif ([status != LOCKED?
(DRAFT)]) then (так)
  :**400 Bad Request**
  "Roster must be LOCKED";
  end
else (LOCKED)
endif

:matchId = UUID.randomUUID();
:POST /internal/v1/calculate-rating
(RankCalculatorClient, @Retryable 3x);

|rank-calculator-service|
:RatingPolicy рахує **deltaRR**
та **tierStatus**;
:200 OK { deltaRR, tierStatus };

|match-analytics-service|
:POST /api/v1/rosters/{id}/archive;

|roster-service|
if ([Roster.archive(): уже ARCHIVED?]) then (так)
  :409 ROSTER_ALREADY_ARCHIVED;
  |match-analytics-service|
  :**409 Conflict**
  "Match already submitted";
  end
else (ні)
  |roster-service|
  :status = ARCHIVED, save → 204;
endif

|match-analytics-service|
:BEGIN транзакції (jdbi.useTransaction);

|analytics_db|
:INSERT INTO matches;
:INSERT INTO match_players
(deltaRR, tierStatus);

if ([запис успішний?]) then (ні)
  :ROLLBACK;
  |match-analytics-service|
  :**Компенсація (Saga):**
  POST /api/v1/rosters/{id}/unarchive;
  |roster-service|
  :status: ARCHIVED → DRAFT → 204;
  |match-analytics-service|
  :**500 Internal Server Error**
  "Failed to persist match";
  end
else (так)
  |analytics_db|
  :COMMIT;
endif

|match-analytics-service|
:**200 OK**
{ matchId, deltaRR, tierStatus };

|Frontend SPA (Client)|
:renderMatchResult(data);
:loadRoster() — Re-GET ростеру
(тепер ARCHIVED, _links оновлені);
stop

@enduml
```
