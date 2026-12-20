# Исследование наборов зданий для `nullcannon civilization`

Дата проверки: 2026-12-20.

## Критерии

Нужны готовые здания с полноценными крышами, визуальными примерами, ясными правами на встраивание в мод и пригодным форматом (`.nbt` или `.schem`). Набор должен позволять строить дома, башни/замок и хозяйственные здания; Java-код мода не должен генерировать геометрию зданий вручную.

## Кандидат 1 — `tribixbite/craftmatic`

- Репозиторий: https://github.com/tribixbite/craftmatic
- Лицензия репозитория: **MIT**.
- README прямо заявляет генерацию и экспорт `.schem`, а также типы `house`, `tower`, `castle`, `cathedral`, `bridge`, `windmill`, `marketplace`, `village`.
- Есть визуальные previews в README:
  - Steampunk Castle: https://github.com/tribixbite/craftmatic/blob/main/docs/images/castle_steampunk.png
  - Desert Village: https://github.com/tribixbite/craftmatic/blob/main/docs/images/village_desert.png
  - Elven Cathedral: https://github.com/tribixbite/craftmatic/blob/main/docs/images/cathedral_elven.png
  - Fantasy Ship: https://github.com/tribixbite/craftmatic/blob/main/docs/images/ship_fantasy.png
- По просмотренным изображениям это полноценные объёмные строения с крышами/верхними ярусами, а не плоские коробки.
- Технически это наиболее чистый открытый источник для получения исходных `.schem`: можно сгенерировать несколько конкретных структур в MIT-репозитории, сохранить их как ресурсный набор мода и добавить в репозиторий attribution.
- Ограничение: `.schem` — Sponge Schematic v2, для Fabric-мода нужен импорт/конвертация в runtime-совместимый формат либо предварительная конвертация в Minecraft structure NBT. Сам craftmatic — TypeScript-инструмент, а не Java-библиотека для мода.
- Вывод: **основной кандидат для авторских шаблонов**, после отдельной проверки лицензии конкретных generated outputs и текстур; использовать только собственные экспортированные структуры без внешних чужих schematics.

## Кандидат 2 — `Arcensoth/blueprints`

- Репозиторий: https://github.com/Arcensoth/blueprints
- Лицензия: **MIT**.
- Это открытый текстовый формат, который компилируется в один Minecraft structure NBT и поддерживает композицию blueprint-ов, block states и NBT.
- README и demo имеют визуальные примеры, но это в основном демонстрационные структуры, а не готовый средневековый city pack: https://github.com/Arcensoth/blueprints/blob/main/logo.png и demo pack.
- Вывод: **не готовый набор зданий**, зато хороший открытый промежуточный формат/инструмент для подготовки собственных шаблонов из лицензированных schematics. Не выдавать его за source готовой цивилизации.

## Кандидат 3 — Build Blueprint

- Страница файла: https://www.curseforge.com/minecraft/mc-mods/build-blueprint/files/10424840
- README/changelog указывает, что бесплатные строения отбираются из **openly licensed Modrinth projects**, а у каждого строения в интерфейсе показываются автор и лицензия.
- В описании есть medieval-примеры с полноценной геометрией: Watch Tower, Castle Wall & Gate, Windmill, Blacksmith; также village tavern, wizard tower, lighthouse, barn, chapel и т. п.
- Мод умеет загружать `.schem`, `.litematic`, `.nbt`, `.schematic`, `.mcstructure`; серверная часть ищет их в gallery.
- Визуальный preview каталога/результатов поиска показывает дома и замковые/городские строения с крышами; отдельные screenshots должны быть отобраны из интерфейса каталога вместе с автором и лицензией конкретного объекта.
- Ограничение: Build Blueprint — агрегатор, а не единая лицензия. Нельзя встраивать все его builds одним пакетом. Для каждого выбранного здания нужна фиксация страницы Modrinth, автора, license и разрешения на redistribution.
- Вывод: **источник кандидатов для ручного отбора**, но не использовать как лицензионную основу без проверки каждого build.

## Кандидат 4 — `ERGeorgiev/minecraft-schematics-world-structures`

