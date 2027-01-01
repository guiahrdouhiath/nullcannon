# NULL Cannon — Stage 2 AI Architect checkpoint

Дата: 2026-12-31
Репозиторий: `/home/ubuntu/nullcannon`
Ветка: `main`
Статус: реализация и stair-route bugfix проверены offline; live Minecraft/VexBot acceptance остаётся отдельной непроведённой проверкой. Commit/push/release не выполнялись.

## Что реализовано

AI Architect генерирует проект из seed, биома, выбранного или автоматически подобранного стиля и доступной ванильной палитры. Поддержаны стили Medieval, Alpine, Nordic, Fantasy, Village и Modern. Композиции включают прямоугольный дом, L-wing, cross-wing, T-wing, courtyard и towered. Roof generator использует GABLE, HIP, MANSARD, CROSS_GABLE, TOWERED и FLAT_PARAPET. Планировщик формирует комнаты, вход, внутренние связи и отдельный физический лестничный переход для каждой соседней пары этажей; фасады и детали добавляют окна, контрастные углы и балки, башенные элементы, дымоходы, крыльцо и балкон с верхним выходом.

Для библиотеки разделены geometry fingerprint по отсортированным координатам и состояниям блоков и более полный content fingerprint с metadata. Одинаковая sparse-геометрия получает один ID. При повторном использовании сохранённые work packages проверяются на соответствие geometry, а проектная metadata и recency обновляются. Регистрация AI-манифеста проверяет наличие, размер, sparse-схему, границы, количество блоков и checksum пакетов. Старый шестипараметрический конструктор `CivilizationPackageStore.Manifest` сохранён.

Входной формат сериализации остаётся прежним: `manifest.json` и `wp_#####.json`, где пакет содержит sparse-список `{p:[x,y,z],s:"namespace:block"}`. Litematic importer и существующие assets не заменялись. AI-проекты передаются существующему `CivilizationExecutor`, который назначает физические block interactions NULL-строителям. Для `ai_architect` действует неразрушающая ветка: изменившийся или конфликтный target не очищается и не перезаписывается.

## Карта компонентов

- `BuildingConceptGenerator`, `BuildingConcept`, `ArchitectureStyle`, `PaletteResolver`, `MaterialPalette` — концепция, выбор стиля и совместимой палитры; история diversity signatures снижает вероятность немедленного повтора.
- `ArchitecturalPlanner`, `ArchitecturalPlan`, `FloorPlanGenerator` — композиция объёмов, этажи, комнаты, вход, связи и многоэтажные stair-transitions с проёмами в плитах.
- `RoofGenerator`, `FacadeGenerator`, `DetailGenerator`, `StructureBuilder` — построение геометрии крыши, фасада и деталей с жёсткими bounds и лимитом блоков.
- `StructureValidator` — проверка размеров, объёма, координат, допустимой палитры, опор, комнаты/графа, входа и фактической voxel-проходимости; выполняется не более одного bounded repair-pass.
- `BuildManifest`, `StructureRenderer`, `StructureLibrary` — metadata и fingerprints проекта, совместимые sparse work packages, каталог и история стилей.
- `ArchitectController` — команды владельца, один ограниченный worker, проверка участка частями по 512 ячеек за тик, сохранение и handoff executor-у.
- `CivilizationExecutor`, `CannonSession`, `CannonManager`, `NullCannon`, `CivilizationPackageStore` — runtime-регистрация, владение строителями и сохранённый путь строительства.

При резервировании строителя `CannonSession` прекращает выдавать ему позиционные FOLLOW/FORMATION/GUARD/APPROACH `goto`, которые конфликтовали с executor. Боевые маршруты и combat dispatch остаются доступными. Глобальный флаг `placeblocksmoving` не выключается, пока назначенный Architect-builder занят.

## Ограничения генерации и участка

Одновременно на сервере допускается один проект. Используется один генераторный worker и очередь ограниченного размера. Проекты ограничены 24 блоками по каждой оси, 15 000 объявленными ячейками, 16 000 non-air blocks и 512 work packages.

Предварительная проверка требует загруженные чанки по всему полному bounding volume. Пустые ячейки проекта должны содержать воздух; целевые ячейки должны быть воздухом либо уже совпадать с ожидаемым состоянием. Под каждым фундаментным блоком проверяется устойчивая верхняя грань. Чанки не форс-загружаются, ландшафт не меняется. Неосвобождённый участок или отсутствие опоры отменяет проект до передачи строителям.

