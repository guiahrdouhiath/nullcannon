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

## Новая проверка NULL-тематических кандидатов

### Кандидат 6 — PlanetMinecraft `Demon of the Abyss`

- Страница и автор: https://www.planetminecraft.com/project/demon-of-the-abyss/ — FatPat666; на странице есть прямой download schematic и галерея из четырёх screenshots.
- Визуальная/материальная проверка: это крупное демоническое здание с преобладанием `blackstone` (15,775), `black wool` (8,485), deepslate tiles/bricks, obsidian и basalt; присутствуют красные/фиолетовые акценты. По screenshots это объёмная форма с полноценной верхней геометрией, а не плоский фасад.
- Формат: downloadable schematic; страница публикует material list, но точные размеры в извлечённой странице не указаны и должны быть получены при скачивании/конвертации.
- Лицензия: **CC BY 4.0**. Страница явно разрешает share и adapt, в том числе коммерчески, при attribution, ссылке на лицензию и указании изменений.
- Важная оговорка provenance: страница указывает `Added Credit Insane_Membrane From Sketchfab` и помечает работу как transformative (изменённая палитра/размер). Перед встраиванием нужно сохранить attribution обоих источников и проверить, что исходная Sketchfab-модель также допускает такой способ перераспределения. До этой проверки файл не вкладывать в jar.
- Статус: **лучший визуальный кандидат, условно разрешённый**; требует проверки upstream Sketchfab и технической проверки размеров/крыши после импорта.

### Кандидат 7 — PlanetMinecraft `Steampunk House`

- Страница и автор: https://www.planetminecraft.com/project/steampunk-house-6946388/ — FatPat666; есть schematic download и галерея screenshots.
- Визуальная/материальная проверка: крупный чёрно-серый дом/крепостной steampunk-комплекс с большим количеством `black concrete` (9,472), `black terracotta` (7,015), `blackstone`, deepslate tiles/bricks, basalt, obsidian и серо-белых акцентов. По галерее видны полноценные крыши/верхние объёмы и пригодная для NULL цивилизации вертикальная композиция.
- Формат: downloadable schematic; точные габариты в извлечённом тексте не указаны и должны быть измерены после скачивания.
- Лицензия: **CC BY 4.0**, с явным разрешением копировать/распространять и адаптировать, включая коммерческое использование, при attribution и ссылке на лицензию.
- Provenance: страница указывает `Added Credit -X-ScornGames From Sketchfab` и описывает изменения палитры/размера через objtoschematic.com/editor. Поэтому, как и для Demon of the Abyss, нужно проверить upstream Sketchfab attribution/permissions до включения бинарного schematic в MIT-мод.
- Статус: **условно разрешённый кандидат для большого дома/центрального корпуса**, не встраивать до проверки upstream provenance.

### Кандидат 8 — PlanetMinecraft `Dark Gothic Castle`

- Страница: https://www.planetminecraft.com/project/dark-gothic-castle/ — автор Krevelir; опубликована галерея из нескольких screenshots.
- Визуальная проверка: прямо описан как небольшой жилой замок с несколькими этажами, залами и шпилями; построен в основном из blackstone и red nether bricks, на холме из obsidian среди лавы. Это наиболее точное совпадение с black/demon/Nether-тематикой и требованием полноценных крыш/шпилей.
- Формат/скачивание: на проверенной странице не найден прямой schematic download; в описании нет явной лицензии и разрешения на redistribution.
- Статус: **не встраивать**. Сохраняется только как визуальный референс, пока автор отдельно не даст письменное разрешение или не опубликует ясную совместимую лицензию.

### Кандидат 9 — PlanetMinecraft `Blackspire Gothic Manor`