- Репозиторий: https://github.com/ERGeorgiev/minecraft-schematics-world-structures
- Лицензия репозитория: **MIT**.
- Формат: `.schem`, заявлен архив real-world structures в масштабе 1:1; README просит добавлять screenshot/collage рядом с каждым schematic.
- В текущем README содержимое ориентировано на реальные исторические объекты (например, Sofia), а не на набор fantasy/medieval village buildings.
- Вывод: лицензия ясная, но **неподходящий основной набор** для цивилизации: мало игровых домов/замка и нет нужного ассортимента в проверенной версии.

## Кандидат 5 — vanilla 1.14 structure NBT gist

- Страница: https://gist.github.com/phrasz/7812d83add33d7f6e8e90b798d36f452
- Содержит список vanilla structure NBT, включая многочисленные `village/*/houses/*`, streets, town centers, pillager outpost и другие templates.
- Vanilla village templates визуально имеют настоящие скатные крыши и пригодны для terrain-aware размещения, но gist не содержит ясной отдельной лицензии на перераспределение извлечённых игровых assets.
- Вывод: **не встраивать копии NBT в мод без юридической проверки**. Можно рассматривать только как runtime vanilla templates, если конкретный Minecraft 26.3 API позволяет вызвать их без копирования ресурсов, либо как тестовые данные в локальном dev-мире.

## Кандидаты, исключённые из встраивания

- MinecraftSchem/Abfielder/PlanetMinecraft и похожие каталоги: изображения красивые, но права варьируются от «free download» до неизвестных/индивидуальных условий; без license/redistribution разрешения нельзя вкладывать файлы в jar.
- Microsoft MakeCode castle builder: открытый код генератора, но это не готовый набор resource templates; результат и набор блоков требуют отдельной проверки, а пользователь просил брать готовые здания.
- Build Blueprint как целое: нельзя считать все 1,300+ builds MIT/CC; только отдельные исходные Modrinth projects.

## Предварительный выбор

1. Для первого встроенного пакета использовать собственные `.schem`/`.nbt`, полученные из `craftmatic` под MIT, с сохранением attribution и конкретных параметров генерации. Нужны минимум: `town_hall/castle`, `house_small`, `house_large`, `watch_tower`, `blacksmith`, `windmill` или `market`, `wall_gate`.
2. Перед упаковкой проверить, что generated output не включает чужие картографические/текстурные assets с отдельным restricted license. В runtime не использовать craftmatic JS; хранить итоговые Minecraft structure NBT в `resources/nullcannon/civilization/`.
3. Если `.schem` остаётся единственным результатом, выполнить однократную offline-конвертацию в NBT и добавить parser только для NBT templates, а не полноценный `.schem` parser.
4. В качестве fallback на Minecraft 26.3 использовать только встроенные vanilla village templates через API, не копируя vanilla NBT в jar; это даст крыши, но не полноценный castle и не гарантирует одинаковые identifiers в 26.3.

## Требования реализации, вытекающие из исследования

- Выбор шаблона обязан учитывать footprint, bounding box, поворот и высоту.
- До установки шаблона вычислять terrain profile по footprint: средняя/медианная высота, max-min уклон, вода/лава, незагруженные chunks.
- Для Tectonic/Terralith не использовать один `anchor.y + offset`. Разрешённые стратегии: найти подходящую площадку в радиусе, либо строить ступенчатый foundation/terrace по колонкам; большие срезы/засыпки не выполнять без явного приказа.
- Материалы должны идти через storage/stockpile и действия нуллов: gather/smelt/craft/deliver/build. Нельзя заменять это прямым `setBlock` для всех блоков.
- Автоматическое начало строительства после `/nullcannon give civilization` запрещено. Только приказ лидера `нулл здесь строим цивилизацию` (и английский эквивалент) переводит сессию в ordered state.

## NULL-тематическая реколоризация

По запросу владельца шаблоны recolor-ятся под самих NULL: основная палитра использует blackstone, polished blackstone bricks, deepslate, basalt и polished basalt; белые акценты — quartz/white stained glass; демонические акценты — crimson wood family, nether bricks, nether wart blocks и soul lanterns/soul campfires. Красные banners/carpets остаются редкими акцентами, а не основной палитрой. При такой обработке меняются только состояния блоков в готовом NBT; геометрия, скатные крыши, интерьеры и terrain-aware размещение сохраняются.