Для каждого перехода этажей генерируется собственный подъём из четырёх полноразмерных ступеней и открывается верхняя плита над подъёмом. Соседние переходы чередуются между двумя линиями существующего трёхблочного дверного прохода: это сохраняет двухблочный просвет предыдущего марша и даёт доступ к площадкам. Bounded voxel BFS проверяет фактические блоки, опору, габарит игрока, подъём/спуск на один блок и достижимость комнат на каждом этаже; валидатор не ослаблялся и не обходился. Offline-validator предполагает, что NULL может пройти шаг высотой в один блок; реальное VexBot pathfinding этим voxel-тестом не доказывается. Для балкона генерируется двухклеточный выход на верхнем этаже, открытые клетки ограждения и отдельная проверка доступности палубы от комнаты.

Каталог сохраняет валидированный проект до старта executor-а, чтобы его manifest/package можно было передать штатному pipeline. Подтверждение полного успешного строительства в живом мире в runtime пока не записывается как отдельный outcome.

## Примеры, проверенные offline

- Regression перебирает все 6 композиций со всеми 6 roof types и проверяет геометрию, bounds и validator.
- Отдельный fixture строит трёхэтажный Medieval rectangle 23×23×24 с GABLE-крышей и проверяет разбиение на несколько work packages и round-trip sparse JSON.
- Двухэтажный Alpine fixture подтверждает достижимость балкона; отдельная негативная проверка блокирует doorway и ожидает отказ validator.
- Новая матрица проверяет 6 композиций на 1, 2 и максимальных 3 этажах (18 сгенерированных планов); каждый этаж и каждый переход проверяются voxel BFS.
- Трёхэтажный прямоугольный Medieval seed 101: 16×23×16, 1 535 блоков; главная секция 14×10. Комнаты `room_<floor>_0a`, `room_<floor>_0b`, `hall_<floor>_0`; переходы `stair-transition:0:7,4:0:1` и `stair-transition:1:9,4:0:1`.
- Трёхэтажный Medieval L-wing seed 202: 19×23×16, 1 497 блоков; основная секция 12×10 на 3 этажа и крыло 4×6 на 2 этажа. Маршруты `stair-transition:0:6,4:0:1` и `stair-transition:1:8,4:0:1`.
- Трёхэтажный Medieval towered seed 303: 17×23×16, 1 559 блоков; основная секция 14×10 и башня 3×3, обе 3-этажные. Маршруты `stair-transition:0:7,4:0:1` и `stair-transition:1:9,4:0:1`.
- Все три проекта проходят `StructureValidator`; каждый stair-transition содержит 4 поднимающихся шага (10 timber-блоков) и проём в плите следующего этажа.
- Негативные fixtures проверяют отсутствующий переход, блокировку габарита лестницы, закрытый floor-opening cell, заблокированную дверь/вход и смещённый, не соединённый с площадкой марш. Остальные тесты сохраняют repair, пределы, материалы, детерминизм/diversity, structure library и package checks.

## Stage 2 stair-route bugfix

Причина: планировщик допускал до трёх этажей, тогда как генератор создавал недостаточный маршрут лестницы. Первая попытка добавить переходы друг за другом в одной линии также дала физическое пересечение: верхний марш занимал двухблочный headroom нижнего. Bounded BFS до исправления показывал недостижимые `room_2_0a`, `room_2_0b` и `hall_2_0` (и связанные верхние комнаты).

Исправление в `FloorPlanGenerator.java`: генерировать переход в цикле для каждой пары соседних этажей; размещать соседние пролёты в разных боковых линиях существующего дверного проёма; открывать плиту над каждым подъёмом; сохранять bounds и отдельную `stair-transition` metadata для каждого пролёта. Тесты удаляют именно маршрут, извлечённый из metadata, чтобы негативная фикстура не зависела от жёстко заданных старых координат. `StructureValidator.java`, `ArchitectController.java`, `CivilizationExecutor.java`, tick order, один bounded worker, Stage 1, Litematic/imported-manifest и executor handoff не менялись.