- Страница: https://www.planetminecraft.com/project/blackspire-gothic-manor-download/ — автор MrLionUS; есть два screenshots.
- Визуальная проверка: вертикальный gothic manor/stronghold с чёрным камнем, подвесными платформами и башенной силуэтикой; подходит по NULL-атмосфере и имеет верхнюю геометрию/крыши.
- Формат/доступ: download ведёт на сторонний Patreon mirror; страница описывает его как exclusive for supporters. Ясной открытой лицензии CC/MIT и разрешения на redistributing внутри jar нет.
- Статус: **исключить**: платный/закрытый источник, несмотря на подходящий screenshot.

### Исключённые конкретные `Blackstone Gothic Cathedral`

- `https://www.minecraft-schematics.com/schematic/30573/` (`Blackstone Gothic Cathedral`) помечен как **non-free**, скачивание доступно через Patreon.
- `https://www.minecraft-schematics.com/schematic/31489/` (`Blackstone Gothic Cathedral Original`, WitherLeo) также помечен как **non-free** и требует payment/subscription.
- `https://schematics.9minecraft.net/schematic/blackstone-home-design/` визуально и технически интересен: 1,341 блок, 11 × 15 × 17, polished blackstone/blackstone, black stained glass, crimson doors и nether-themed details; однако страница не показывает ясную лицензию автора или право на redistribution в стороннем моде. **Не встраивать**.

## Решение по следующему импорту

Из новых страниц только `Demon of the Abyss` и `Steampunk House` имеют на самой странице лицензию CC BY 4.0 и прямой schematic download. Однако обе страницы указывают внешний Sketchfab source/credit и преобразование чужого исходника; поэтому перед упаковкой нужно получить/проверить лицензию upstream. `Dark Gothic Castle` оставляется визуальным референсом без импорта, а платные/неясные источники исключаются. Простая реколоризация старых craftmatic-шаблонов не считается заменой этих кандидатов.

## Вторая волна визуального поиска после отклонения первых вариантов

Пользователь отклонил предыдущие `Demon of the Abyss` и `Steampunk House` как неподходящие по внешнему виду. В новой выдаче были просмотрены следующие более мрачные варианты:

- `Astaroth. The Demonic Castle`: https://www.planetminecraft.com/project/astaroth-the-demonic-castle/ — сильный демонический замок, прямой schematic download, автор Oskeyarr, attribution XANT. Визуально ближе к требуемой адской цитадели, но на странице нет открытой лицензии или разрешения на включение файла в сторонний jar. **Только референс, не импортировать**.
- `Creepy Blackstone Castle | Halloween Edition`: https://www.planetminecraft.com/project/creepy-blackstone-castle-halloween-edition/ — полноценный чёрный замок с декорациями и крышей, доступен world download. Страница прямо говорит `Do not publish our maps with a download on another site without permission`. **Исключить**.
- `Huge Sinister Castle Made Of Black Stone`: https://www.planetminecraft.com/project/huge-sinister-castle-made-of-black-stone/ — визуально подходящая огромная чёрная крепость, заявлены `.litematic` и `.schematic`, есть screenshots. Лицензия не указана, download ведёт на Google Drive; **не импортировать без письменного разрешения автора tempis335**.
- `Blackstone castle`: https://www.planetminecraft.com/project/blackstone-castle-6010966/ — есть screenshots и schematic mirror, но автор пишет, что дизайн принадлежит STEVLER, а открытой лицензии/права на redistribution нет. **Исключить до разрешения обоих правообладателей**.
- `Demon Castle`: https://www.planetminecraft.com/project/demon-castle-5208866/ — сильный визуальный демон-замок и галерея, но автор не предоставляет download и в комментариях отвечает, что скачать нельзя. **Только референс**.

Итог второй волны: визуально наиболее близки `Astaroth`, `Creepy Blackstone Castle` и `Huge Sinister Castle`, но ни один нельзя легально положить в jar на основании текущих страниц. Следующий поиск должен идти не по агрегаторам schematics, а по исходным репозиториям/проектам с явной лицензией или по авторам, готовым письменно разрешить redistribution.
