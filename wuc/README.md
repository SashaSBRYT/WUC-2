# Without Unnecessary Chunks (WUC) — Fabric, MC 1.21.11 / 26.2 / 26.4

Мод звільняє **доведено непотрібні** чанки раніше, ніж це робить ванільний таймер, не втручаючись у збереження,
генерацію, освітлення, сутності чи блок-сутності: єдина його дія — зняти ванільні *тікети* (за замовчуванням тільки
`portal`), після чого **штатний механізм Chunk Unloading** сам вивантажує чанки.

## Статус (прочитайте перед використанням)

| Частина | Стан |
|---|---|
| Алгоритмічне ядро `dev.wuc.core` (трекер, політика безпеки, статистика, конфіг) | Написане, **скомпільоване й протестоване** (53 перевірки, `CoreSelfTest`) |
| Прив'язка до Minecraft/Fabric `dev.wuc.mc`, `dev.wuc.mixin`, `dev.wuc.client` | Написана, **НЕ скомпільована проти Minecraft** (див. нижче) |
| Готові JAR для 1.21.11 / 26.2 / 26.4 | **Немає.** Збираються однією командою на машині з інтернетом |

Причина: у середовищі, де писався код, заблоковані `maven.fabricmc.net` і сервери Mojang, тому Loom не може
завантажити Minecraft. Тести гри (телепорт, швидкий рух, масове завантаження) виконані на **моделі** світу
(`FakeWorld`), а не в живому Minecraft.

## Збірка

Потрібні: JDK 21 і JDK 25 (для 26.x), доступ до інтернету.

```bash
./buildAll.sh                       # три JAR у ./dist
./gradlew -Pmc=26.2 selfTest dist   # одна версія + тести ядра
```

Перед першою збіркою звірте `versions/mc*.properties` з <https://fabricmc.net/develop/> (версії Loom, Loader,
Fabric API там — припущення, не перевірені).

## Що треба звірити при першій компіляції (відомі припущення)

Код написано в Mojang-іменах за моєю пам'яттю API; для 26.2/26.4 я не мала доступу до коду взагалі.
Якщо щось не збігається — компілятор або Mixin одразу покажуть це, ось усі місця:

1. `ServerChunkEvents.CHUNK_LOAD` — 3 аргументи `(level, chunk, newlyGenerated)` чи 2 (`ServerBinding`).
2. `TicketStorage`: поле `tickets` та метод `removeTicket(long, Ticket)` (порядок аргументів), `ServerChunkCache.ticketStorage`
   (`TicketSink`, `mixin/*`).
3. `Ticket.getType()`, `getTicketLevel()`, `BuiltInRegistries.TICKET_TYPE`, `ChunkLevel.MAX_LEVEL` (`TicketSink`).
4. `CommandSourceStack.permissions()` + `Permissions.COMMANDS_GAMEMASTER` (`Perms`, єдине місце).
5. `ChunkPos.toLong()`, `ServerLevel.getForcedChunks()`, `ChunkAccess.isLightCorrect()`, `PlayerList.getSimulationDistance()`.
6. Імена Loom-плагінів і зміни в Fabric API між 1.21.11 та 26.x (`build.gradle`).

Усі помилки там — «гучні» (збірка не проходить або мод не стартує), а не тихе псування світу.

## Як це працює

1. `ServerChunkEvents` повідомляють про кожен завантажений/вивантажений чанк → щільне сховище без об'єктів на чанк.
2. Кожен тік, у межах бюджету CPU (`scanBudgetMicros`, 400 мкс) та ліміту `maxReleasesPerTick`, трекер по колу
   перевіряє чанки: чи є поруч гравець (`max(view, simulation) + запас`), чи не force-loaded, чи не в «зоні пільги»
   після телепорту/зміни виміру.
3. Чанк, що пробув неактивним `unloadDelayMs` (0 за замовчуванням) і пройшов перевірки, дає sink команду зняти
   дозволені тікети **з центром у ньому**, якщо вся зона тікета (+ `dependencyRadius`) теж неактивна.
4. Далі працює ванільна конвеєрна вивантажувальна логіка. WUC нічого не зберігає, не видаляє й не вивантажує сам.

Захист від зайвих перезавантажень: якщо звільнений WUC чанк знову завантажується протягом `thrashWindowTicks`,
затримка для нього зростає експоненціально (1 с, 2 с, 4 с …).

### Чесно про ефект

У ванілі чанки, що вийшли з радіуса гравця, і так вивантажуються майже одразу. Реально «довго» тримаються тікети
з таймаутом (портал — 300 тіків = 15 с), їх і звільняє WUC. Це безпечне, але **вузьке** покращення. Агресивніше (інші
типи тікетів) можна включити в `releasableTickets`, але це на ваш ризик; `forced`, `start`, `player_*`, `dragon`,
`unknown`, `post_teleport` заборонені завжди. Клієнтську частину (кеш чанків, рендер) мод свідомо не чіпає.
Вимірюйте результат через `/wuc stats` (середній час простою до вивантаження, кількість вивантажень від WUC).

## Конфіг `config/wuc.properties`

`enabled`, `unloadDelayMs` (0), `scanBudgetMicros`, `maxReleasesPerTick`, `safetyMarginChunks`, `dependencyRadius`,
`teleportJumpChunks`, `teleportGraceTicks`, `minLifetimeTicks`, `thrashGuard`, `thrashWindowTicks`, `maxThrashLevel`,
`releasableTickets`, `logReleases`. Значення обмежуються до безпечних діапазонів.

## Команди

- `/wuc stats` — статистика (будь-хто); `/wuc toggle`, `/wuc delay <мс>`, `/wuc reload` — ґеймастер/оп.
- `/wucc` — клієнтська статистика (завантажено/вивантажено чанків на клієнті).

## Сумісність

Sodium / VulkanMod: мод не має mixin у клієнт, рендер чи клієнтський кеш чанків, тож не перетинається з ними; жодних
`breaks`/`depends` на них немає. Мультиплеєр: серверна частина працює без клієнтського мода, мережеві пакети
не змінюються. Сторонніх модів не потребує, лише Fabric API.
