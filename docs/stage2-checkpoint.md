# NULL Cannon — Stage 2 AI Architect checkpoint

Дата: 2026-12-31
Репозиторий: `/home/ubuntu/nullcannon`
Ветка: `main`
Статус: реализация и offline-регрессии выполнены; live Minecraft/VexBot acceptance остаётся отдельной непроведённой проверкой.

## Что реализовано

AI Architect генерирует проект из seed, биома, выбранного или автоматически подобранного стиля и доступной ванильной палитры. Поддержаны стили Medieval, Alpine, Nordic, Fantasy, Village и Modern. Композиции включают прямоугольный дом, L-wing, cross-wing, T-wing, courtyard и towered. Roof generator использует GABLE, HIP, MANSARD, CROSS_GABLE, TOWERED и FLAT_PARAPET. Планировщик формирует комнаты, вход, внутренние связи и лестничный пролёт; фасады и детали добавляют окна, контрастные углы и балки, башенные элементы, дымоходы, крыльцо и балкон с верхним выходом.

Для библиотеки разделены geometry fingerprint по отсортированным координатам и состояниям блоков и более полный content fingerprint с metadata. Одинаковая sparse-геометрия получает один ID. При повторном использовании сохранённые work packages проверяются на соответствие geometry, а проектная metadata и recency обновляются. Регистрация AI-манифеста проверяет наличие, размер, sparse-схему, границы, количество блоков и checksum пакетов. Старый шестипараметрический конструктор `CivilizationPackageStore.Manifest` сохранён.

Входной формат сериализации остаётся прежним: `manifest.json` и `wp_#####.json`, где пакет содержит sparse-список `{p:[x,y,z],s:"namespace:block"}`. Litematic importer и существующие assets не заменялись. AI-проекты передаются существующему `CivilizationExecutor`, который назначает физические block interactions NULL-строителям. Для `ai_architect` действует неразрушающая ветка: изменившийся или конфликтный target не очищается и не перезаписывается.

## Карта компонентов

- `BuildingConceptGenerator`, `BuildingConcept`, `ArchitectureStyle`, `PaletteResolver`, `MaterialPalette` — концепция, выбор стиля и совместимой палитры; история diversity signatures снижает вероятность немедленного повтора.
- `ArchitecturalPlanner`, `ArchitecturalPlan`, `FloorPlanGenerator` — композиция объёмов, этажи, комнаты, вход, связи и stair-flight.
- `RoofGenerator`, `FacadeGenerator`, `DetailGenerator`, `StructureBuilder` — построение геометрии крыши, фасада и деталей с жёсткими bounds и лимитом блоков.
- `StructureValidator` — проверка размеров, объёма, координат, допустимой палитры, опор, комнаты/графа, входа и фактической voxel-проходимости; выполняется не более одного bounded repair-pass.
- `BuildManifest`, `StructureRenderer`, `StructureLibrary` — metadata и fingerprints проекта, совместимые sparse work packages, каталог и история стилей.
- `ArchitectController` — команды владельца, один ограниченный worker, проверка участка частями по 512 ячеек за тик, сохранение и handoff executor-у.
- `CivilizationExecutor`, `CannonSession`, `CannonManager`, `NullCannon`, `CivilizationPackageStore` — runtime-регистрация, владение строителями и сохранённый путь строительства.

При резервировании строителя `CannonSession` прекращает выдавать ему позиционные FOLLOW/FORMATION/GUARD/APPROACH `goto`, которые конфликтовали с executor. Боевые маршруты и combat dispatch остаются доступными. Глобальный флаг `placeblocksmoving` не выключается, пока назначенный Architect-builder занят.

## Ограничения генерации и участка

Одновременно на сервере допускается один проект. Используется один генераторный worker и очередь ограниченного размера. Проекты ограничены 24 блоками по каждой оси, 15 000 объявленными ячейками, 16 000 non-air blocks и 512 work packages.

