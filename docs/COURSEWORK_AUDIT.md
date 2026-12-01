# Аудит исходного проекта и дополнения

Источники — доступные публичные файлы в ветке main, просмотренные через GitHub/raw, без использования корневого README. Это статический аудит, не полный checkout единого SHA. Версии отдельных кэшированных файлов могут различаться. Никакие удалённые изменения не внесены.

## Подтверждённые наблюдения

| Приоритет | Место | Что обнаружено | Действие / рекомендация |
|---|---|---|---|
| Высокий | `backend/Dockerfile` | `mvn clean package -DskipTests`: сборка JAR сама по себе не запускает тесты | Дополнение запускает тесты отдельно до финального развёртывания |
| Высокий | `docker-compose.yml` | В базовой конфигурации нет сервисов тестов; frontend не имеет healthcheck | QA Compose содержит тестовые сервисы, backend/frontend healthchecks, скрипт дополнительно проверяет HTTP frontend |
| Высокий (риск) | `FlightService.syncAndGetFlight`, `FlightRepository.findForUpdate` | PESSIMISTIC_WRITE и транзакция открываются до вызова поставщика. Для одного активного рейса запросы сериализуются, а сетевой таймаут удерживает блокировку. Даже cache hit выполняет сервисный путь сохранения | Проверить p95 под нагрузкой; затем разделить получение внешних данных и короткую транзакцию обновления. Не убирать блокировку без защиты от lost update |
| Высокий (риск) | `FlightService` ветка нового рейса | SELECT FOR UPDATE не блокирует отсутствующую строку. Два первых запроса могут одновременно попытаться вставить одну пару номер/дата | Проверить холодный параллельный поиск на отдельной БД; при воспроизведении реализовать атомарный upsert или retry в отдельной транзакции. Не утверждаем, что ошибка уже воспроизведена |
| Высокий для публичного развёртывания | `docker-compose.yml`, `RedisConfig` | Redis и PostgreSQL опубликованы на хосте; пароль БД по умолчанию; Redis serializer использует разрешающий типы LaissezFaireSubTypeValidator | Для публичной среды не публиковать внутренние порты, ограничить доступ, заменить пароль и типизацию на allowlist; QA stack не публикует порты и не использует реальные секреты |
| Средний | `AviationApiClient.fetchActiveFlights` | Ошибки поставщика и отсутствие ключа могут возвращать пустой список с HTTP 200 контроллера | Отличать пустой успешный результат от деградации/ошибки; согласовать контракт frontend |
| Средний | `FlightService` | Терминальные статусы LANDED/CANCELLED возвращаются из БД без повторной синхронизации; возможные поздние корректировки не обновятся | Проверить требуемую политику финализации; при необходимости редкий refresh |
| Средний | `FlightFilters` и `AviationApiClient.normalizeFlightCode` | Правила нормализации различаются: сервис отвергает внутренние пробелы, клиент их удаляет | Согласовать один публичный контракт; добавленный unit-тест закрепляет текущее поведение сервиса, не меняет его |
| Средний | `application.yml` | `baseline-on-migrate=true` допускает baseline существующей непустой БД без миграционной истории; в QA переопределено false | В проде менять только с учётом уже существующих БД; для чистой сборки проверить все миграции |
| Средний | `pom.xml` | Surefire не отделяет автоматически `*IntegrationTest` от `*Test`, Failsafe в доступном POM отсутствует | Скрипт явно разделяет по суффиксам; не добавляем конфликтующий Failsafe без полного просмотра набора |
| Низкий/средний | `nginx.conf` | Заголовок Connection: upgrade выставлен всем запросам /api, а не только WebSocket | При необходимости убрать/условно задать, протестировать HTTP и реальный сценарий upgrade |

Дополнительно: доступные копии `FlightService.java` и `FlightStatusLogDto.java` показывали 7-аргументный вызов конструктора и только 4-аргументный конструктор соответственно. Это может быть следствием разной свежести кэшированных файлов; не считаем доказанной ошибкой текущего HEAD. Первый Maven compile в скрипте обнаружит реальное несоответствие, если оно имеется.

## Что реализовано в дополнении

- Новый класс `CourseworkFlightRulesTest` обращается к существующим классам, а не к искусственным копиям бизнес-логики.
- `compose.coursework-qa.yml` отделяет тестовые базы от приложения и рабочего Compose; Maven использует уже существующий механизм `test.postgres.url`.
- `qa/http_e2e.py` создаёт собственные WireMock mappings, проверяет настоящие HTTP-ответы, историю и fallback; очищает только disposable Redis. Не требует изменения существующих fixture mappings.
- `qa/load.js` измеряет HTTP через Nginx на backend; отчёты k6 JSON и лог. Стрессовая цель 150 RPS и пороги предложены для курсовой, а не утверждены преподавателем.
- `scripts/coursework.sh` проверяет Docker, собирает/запускает тесты, QA приложение, миграции, SQL и нагрузку, затем финальный Compose. При сбое возвращает ненулевой статус. QA cleanup не удаляет production volumes.
- `README.md` — новый проект отчёта с честными пустыми результатами и местами для скриншотов.

## Что не было проверено

Нет возможности клонировать GitHub через git (DNS), Docker/Maven/k6 не установлены. Поэтому Maven-компиляция, тесты, интеграция PostgreSQL, контейнеризация и нагрузка на реальный backend не запускались. Не выполнялись проверка всех веток, security scan, поиск всех секретов в Git history, проверка доступности настоящего AviationStack, браузерный E2E, JaCoCo coverage, длительный soak test. Существующие тесты не удалены и не заменены. Дополнение нужно наложить на актуальный checkout, запустить, исправить возможные несоответствия, получить реальную статистику. Если тесты уже есть в других файлах проекта, сохраняйте их.

## Исходники для сверки

- https://github.com/vol1sh/flight-tracker/blob/main/backend/pom.xml
- https://github.com/vol1sh/flight-tracker/blob/main/docker-compose.yml
- https://github.com/vol1sh/flight-tracker/blob/main/backend/Dockerfile
- https://github.com/vol1sh/flight-tracker/blob/main/frontend/Dockerfile
- https://github.com/vol1sh/flight-tracker/blob/main/backend/src/main/java/com/tracker/flight/service/FlightService.java
- https://github.com/vol1sh/flight-tracker/blob/main/backend/src/main/java/com/tracker/flight/repository/FlightRepository.java
- https://github.com/vol1sh/flight-tracker/blob/main/backend/src/main/java/com/tracker/flight/client/AviationApiClient.java
- https://github.com/vol1sh/flight-tracker/blob/main/backend/src/test/java/com/tracker/flight/AbstractIntegrationTest.java
