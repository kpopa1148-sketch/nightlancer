# Night Lancer — хоррор-мод для Minecraft (Fabric 1.20.1)

Поспал в доме -> следующей ночью к тебе приходит Полый Копейщик, зовёт тебя,
уводит в своё логово глубоко под землёй и убивает.

## Сборка
Нужны JDK 17 и Gradle 8.x.
1. В папке проекта: `gradle wrapper --gradle-version 8.5`
2. `./gradlew build`
3. Готовый мод: `build/libs/nightlancer-1.0.0.jar` -> в папку `mods` вместе с Fabric API 0.92.2+1.20.1.

Другой вариант: сгенерируйте шаблон на https://fabricmc.net/develop/template/
(1.20.1, mod id `nightlancer`, пакет `com.nightlancer`) и замените его `src/` на этот.

## Тест
`/lancer haunt` — запустить охоту сразу (нужен оп), `/lancer cancel` — отменить.
В творческом режиме финал не убивает, а возвращает назад.

## Настройки (HauntManager.java, блок «НАСТРОЙКИ»)
ONLY_AT_NIGHT, DELAY_MIN / DELAY_MAX, MAX_BLINKS.
