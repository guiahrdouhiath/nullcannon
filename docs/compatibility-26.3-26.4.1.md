# NULL Cannon 2.0.76: совместимость Minecraft 26.3, 26.4 и 26.4.1

NULL Cannon 2.0.76 собирается тремя отдельными JAR для Minecraft 26.3, 26.4 и 26.4.1. Основная логика остаётся общей; отдельным исходным набором выбирается только небольшой адаптер командного API. Для каждого целевого профиля выполнен clean build и offline regression-набор.

## Целевые артефакты и зависимости

| Minecraft | JAR | Minecraft predicate | Fabric API | VexBot minimum | Проверка |
|---|---|---|---|---|---|
| 26.3 | `nullcannon-2.0.76-mc26.3.jar` | `~26.3` | `>=0.170.0+26.3` (сборка на `0.170.0+26.3`) | `>=3.3.59` | clean build; JUnit 21/21 |
| 26.4 | `nullcannon-2.0.76-mc26.4.jar` | `26.4` | `>=0.169.4+26.4` (сборка на `0.169.4+26.4`) | `>=3.3.55` | clean build; JUnit 21/21 |
| 26.4.1 | `nullcannon-2.0.76-mc26.4.1.jar` | `26.4.1` | `>=0.170.1+26.4.1` (сборка на `0.170.1+26.4.1`) | `>=3.3.55` | clean build; JUnit 21/21 |

Все три JAR требуют Fabric Loader `>=0.20.1` и Java `>=25`. Их manifest metadata проверена непосредственно внутри JAR. Каждый содержит ровно один `CommandCompatibility.class`, собранный из профиля соответствующей версии.

Minecraft 26.1 и новее выпускается без обфускации, поэтому проект использует non-remapping Fabric Loom без mappings. Сборки выполнены на JDK 25.0.5.1, Fabric Loom 1.20.1 и Gradle wrapper 9.9.4. Loom 1.20 перешёл на Gradle 9.9; wrapper проекта уже использует Gradle 9.9.4. [1] [2]

## Почему нужны отдельные command shims

Официальная миграция Fabric для Minecraft 26.4 указывает на изменение command API. Старые Brigadier argument types могут компилироваться, но ломать загрузку мира; для строк используются сериализуемые vanilla `StringArgument` types. Permission check переведён на `CommandPermissionLevels.LEVEL_GAMEMASTERS`. Доступ к dispatcher больше не берётся через удалённый `Commands.getDispatcher()`. [3]

Профиль 26.3 сохраняет старые `StringArgumentType` и permission constant. Профили 26.4/26.4.1 используют новые типы аргументов и permissions; выполнение команд делегируется `performPrefixedCommand`. Регистрация команд сохраняет общий dispatcher для проверки наличия корневых команд. Изменения не копируют остальную логику мода.

Minecraft 26.4.1 выпущен 17 декабря 2026 года. Для 26.4.1 используется точная Minecraft dependency `26.4.1` и Fabric API `0.170.1+26.4.1`. [4] Официальный релиз Fabric API `0.169.5+26.4.1` отдельно отмечает сохранение поддержки 26.4.0; для данного релиза NULL Cannon pinned build API каждого артефакта к соответствующей целевой версии. [5]

## VexBot coupling

В коде нет прямых compile-time импортов VexBot. Интеграция зависит от его команд и reflection API, включая `TeamMine.startFiltered/get/stop` и `TeamManager.addBotsToTeam/getTeamForBot`.

Для проверки скачаны и статически осмотрены VexBot Fabric JAR `3.4.24+mc26.3` и `3.4.24+mc26.4`. Их metadata соответствует Minecraft 26.3 и 26.4.x; проверены нужные reflection-targeted classes и signatures. Публикация VexBot `3.3.55+mc26.4` отдельно сообщает о добавлении поддержки Minecraft 26.4.1. [6] [7] [8] Эти проверки не запускают VexBot на сервере.

## Build и regression результаты

Каждая строка ниже относится к отдельному `./gradlew --no-daemon clean build` на JDK 25 с target-specific параметрами. Во всех трёх сборках выполнены компиляция, JAR packaging и JUnit; результат — `BUILD SUCCESSFUL`.

| Цель | JUnit | Python unittest | py_compile | Flyer harness | Owner-attack harness | Movement-policy | `git diff --check` |
|---|---:|---:|---|---|---|---:|---|
| 26.3 | 21/21, 0 failures | 26/26 | pass | pass | pass | 7/7 | pass |
| 26.4 | 21/21, 0 failures | 26/26 | pass | pass | pass | 7/7 | pass |
| 26.4.1 | 21/21, 0 failures | 26/26 | pass | pass | pass | 7/7 | pass |

В JUnit входят 12 `ArchitectStage2Test`, 2 `CommanderChatTest` и 7 `PortalRouteTargetTest`. Архитектурная матрица проверяет 18 планов: 6 композиций при 1, 2 и 3 этажах. Проверяется voxel BFS, переход между каждой соседней парой этажей, а негативные fixtures блокируют отсутствующую/перекрытую лестницу, закрытый проём, вход и смещённую площадку. Отдельный targeted JUnit запуск повторно проверил documented Medieval seed examples 101, 202 и 303: размеры, число блоков, оба stair routes и `StructureValidator` — успешно.

`StructureValidator` не ослаблялся и в compatibility patch не менялся. Stage 1, `CivilizationExecutor`/NULL-builder pipeline, tick order и ограниченный worker сохранены. Открытый вопрос live-отказа проверки опоры фундамента оставлен без изменений; для его диагностики по-прежнему не хватает dimension, локальной foundation-клетки и состояния опорного блока.

## Ограничения проверки

Minecraft dedicated server с этими тремя JAR и VexBot не запускался. Поэтому live acceptance для команд, создания ботов, построек и движения VexBot по лестницам не проводился. Clean build, JUnit и статическое чтение VexBot JAR не заменяют такой тест.

## Проверенные JAR и SHA-256

| JAR | SHA-256 |
|---|---|
| `nullcannon-2.0.76-mc26.3.jar` | `be03397755892d580b6c4fcf4714151427ec9a845ec4434ebdf2e336e5bfe684` |
| `nullcannon-2.0.76-mc26.4.jar` | `8e23e97c652f9b5d7881e7ffd504be44c07ee49cff35e78bd69617335084814f` |
| `nullcannon-2.0.76-mc26.4.1.jar` | `eff2e7e54ffedd12e7a54669a9c28c23c712b1dc189e868e45114233b1b3c248` |

## References

[1]: https://fabricmc.net/2026/03/14/261.html "Fabric support for Minecraft 26.1"
[2]: https://github.com/FabricMC/fabric-loom/releases "Fabric Loom releases"
[3]: https://fabricmc.net/2026/12/08/264.html "Fabric migration notes for Minecraft 26.4"
[4]: https://www.minecraft.net/en-us/article/minecraft-java-edition-26-4-1 "Minecraft Java Edition 26.4.1 release notes"
[5]: https://github.com/FabricMC/fabric-api/releases/tag/0.169.5%2B26.4.1 "Fabric API 0.169.5 for Minecraft 26.4.1"
[6]: https://modrinth.com/plugin/vexbot/version/3.4.24%2Bmc26.3 "VexBot 3.4.24 for Minecraft 26.3"
[7]: https://modrinth.com/plugin/vexbot/version/3.4.24%2Bmc26.4 "VexBot 3.4.24 for Minecraft 26.4"
[8]: https://modrinth.com/plugin/vexbot/version/3.3.55%2Bmc26.4 "VexBot 3.3.55 for Minecraft 26.4 and 26.4.1 support"
