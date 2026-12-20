# Offline Litematic importer

`litematic2wp.py` — офлайн-подготовщик для цивилизаций. Он не изменяет мир и не является ещё runtime-строителем.

Установка зависимости:

```bash
python3 -m pip install nbtlib
```

Импорт:

```bash
python3 tools/litematic2wp.py input.litematic output-dir
```

Результат:

- `manifest.json` с hash исходного файла, размерами, количеством блоков и списком пакетов;
- `wp_*.json` — bounded sparse work packages, содержащие только non-air блоки;
- блоки режутся по сетке `32×32×32` по умолчанию;
- `material_summary` и `unknown_blocks` сохраняются в manifest для проверки до добавления asset;
- сущности, block entities, контейнерные предметы и pending ticks намеренно не импортируются.

Безопасность:

- declared volume по умолчанию ограничен 50,000,000 ячеек;
- non-air blocks ограничены 10,000,000;
- один пакет ограничен 250,000 блоками;
- при превышении лимита импорт завершается с `IMPORT REFUSED`, а не пытается создать огромный объект в памяти;
- лицензия по умолчанию записывается как `unknown` и не делает asset автоматически разрешённым для JAR.
- неизвестные namespace по умолчанию сохраняются, но явно попадают в `unknown_blocks`; для строгого режима используй `--unknown-policy reject`;
- замены задаются JSON-файлом: `--unknown-policy substitute --substitutions replacements.json`.

Пример для присланного архива:

```bash
unzip -p /home/ubuntu/upload/civilizations.zip 'Antagg Castle-from-abfielder.litematic' > /tmp/antagg.litematic
python3 tools/litematic2wp.py /tmp/antagg.litematic /tmp/antagg-wp
```

Прямое размещение в мире до runtime-валидации manifest/work packages не включается.