Отдельно открыт live-отказ опоры фундамента: в cloud log на `2026-12-31 14:23:36` проект cross-wing (918 блоков) отказал на абсолютной координате `BlockPos{x=3225, y=77, z=5292}`. Текущий preflight в `ArchitectController.validateWorldSlice` проверяет `isFaceSturdy(..., Direction.UP)` у позиции непосредственно под каждой foundation-клеткой и не изменяет ландшафт. Сам отказ показывает, что проверка `hasChunkAt` прошла, но в записи нет dimension, origin проекта/соответствующей локальной foundation-клетки и состояния блока/его верхней грани; определить ложный отказ или подтвердить корректное отсутствие опоры нельзя. Проверку не ослабляли, issue остаётся открытым до получения этих данных и повторяемого live-теста.

## Проверки

Все проверки ниже выполнены после последних изменений кода:

- `cd nullcannon-mod && JAVA_HOME=/home/ubuntu/temurin-25 PATH=/home/ubuntu/temurin-25/bin:$PATH ./gradlew clean build --no-daemon` — `BUILD SUCCESSFUL`.
- JUnit после clean build: 21 тест, 0 failures, 0 errors, 0 skipped; 12 `ArchitectStage2Test`, 2 `CommanderChatTest`, 7 `PortalRouteTargetTest`.
- `python3 -m py_compile tools/*.py` — успешно.
- Python unittest discovery — 26/26 успешно.
- `tools/flyer_movement_harness.py` — regression pass.
- `tools/owner_attack_harness.py` — regression pass.
- `tools/movement_policy_harness.py` — 7/7 успешно.
- `git diff --check` — чисто.
- JAR создан clean build с текущей версией 2.0.75 (версия не менялась): `nullcannon-mod/build/libs/nullcannon-2.0.75.jar`.
- SHA-256 JAR: `1c8ed5a7644e555f3e0e7af2ab55d1823d1f63848b421a52bac2df4999651e0f`.
- Litematic assets и `nullcannon-mod/src/main/resources` не менялись.

## Проверки, которые не проводились

Minecraft dedicated server с VexBot для этой Stage 2 сессии не запускался. Поэтому не проверены вживую приём команд AI Architect, физическое строительство, pathfinding вверх/вниз по полноразмерным ступеням, работа балкона персонажем и окончание реального executor job. Эти действия требуют server acceptance-test и логов. Offline build/tests не подтверждают поведение в игре.

## Изменённые и созданные файлы

Предыдущая реализация Stage 2 изменила `CannonManager.java`, `CannonSession.java`, `CivilizationExecutor.java`, `CivilizationPackageStore.java`, `NullCannon.java`; создала `ArchitectController.java` и пакет `nullcannon-mod/src/main/java/dev/nullcannon/architect/`; добавила тест `ArchitectStage2Test.java` и обновила двуязычный `README.md`. В текущем stair-route bugfix изменены только `nullcannon-mod/src/main/java/dev/nullcannon/architect/FloorPlanGenerator.java`, `nullcannon-mod/src/test/java/dev/nullcannon/architect/ArchitectStage2Test.java` и этот checkpoint.

Этот checkpoint фиксирует offline-проверки Stage 2; commit, push, tag и GitHub Release выполняются как отдельные delivery-действия. Live acceptance test не входил в эти проверки.


## Compatibility release 2.0.76 — 2027-01-01

Stage 2 stair-route changes and the original checkpoint remain intact. NULL Cannon 2.0.76 now ships separate artifacts for Minecraft 26.3, 26.4 and 26.4.1. The shared mod logic is compiled with target-specific command compatibility adapters; the 26.4 command API changes are documented in [the compatibility evidence](compatibility-26.3-26.4.1.md).

Final clean builds and offline regression results, captured before publication:

| Target | Clean build | JUnit | Python unittest | Other offline regressions |
|---|---|---:|---:|---|
| Minecraft 26.3 | pass | 21/21 | 26/26 | py_compile, flyer, owner-attack, movement-policy 7/7, diff-check pass |
| Minecraft 26.4 | pass | 21/21 | 26/26 | py_compile, flyer, owner-attack, movement-policy 7/7, diff-check pass |
| Minecraft 26.4.1 | pass | 21/21 | 26/26 | py_compile, flyer, owner-attack, movement-policy 7/7, diff-check pass |

A separate targeted JUnit check reproduced the documented Medieval projects for seeds 101, 202 and 303. Their recorded dimensions, block counts, two stair transitions and `StructureValidator` results matched. `StructureValidator.java` was not modified. Foundation-support diagnosis remains open. Live Minecraft/VexBot acceptance remains unperformed.