Предварительная проверка требует загруженные чанки по всему полному bounding volume. Пустые ячейки проекта должны содержать воздух; целевые ячейки должны быть воздухом либо уже совпадать с ожидаемым состоянием. Под каждым фундаментным блоком проверяется устойчивая верхняя грань. Чанки не форс-загружаются, ландшафт не меняется. Неосвобождённый участок или отсутствие опоры отменяет проект до передачи строителям.

Лестничный пролёт сделан из поддерживаемых полноразмерных шагов. Offline-validator разрешает подъём или спуск на один блок, то есть предполагает, что NULL может пройти такой шаг прыжком. Реальное VexBot pathfinding этим voxel-тестом не доказывается. Для балкона генерируется двухклеточный выход на верхнем этаже, открытые клетки ограждения и отдельная проверка доступности палубы от комнаты.

Каталог сохраняет валидированный проект до старта executor-а, чтобы его manifest/package можно было передать штатному pipeline. Подтверждение полного успешного строительства в живом мире в runtime пока не записывается как отдельный outcome.

## Примеры, проверенные offline

- Regression перебирает все 6 композиций со всеми 6 roof types и проверяет геометрию, bounds и validator.
- Отдельный fixture строит трёхэтажный Medieval rectangle 23×23×24 с GABLE-крышей и проверяет разбиение на несколько work packages и round-trip sparse JSON.
- Двухэтажный Alpine fixture подтверждает достижимость балкона; отдельная негативная проверка блокирует doorway и ожидает отказ validator.
- Дополнительные тесты проверяют отсутствующие/заблокированные маршруты комнат и лестницы, однопроходный repair, пределы, доступную палитру, детерминизм и diversity, geometry-only dedupe, свежесть history и отказ на повреждённом пакете.

## Проверки

Все проверки ниже выполнены после последних изменений кода:

- `cd nullcannon-mod && JAVA_HOME=/home/ubuntu/temurin-25 PATH=/home/ubuntu/temurin-25/bin:$PATH ./gradlew clean build --no-daemon` — `BUILD SUCCESSFUL`.
- JUnit: 19 тестов, 0 failures, 0 errors, 0 skipped; из них 10 тестов `ArchitectStage2Test`, 2 `CommanderChatTest`, 7 `PortalRouteTargetTest`.
- `python3 -m py_compile tools/*.py` — успешно.
- Python unittest discovery — 26/26 успешно.
- `tools/flyer_movement_harness.py` — regression pass.
- `tools/owner_attack_harness.py` — regression pass.
- `tools/movement_policy_harness.py` — 7/7 успешно.
- `git diff --check` — чисто.
- JAR создан clean build после bump версии: `nullcannon-mod/build/libs/nullcannon-2.0.75.jar`.
- SHA-256 JAR: `407c626cf6898bdb2ac79b8e2fb1e7afb54d76b95462c72a523bea9209301753`.
- Litematic assets и `nullcannon-mod/src/main/resources` не менялись.

## Проверки, которые не проводились

Minecraft dedicated server с VexBot для этой Stage 2 сессии не запускался. Поэтому не проверены вживую приём команд AI Architect, физическое строительство, pathfinding вверх/вниз по полноразмерным ступеням, работа балкона персонажем и окончание реального executor job. Эти действия требуют server acceptance-test и логов. Offline build/tests не подтверждают поведение в игре.

## Изменённые и созданные файлы

Изменён runtime-код: `CannonManager.java`, `CannonSession.java`, `CivilizationExecutor.java`, `CivilizationPackageStore.java`, `NullCannon.java`. Созданы `ArchitectController.java` и пакет `nullcannon-mod/src/main/java/dev/nullcannon/architect/` с компонентами из карты выше. Создан `nullcannon-mod/src/test/java/dev/nullcannon/architect/ArchitectStage2Test.java`. Обновлён двуязычный `README.md`; этот документ — checkpoint Stage 2.

Этот checkpoint фиксирует offline-проверки Stage 2; commit, push, tag и GitHub Release выполняются как отдельные delivery-действия. Live acceptance test не входил в эти проверки.
