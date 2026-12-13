package app.riba.ui

import android.content.res.Resources
import android.os.Build
import java.util.Locale

/**
 * The mod's texts. They live in code because the mod adds no resources to
 * TikTok; the language follows TikTok's own interface language.
 */
class Strings private constructor(val locale: Locale) {
    private val ru = locale.language in setOf("ru", "uk", "be", "kk")

    private fun t(en: String, ru: String) = if (this.ru) ru else en

    val modName = "TikTok Riba"
    /** The row in TikTok's settings. */
    val entryTitle = t("TikTok Riba settings", "Настройки TikTok Riba")

    val sectionRegion = t("Region", "Регион")
    val country = t("Country", "Страна")
    val countryHint = t("Where TikTok thinks you are", "Подмена региона")
    val countryOff = t("As on the device", "Как на устройстве")
    val countryOffHint = t("Don't change anything", "Ничего не менять")
    val regionNote = t(
        "Changes the SIM country, the carrier and the system region TikTok sees.",
        "меняет SIM, оператора и системный регион для тиктока"
    )
    val search = t("Search", "Поиск")
    val nothingFound = t("Nothing found", "Ничего не найдено")

    val sectionAbout = t("About", "О моде")
    val diary = t("Diary", "Журнал")
    val diaryHint = t("Mod logs", "логи мода")
    val diaryEmpty = t("The diary is empty", "Журнал пуст")
    val copyDiary = t("Copy the diary", "Скопировать журнал")
    val copy = t("Copy", "Скопировать")
    val copied = t("Copied", "Скопировано")
    val clear = t("Clear", "Очистить")
    val restart = t("Restart TikTok", "Перезапустить TikTok")
    val restartTitle = t("Restart TikTok?", "Перезапустить TikTok?")
    val restartText = t(
        "The new region applies after TikTok restarts.",
        "Новый регион заработает после перезапуска TikTok.",
    )
    val later = t("Later", "Позже")
    val hooksOff = t(
        "Hooks failed to start on this phone, so settings have no effect. See the diary.",
        "Хуки не запустились на этом телефоне, настройки ни на что не влияют, подробности в логах.",
    )

    val killTitle = t("TikTok is stopped", "TikTok остановлен")
    val killText = t(
        "TikTok Riba could not start",
        "TikTok Riba не смог запуститься"
    )
    val killReasons = t("What went wrong", "Что пошло не так")
    val runOnce = t("Start once without protection", "Запустить один раз без защиты")
    val runOnceHint = t(
        "TikTok opens, but the parts of the mod that failed won't work this time",
        "TikTok откроется, но то, что не запустилось в моде, в этот раз работать не будет",
    )
    val close = t("Close", "Закрыть")
    val share = t("Share", "Поделиться")
    val crashSend = t("Report to the developers", "Отправить разработчикам")
    val crashSending = t("Sending…", "Отправляю…")
    val crashSent = t("Sent, thank you", "Отправлено, спасибо")
    val crashTooOften = t("Too many reports, try later", "Слишком часто, попробуй позже")
    val crashSendFailed = t("Not sent, try again", "Не отправилось, ещё раз")
    val crashTitle = t("TikTok closed with an error", "TikTok закрылся с ошибкой")
    val crashText = t(
        "The last time, TikTok stopped unexpectedly. If it keeps happening, send the report to the developers with the button below.",
        "В прошлый раз TikTok неожиданно остановился. Если это повторяется, отправьте отчёт разработчикам — одной кнопкой ниже.",
    )

    val sectionFeed = t("Feed", "Лента")
    val noAds = t("Remove ads", "Убирать рекламу")
    val noAdsHint = t("Ad posts are removed from every feed", "Уберет рекламу из ленты")
    val seekEverywhere = t("Seek bar on every video", "Перемотка на любом видео")
    val seekEverywhereHint = t("Not only where TikTok chooses to show it", "Все видео можно перематывать")

    val maxQuality = t("Best video quality", "Лучшее качество видео")
    val maxQualityHint = t("The best version TikTok has, not one picked for your network", "Лучшая версия видео, а не подобранная под сеть")
    val font = t("Font", "Шрифт")
    val fontHint = t("TikTok's text in another font", "Текст TikTok другим шрифтом")
    val typing = t("Typing animation", "Анимация набора")
    val typingHint = t("How letters appear as you type", "Анимация букв при печати")
    val typingOff = t("None", "Без анимации")
    val typingTry = t("Type something here", "Напечатайте что-нибудь")
    val typingTrySection = t("Try it", "Проба")
    val typingStyles = t("Animation", "Анимация")
    val typingCustom = t("Your own", "Своя")
    val typingCustomHint = t("Set it up below", "Настраивается ниже")
    val typingCustomSection = t("Your animation", "Своя анимация")
    val typingDuration = t("Duration", "Длительность")
    val typingRise = t("Starts lower or higher", "Начинает ниже или выше")
    val typingScale = t("Size at the start", "Размер в начале")
    val typingTurn = t("Turn at the start", "Поворот в начале")
    val typingAlpha = t("Visible at the start", "Видимость в начале")
    val typingEase = t("Motion", "Движение")
    val typingMs = t("ms", "мс")
    val typingReset = t("Start over", "Сбросить")
    val typingNote = t(
        "Works in every text field: comments, messages, search. Pasted text and emoji appear without it.",
        "Работает во всех полях ввода: комментарии, сообщения, поиск. Вставленный текст и эмодзи появляются без анимации.",
    )
    fun typingStyle(id: String) = when (id) {
        "fade" -> t("Fade in", "Проявление")
        "rise" -> t("From below", "Снизу")
        "drop" -> t("Drop and bounce", "Падение с отскоком")
        "pop" -> t("Spring", "Пружина")
        "zoom" -> t("From large", "Из большого")
        "spin" -> t("Spin", "Вращение")
        "jelly" -> t("Jelly", "Желе")
        else -> id
    }
    fun typingEaseName(id: String) = when (id) {
        "smooth" -> t("Ease in and out", "Разгон и торможение")
        "overshoot" -> t("Past and back", "С перелётом")
        "bounce" -> t("Bounce", "С отскоком")
        "linear" -> t("Even", "Ровно")
        else -> t("Slowing down", "С торможением")
    }
    val fontTikTok = t("As in TikTok", "Как в TikTok")
    val fontSystem = t("The phone's", "Системный")
    val fontFile = t("From a file", "Свой файл")
    val fontInstalled = t("Fonts on this phone", "Шрифты телефона")
    val fontFileSection = t("Font file", "Файл шрифта")
    val fontPick = t("Choose a .ttf or .otf file", "Выбрать файл .ttf или .otf")
    val fontBad = t("This file is not a font Android can use", "Этот файл не подходит как шрифт")
    val fontSample = t("The quick brown fox jumps over the lazy dog 0123", "Съешь же ещё этих мягких французских булок 0123")
    val fontNote = t(
        "Only TikTok's text fonts are replaced, icons stay. A new font applies after a restart.",
        "Заменяются только текстовые шрифты TikTok, иконки остаются. Новый шрифт применяется после перезапуска.",
    )
    val customize = t("Customization and themes", "Кастомизация и темы")
    val customizeHint = t("Theme, colours, font, typing", "Тема, цвета, шрифт, набор текста")
    val sectionCustomize = t("Customization", "Кастомизация")
    val themeSection = t("Theme", "Тема")
    val themeTikTok = t("TikTok", "TikTok")
    val themeMaterial = t("Material 3", "Material 3")
    val themeTikTokHint = t("TikTok's own look, in your colours", "Родной вид TikTok в ваших цветах")
    val themeMaterialHint = t("Google's design system: colours, shapes, components", "Дизайн-система Google: цвета, формы, компоненты")
    val themeColours = t("Colours", "Цвета")
    val themeLook = t("Look", "Оформление")
    val colourAccent = t("Accent", "Акцент")
    val colourAccentHint = t("Buttons, likes, links: TikTok's red", "Кнопки, лайки, ссылки: красный TikTok")
    val colourAccent2 = t("Second colour", "Второй цвет")
    val colourAccent2Hint = t("TikTok's cyan", "Бирюзовый TikTok")
    val colourTint = t("Background tint", "Оттенок фона")
    val colourTintHint = t("Greys of backgrounds and text, lightness stays", "Серые фоны и текст, светлота остаётся")
    val colourSeed = t("Main colour", "Основной цвет")
    val colourSeedHint = t("Material builds every colour from it", "Из него Material строит все цвета")
    val colourWallpaper = t("Wallpaper colours", "Цвета обоев")
    val colourWallpaperHint = t("As Android's own apps", "Как в приложениях Android")
    val colourStyle = t("Palette", "Палитра")
    val colourBlack = t("Black background", "Чёрный фон")
    val colourBlackHint = t("Pure black in dark mode, for OLED screens", "Чистый чёрный в тёмном режиме, для OLED-экранов")
    val m3Font = t("Material font", "Шрифт Material")
    val m3Floating = t("Floating bar", "Плавающая панель")
    val m3FloatingHint = t("The bottom bar as a rounded panel over the page", "Нижняя панель как скруглённая плашка над страницей")
    val m3FontHint = t("Google Sans or Roboto while the font is TikTok's", "Google Sans или Roboto, пока шрифт как в TikTok")
    val keyColours = t("Key colours", "Ключевые цвета")
    val keyColoursNote = t(
        "Each sets one palette by hand, as in Material Theme Builder. Auto: from the main colour.",
        "Каждый задаёт одну палитру вручную, как в Material Theme Builder. Авто: из основного цвета.",
    )
    val colourPrimary = t("Primary", "Основной")
    val colourSecondary = t("Secondary", "Вторичный")
    val colourTertiary = t("Tertiary", "Третичный")
    val colourNeutral = t("Neutral", "Нейтральный")
    val colourAuto = t("Auto", "Авто")
    val colourDefault = t("Default", "По умолчанию")
    val colourReset = t("Reset colours", "Сбросить цвета")
    val colourHue = t("Hue", "Оттенок")
    val colourSaturation = t("Saturation", "Насыщенность")
    val colourBrightness = t("Brightness", "Яркость")
    val colourHex = t("Colour code", "Код цвета")
    val colourHexHint = t("For example FE2C55", "Например FE2C55")
    val colourReady = t("Ready colours", "Готовые цвета")
    val themeLight = t("Light", "Светлая")
    val themeDark = t("Dark", "Тёмная")
    val themeApply = t("Apply and restart TikTok", "Применить и перезапустить TikTok")
    val themeNote = t(
        "Colours apply after a restart. The theme follows TikTok's light or dark mode.",
        "Цвета применяются после перезапуска. Тема следует светлому или тёмному режиму TikTok.",
    )
    val themeOldAndroid = t("Android 11 or newer is needed for the full theme; here only some colours change.", "Для полной темы нужен Android 11 или новее, здесь поменяется только часть цветов.")
    fun paletteStyle(id: String) = when (id) {
        "vibrant" -> t("Vibrant", "Яркая")
        "expressive" -> t("Expressive", "Выразительная")
        "fidelity" -> t("True to the colour", "Точная")
        "monochrome" -> t("Monochrome", "Монохром")
        else -> t("Calm", "Спокойная")
    }
    val previewFollow = t("Follow", "Подписаться")
    val previewTitle = t("For you", "Рекомендации")
    val tiktokRed = t("TikTok's", "Как в TikTok")
    val avatarProfile = t("Avatar opens the profile", "Аватарка открывает профиль")
    val avatarProfileHint = t("In the feed, even if the author posted a story. The story opens from the avatar on the profile", "Игнорирует открытие истории")
    val soundSeek = t("Seek bar for sounds", "Перемотка звуков")
    val soundSeekHint = t("Time, length and seeking on a sound's page and in favourite sounds", "Время, длина и перемотка на странице звука и в избранных звуках")
    val timecodes = t("Clickable times in comments", "Кликабельные таймкоды")
    val timecodesHint = t("A tap on \"1:23\" in a comment takes the video there", "Нажатие на 1:23 в комментарии перематывает видео")
    val timeDisplay = t("Time display", "Отображение времени")
    val timeDisplayHint = t("How post and comment times look", "Как показывать время постов и комментариев")
    val timeStyleTitle = t("Format", "Формат")
    val timeTikTok = t("As in TikTok", "Как в TikTok")
    val timeExact = t("Date and time", "Дата и время")
    val timeDate = t("Date only", "Только дата")
    val timeNumeric = t("In numbers", "Числами")
    val timeBoth = t("Ago and date", "Сколько назад и дата")
    val timePreview = t("Preview", "Предпросмотр")
    val timeNote = t(
        "Applies to comments, replies and wherever TikTok writes \"ago\". Open screens update when you return to them.",
        "Действует в комментариях, ответах и везде, где TikTok пишет «назад». Открытые экраны обновятся, когда вы к ним вернётесь.",
    )
    val sampleAgo = t("1d ago", "1 дн.")
    val sampleOld = t("2y ago", "2 г.")

    val sectionInterface = t("Interface", "Интерфейс")
    val hideLiveButton = t("Hide the LIVE button", "Скрыть кнопку LIVE")
    val hideLiveButtonHint = t("At the top of the feed", "Вверху ленты")
    val hideShop = t("Hide Shop", "Скрыть «Магазин»")
    val hideShopHint = t("The Shop tabs, where TikTok has them", "Вкладки магазина, где они есть")
    val hideSurveys = t("Hide \"Interesting / Not interested\"", "Скрыть «Интересно / Неинтересно»")
    val hideSurveysHint = t("And other surveys under videos", "И другие опросы под видео")
    val hideHints = t("No hint bubbles", "Без подсказок")
    val hideHintsHint = t("Like \"Try adding a sticker\"", "Вроде «Попробуйте добавить стикер»")
    val noBreaks = t("No break reminders", "Без напоминаний о перерыве")
    val noBreaksHint = t(
        "Screen time and \"take a break\" prompts in the feed. A passcode limit set by a parent stays",
        "Экранное время и «сделайте перерыв» в ленте. (те ограничения с пинкодом останутся)",
    )
    val restartToApply = t("LIVE and Shop change after TikTok restarts.", "Кнопка LIVE и «Магазин» меняются после перезапуска TikTok.")

    val sectionExperiments = t("Experiments", "Эксперименты")
    val abFlags = t("A/B experiments", "A/B-эксперименты")
    val abFlagsHint = t("Features TikTok is testing on some accounts", "Функции, которые TikTok проверяет на части аккаунтов")
    val flagsApply = t("Change experiments", "Менять эксперименты")
    val flagsApplyHint = t("Off: everything as TikTok decided, the ticks stay saved", "Выкл.: всё как решил TikTok, галочки сохраняются")
    val flagsOnlyChanged = t("Only changed and preset", "Только изменённые и пресет")
    val presetRecommended = t("Recommended preset", "Рекомендованный пресет")
    val presetRecommendedHint = t(
        "Tried experiments: the new profile, 3x speed, reposts with replies and more. Your ticks win over it",
        "Проверенные эксперименты: новый профиль, скорость 3×, репосты с ответами и другое. Ваши галочки важнее",
    )
    val flagsReset = t("Clear my ticks", "Сбросить мои галочки")
    val flagsNote = t(
        "A tick means the experiment is on; tap a value to change it, hold any row to type one. Changes work after a restart. " +
            "After three crashes in a row the changes stop being applied.",
        "Галочка — эксперимент включён; нажмите на значение, чтобы изменить, удержите любую строку, чтобы ввести своё. " +
            "Работает после перезапуска. После трёх падений подряд изменения перестанут применяться.",
    )
    val flagsLoading = t("Reading TikTok's list", "Читаю список TikTok")
    val flagsNone = t("TikTok's list of experiments was not found", "Список экспериментов TikTok не найден")
    fun flagsCount(all: Int, changed: Int) = t("$all experiments, $changed changed", "Экспериментов: $all, изменено: $changed")
    fun flagsChanged(n: Int) = t("$n changed", "Изменено: $n")
    fun flagOwn(on: Boolean, changed: Boolean, preset: Boolean) =
        t("TikTok: ${if (on) "on" else "off"}", "У TikTok: ${if (on) "вкл." else "выкл."}") +
            when {
                changed -> t(" · changed", " · изменено")
                preset -> t(" · preset", " · пресет")
                else -> ""
            }
    val testTools = t("Test tools", "Тест-инструменты")
    val testToolsHint = t("Request monitor, realtime, API list. From the next start", "Монитор запросов, реалтайм, список API. Со следующего запуска")
    val testToolsOpen = t("Open test tools", "Открыть тест-инструменты")
    val testToolsOpenHint = t("Monitor, requests, realtime, router", "Монитор, запросы, реалтайм, роутер")
    val testToolsRestart = t("Restart to start them", "Перезапустить, чтобы включить")
    val flagsAb = t("A/B on/off", "A/B вкл/выкл")
    val flagsAll = t("All flags", "Все флаги")
    val flagBack = t("Back to TikTok's", "Вернуть как у TikTok")
    fun flagValue(type: String, own: String?, changed: Boolean, preset: Boolean) =
        type + (own?.let { t(" · TikTok: $it", " · у TikTok: $it") } ?: "") +
            when {
                changed -> t(" · changed", " · изменено")
                preset -> t(" · preset", " · пресет")
                else -> ""
            }
    fun flagEditNote(type: String, own: String?) =
        t("Type $type. TikTok's: ${own ?: "unknown"}", "Тип $type. У TikTok: ${own ?: "неизвестно"}") +
            when (type) {
                "OBJECT" -> t(". JSON: the fields given replace TikTok's", ". JSON: указанные поля заменят поля TikTok")
                "STRING_ARRAY" -> t(". A JSON array or comma-separated", ". JSON-массив или через запятую")
                else -> ""
            }
    fun flagBad(type: String) = when (type) {
        "BOOLEAN" -> t("true or false", "true или false")
        "INT", "LONG" -> t("A whole number", "Целое число")
        "DOUBLE", "FLOAT" -> t("A number, like 1.5", "Число, например 1.5")
        "OBJECT" -> t("A JSON object: {\"field\": value}", "JSON-объект: {\"поле\": значение}")
        else -> t("Not a valid value", "Неверное значение")
    }
    val flagsTurnedOff = t(
        "A/B experiments are not changed now: TikTok closed with an error three times in a row",
        "A/B-эксперименты больше не меняются: TikTok трижды подряд закрылся с ошибкой",
    )

    val copyCommentText = t("Copy text", "Копировать текст")
    val commentCopied = t("Comment copied", "Комментарий скопирован")
    val copyDescription = t("Copy description", "Копировать описание")
    val noDescription = t("This post has no description", "У этой публикации нет описания")
    val boostVideo = t("Boost numbers", "Накрутить")
    val boostVideoNote = t(
        "Seen only on this phone. 0 or nothing gives the real number back",
        "Видно только на этом телефоне. 0 или пустое поле вернёт настоящее число",
    )
    val statLikes = t("Likes", "Лайки")
    val statComments = t("Comments", "Комментарии")
    val statSaves = t("Saves", "Сохранения")
    val statShares = t("Shares", "Пересылки")
    val boostLikes = t("Boost likes", "Накрутить лайки")
    val boostReplies = t("Boost replies", "Накрутить ответы")
    val boostHint = t("A number like 1500 or 1.5k; 0 gives the real one back", "Число, например 1500 или 1.5к; 0 вернёт настоящее")
    val boostWrong = t("That's not a number", "Это не число")
    val ownProfile = t("My profile", "Свой профиль")
    val ownProfileHint = t("Verified check and numbers, seen only by you", "Галочка и цифры, видно только вам")
    val ownVerified = t("Verified check", "Галочка")
    val ownVerifiedHint = t("Next to your @username, as on verified accounts", "Рядом с @username, как у подтверждённых аккаунтов")
    val ownSheetHint = t("A number like 1500 or 1.5k; an empty field gives the real one back", "Число, например 1500 или 1.5к; пустое поле вернёт настоящее")
    val ownRestartNote = t("Your profile shows the change after TikTok restarts.", "Профиль покажет изменения после перезапуска TikTok.")
    val ownFollowers = t("Followers", "Подписчики")
    val ownFollowing = t("Following", "Подписки")
    val ownLikes = t("Likes", "Лайки")
    val ownReal = t("real", "настоящее")
    val ownReset = t("Show the real ones", "Вернуть настоящие")
    val ownNote = t(
        "Only this phone shows it: TikTok and other people see the real profile. A number like 1500 or 1.5k; an empty field gives the real one back.",
        "Это видно только на этом телефоне: TikTok и другие люди видят настоящий профиль. Число вроде 1500 или 1.5к, пустое поле вернёт настоящее.",
    )
    val ownSignedOut = t("Sign in to TikTok first", "Сначала войдите в TikTok")
    val ownPreview = t("How it looks", "Как это выглядит")
    val sectionPrivacy = t("Privacy", "Приватность")
    val deleted = t("Unsent messages", "Удалённые сообщения")
    val deletedMenuHint = t("Keep messages the other person unsends", "Сохранять то, что удалил собеседник")
    val preview = t("Preview", "Предпросмотр")
    val previewDeleted = "ghbdtn"
    val previewHello = t("hi", "привет")
    val deletedAlpha = t("Unsent message visibility", "Прозрачность удалённого")
    val deletedNote = t(
        "Kept messages live only on this phone and the other person doesn't know. Your own unsent messages stay unsent.",
        "Сохранённое есть только на этом телефоне, собеседник об этом не узнает. Ваши собственные удалённые сообщения остаются удалёнными.",
    )
    val keepDeleted = t("Keep unsent messages", "Сохранять удалённые")
    val keepDeletedHint = t(
        "A message the other person unsends stays in the chat, faded. Only on this phone",
        "Сообщение, которое собеседник удалил, остаётся в чате полупрозрачным. Только на этом телефоне",
    )
    val gameScore = t("Score in chat games", "Счёт в играх")
    val gameScoreHint = t("What the chat gets after Flap Friends, Stack High and others", "Что уйдёт в чат после Flap Friends, Stack High и других")
    val gameScoreReal = t("real", "настоящий")
    val gameScoreField = t("For example, 9999", "Например, 9999")
    val gameScoreNote = t(
        "Goes to the chat instead of your real score when you leave a game. Score at least one point: a game left with zero is sent as it is. " +
            "Doesn't work for camera games: their score is part of the video. No limit: a huge number comes out negative.",
        "Уйдёт в чат вместо настоящего счёта, когда вы выйдете из игры. Наберите хотя бы одно очко: ноль отправится как есть. " +
            "В играх с камерой не работает: там счёт прямо на видео. Без лимита: огромное число уйдёт в минус.",
    )
    val gameScoreBad = t("A whole number other than 0", "Целое число, не 0")
    val gameScoreOff = t("Send the real score", "Отправлять настоящий")
    val device = t("Device ID", "ID устройства")
    val deviceHint = t("What TikTok recognises this phone by", "тикток связывает аккаунт(ы) с этим телефоном по ID")
    val ownAndroidId = t("Own Android ID", "Свой Android ID")
    val ownAndroidIdHint = t("TikTok gets a random Android ID and DRM id instead of the phone's", "TikTok получает случайные Android ID и DRM ID вместо настоящих")
    val currentId = t("Android ID TikTok sees", "Android ID, который видит TikTok")
    val newDevice = t("New device", "Новое устройство")
    val newDeviceHint = t("New ids and TikTok starts from scratch", "Новые ID, и TikTok начинает с нуля")
    val newDeviceTitle = t("Make TikTok see a new phone?", "Сделать так, чтобы TikTok видел новый телефон?")
    val newDeviceText = t(
        "TikTok gets new ids and all of its data on this phone is deleted: you will be signed out, drafts and downloads " +
            "inside TikTok are lost, and TikTok may ask to confirm your account. The mod's settings stay. TikTok restarts.",
        "TikTok получит новые ID, а все его данные на телефоне будут удалены: вы выйдете из аккаунта, черновики и " +
            "загрузки внутри TikTok пропадут, TikTok может попросить подтвердить аккаунт. Настройки мода сохранятся. TikTok перезапустится.",
    )
    val newDeviceGo = t("Reset", "Сбросить")
    val deviceNote = t(
        "TikTok remembers the phone on first start and keeps it in its data, so a new ID only counts after \"New device\".",
        "TikTok запоминает телефон при первом запуске и хранит это в своих данных, поэтому новый ID начинает действовать только после «Нового устройства».",
    )
    val ghost = t("Ghost mode", "Режим призрака")
    val ghostHint = t("Others don't see that you are online, typing, reading, visiting", "Другие не видят, что вы в сети, печатаете, читаете, заходили")
    val ghostParts = t("What to hide", "Что скрывать")
    val ghostOnline = t("Online status", "Статус «в сети»")
    val ghostTyping = t("\"Typing…\"", "«Печатает…»")
    val ghostRead = t("Reading messages", "Чтение сообщений")
    val ghostReadHint = t(
        "Chats don't show \"Seen\". Messages may stay unread on your other devices",
        "У собеседника не появится «Просмотрено». На других ваших устройствах сообщения могут остаться непрочитанными",
    )
    val ghostProfile = t("Profile visits", "Просмотры профилей")
    val ghostProfileHint = t("You don't appear in profile view history", "Вас не будет в истории просмотров профиля")
    val ghostStory = t("Story views", "Просмотры историй")
    val ghostStoryHint = t("You don't appear among story viewers", "Вас не будет среди зрителей истории")
    val ghostLive = t("LIVE views", "Просмотры эфиров")
    val ghostLiveHint = t(
        "You don't enter the viewer list. Chat and gifts in LIVE may not work",
        "Вы не попадаете в список зрителей. Чат и подарки в эфире могут не работать",
    )
    val ghostNote = t(
        "The mod doesn't tell TikTok these things. Nothing changes on your side. " +
            "If you still show as online, turn off \"Activity status\" in TikTok's privacy settings.",
        "Мод не сообщает об этом TikTok. У вас самих ничего не меняется. " +
            "Если статус «в сети» всё равно виден, выключите «Статус активности» в настройках конфиденциальности TikTok.",
    )
    val analytics = t("Analytics", "Аналитика")
    val limited = t("Limited", "Ограничено")
    val telemetryMenuHint = t("What TikTok and its trackers may send", "Что могут отправлять TikTok и трекеры")
    val telemetryParts = t("What to send", "Что отправлять")
    val telemetryAppLog = t("TikTok's event log", "Журнал событий TikTok")
    val telemetryAppLogHint = t(
        "What you watch and tap, and for how long. TikTok builds For You from it, so recommendations get worse without it",
        "Что вы смотрите и нажимаете, и как долго. По нему TikTok подбирает рекомендации, без него они станут хуже",
    )
    val telemetryAppsFlyer = t("AppsFlyer", "AppsFlyer")
    val telemetryAppsFlyerHint = t("Ad attribution: which ads brought you to TikTok", "Рекламная атрибуция: какая реклама привела вас в TikTok")
    val telemetryFirebase = t("Firebase Analytics", "Firebase Analytics")
    val telemetryFirebaseHint = t("Google's app analytics", "Аналитика приложений от Google")
    val noTelemetryNote = t(
        "Whatever is switched off stays on the phone. Signing in and the feed keep working either way.",
        "Выключенное остаётся на телефоне. Вход и лента работают в любом случае.",
    )

    val filters = t("Feed filters", "Фильтры ленты")
    val filtersHint = t("Hide LIVE, photos, AI, words, languages, authors", "Скрывать эфиры, фото, ИИ, слова, языки, авторов")
    val sectionHide = t("Hide in the feed", "Скрывать в ленте")
    val hideLive = t("LIVE", "Прямые эфиры")
    val hidePhotos = t("Photo posts", "Фото-посты")
    val hideStories = t("Stories", "Истории")
    val hidePaid = t("Paid content and series", "Платный контент и сериалы")
    val hideAi = t("Made with AI", "Сделанное с ИИ")
    val hideAiHint = t("Posts TikTok labels as AI", "Посты, которые TikTok пометил как ИИ")
    val sectionLanguages = t("Description language", "Язык описания")
    val addLanguage = t("Language: English or en", "Язык: русский или ru")
    val sectionCountries = t("Country of the post", "Страна публикации")
    val addCountry = t("Country: France or FR", "Страна: Франция или FR")
    val onlyThese = t("Only these", "Только эти")
    val hideThese = t("Hide these", "Скрывать эти")
    val unknownStays = t("Posts TikTok gives no data for stay", "Посты, о которых TikTok этого не сообщает, остаются")
    val sectionAuthors = t("Hidden authors", "Скрытые авторы")
    val addAuthor = t("Username", "Ник")
    val sectionSounds = t("Hidden sounds", "Скрытые звуки")
    val soundsHint = t("Add one with Share → Filter on a post", "Добавить: «Поделиться» → «Фильтр» на посте")
    val minSeconds = t("Not shorter than, seconds", "Не короче, секунд")
    val maxSeconds = t("Not longer than, seconds", "Не длиннее, секунд")
    val filterPost = t("Filter", "Фильтр")
    val hideAuthor = t("Hide this author", "Скрывать этого автора")
    val hideSound = t("Hide this sound", "Скрывать этот звук")
    val filterAdded = t("Hidden from new feed pages", "Скрыто в новых страницах ленты")
    val noDoubleTap = t("No double tap", "Без двойного тапа")
    val noDoubleTapHint = t("A tap pauses at once, two taps don't like", "Пауза сразу по нажатию, два нажатия не ставят лайк")
    val edgeSeek = t("Seek by the edges", "Перемотка по краям")
    val edgeSeekHint = t("Two taps at the left or right edge", "Два нажатия у левого или правого края")
    val edgeSeekOn = t("Seek with two taps", "Перематывать двумя нажатиями")
    val edgeSeekStep = t("One double tap seeks", "Одно двойное нажатие")
    fun seconds(n: Int) = t("$n s", "$n с")
    fun secondsOf(ms: Int) = "%.1f".format(ms / 1000f).let { t("$it s", "$it с") }
    val edgeSeekNote = t(
        "At the edges a single tap waits a moment for a second one, also with \"No double tap\".",
        "У краёв одно нажатие ждёт второго и с «Без двойного тапа».",
    )
    // Profile look
    val profileLook = t("Profiles", "Профили")
    val profileLookHint = t("Exact numbers, grid columns, hidden counts", "Точные числа, колонки, скрытые счётчики")
    val profileColumns = t("Video grid columns", "Колонок в сетке видео")
    val exactCounts = t("Exact numbers", "Точные числа")
    val exactCountsHint = t("1 234 567 instead of 1.2M", "1 234 567 вместо 1.2M")
    val hideCounts = t("Hide others' counts", "Скрыть чужие счётчики")
    val hideCountsHint = t("Followers, following and likes show a dash", "Подписчики, подписки и лайки — прочерк")
    val profileNote = t("Columns change after a restart.", "Колонки меняются после перезапуска.")

    // Loaders
    val loaders = t("Loading animation", "Анимация загрузки")
    val loadersHint = t("Instead of TikTok's two dots", "Вместо двух точек TikTok")
    val loaderTikTok = t("TikTok", "TikTok")
    val loaderShapes = t("Shapes", "Фигуры")
    val loaderDots = t("Dots", "Точки")
    val loaderImage = t("Picture", "Картинка")
    val loaderMotion = t("Motion", "Движение")
    val loaderSize = t("Size", "Размер")
    val loaderSpeed = t("Speed", "Скорость")
    val loaderPick = t("Choose a picture", "Выбрать картинку")
    val loaderPickBad = t("Not a picture", "Это не картинка")
    val loaderPull = t("Pulled down", "Потянуть вниз")
    val loaderNote = t("Shapes and dots take the theme's colours.", "Фигуры и точки берут цвета темы.")
    val motionSpin = t("Spin", "Вращение")
    val motionBounce = t("Bounce", "Прыжки")
    val motionSwing = t("Swing", "Качание")
    val motionFlip = t("Flip", "Переворот")
    val motionBlink = t("Blink", "Мерцание")
    val motionStill = t("Still", "Без движения")
    val slow = t("Slow", "Медл.")
    val normal = t("Normal", "Обычно")
    val fast = t("Fast", "Быстро")

    // Start screen
    val splash = t("Start screen", "Заставка")
    val splashHint = t("Shown while TikTok starts", "Пока TikTok запускается")
    val splashTikTok = t("TikTok", "TikTok")
    val splashRiba = t("Riba", "Riba")
    val splashImage = t("Picture", "Картинка")
    val splashBack = t("Background", "Фон")
    val splashTheme = t("Theme", "Тема")
    val splashBlack = t("Black", "Чёрный")
    val splashWhite = t("White", "Белый")
    val splashAccent = t("Accent", "Акцент")
    val splashTime = t("How long", "Длительность")
    val splashPreview = t("Show now", "Показать сейчас")
    val splashNote = t("From the next start of TikTok.", "Со следующего запуска TikTok.")

    // App icon
    val appIcon = t("App icon", "Иконка приложения")
    val appIconHint = t("On the home screen", "На рабочем столе")
    val appIconNone = t("This build has no icons to choose. Patch TikTok again.", "В этой сборке нет иконок. Пропатчите TikTok заново.")
    val appIconNote = t(
        "The launcher may take a moment, and an icon on the home screen may need to be put back.",
        "Лаунчер обновится не сразу, ярлык на рабочем столе может пропасть — добавьте заново.",
    )
    fun iconName(name: String) = when (name) {
        "riba" -> "Riba"
        "light" -> t("Light", "Светлая")
        "mono" -> t("Mono", "Моно")
        "pink" -> t("Pink", "Розовая")
        "cyan" -> t("Cyan", "Бирюзовая")
        "tiktok" -> "TikTok"
        else -> name
    }

    val uploadQuality = t("Upload in better quality", "Загрузка в лучшем качестве")
    val uploadQualityHint = t("Your videos are compressed less; uploads get bigger. After a restart", "Ваши видео сжимаются меньше, файлы больше. После перезапуска")
    val sponsorBlock = t("SponsorBlock", "Спонсорблок")
    val sponsorBlockHint = t("Skips ads by words in the subtitles", "Пропускает рекламу по словам в субтитрах")
    val adSkip = t("Skip ads in videos", "Пропускать рекламу в видео")
    val adSkipNote = t(
        "A word from the list gives the ad away, and the whole ad is skipped. Works in videos with subtitles, even when they are hidden.",
        "Слово из списка выдаёт рекламу, и она пропускается целиком. Работает в видео с субтитрами, даже если они скрыты.",
    )
    val adWords = t("Ad words", "Рекламные слова")
    val adAddWord = t("Word or phrase", "Слово или фраза")
    val adWordsNote = t("Found with endings and small mistakes too. Skipped something that is no ad? The message shows the word: remove it here", "Находятся и с окончаниями, и с небольшими ошибками. Пропустило не рекламу? Слово видно в сообщении, уберите его здесь")
    val adWordsReset = t("Drop my edits", "Убрать мои правки")
    val adListUpdate = t("Update from the server", "Обновить с сервера")
    fun adList(date: String?, n: Int): String {
        val word = when {
            n % 10 == 1 && n % 100 != 11 -> "слово"
            n % 10 in 2..4 && n % 100 !in 12..14 -> "слова"
            else -> "слов"
        }
        val count = t(if (n == 1) "1 word" else "$n words", "$n $word")
        return if (date == null) t("Built-in list · $count", "Встроенный список · $count") else t("List of $date · $count", "Список от $date · $count")
    }
    val adListUpdating = t("Updating…", "Обновляю…")
    val adListSame = t("The list is up to date", "Список уже свежий")
    fun adListUpdated(added: Int, removed: Int) = t("List updated: +$added, −$removed", "Список обновлён: +$added, −$removed")
    val adListFailed = t("The server did not answer. Try again later", "Сервер не ответил. Попробуйте позже")
    val adListNote = t(
        "The list comes from the server at the first start and after each update of the mod. Your own edits stay on top of it.",
        "Список приходит с сервера при первом запуске и после каждого обновления мода. Ваши правки остаются поверх него.",
    )
    val adSkipped = t("Ad skipped", "Реклама пропущена")
    val adGoBack = t("Go back", "Вернуть")
    val subtitles = t("Subtitles", "Субтитры")
    val subtitlesOriginal = t("original", "оригинал")
    val subtitlesAuto = t("automatic", "автоматические")
    val subtitlesCopy = t("Copy text", "Скопировать текст")
    val subtitlesSave = t("Save as .srt", "Скачать .srt")
    val subtitlesSaveHint = t("To Download/TikTok Riba", "В Download/TikTok Riba")
    val subtitlesSaved = t("Subtitles saved", "Субтитры сохранены")
    val subtitlesFailed = t("Could not load the subtitles", "Не удалось загрузить субтитры")
    val saveCommentPhoto = t("Save photo", "Сохранить фото")
    val saveCommentVoice = t("Save voice", "Сохранить голосовое")
    val savedVoice = t("Voice comment saved", "Голосовой комментарий сохранён")
    val sectionWords = t("Words and hashtags", "Слова и хэштеги")
    val wordsHint = t("Posts whose description has any of these are hidden", "Посты, в описании которых есть любое из них, скрываются")
    val addWord = t("Add a word or #hashtag", "Добавить слово или #хэштег")
    val add = t("Add", "Добавить")
    val sectionNumbers = t("Numbers, age and length", "Цифры, возраст и длина")
    val minLikes = t("At least this many likes", "Не меньше лайков")
    val minViews = t("At least this many views", "Не меньше просмотров")
    val maxAgeDays = t("Not older than, days", "Не старше, дней")
    val numbersHint = t("0 or empty: no limit", "0 или пусто: без ограничения")
    val filtersNote = t("Filters apply to new feed pages as they load.", "Фильтры действуют на новые страницы ленты по мере загрузки.")

    val sectionChats = t("Messages", "Сообщения")
    val on = t("On", "Вкл.")
    val streaks = t("Streaks", "Огоньки")
    val streaksHint = t("Streaks in direct messages keep going on their own", "Серии в личных сообщениях продлеваются сами")
    val autoStreak = t("Keep streaks going", "Продлевать огоньки")
    val autoStreakHint = t(
        "When a streak needs your part today, the mod sends the spark for you",
        "Если серии нужна ваша часть сегодня, мод отправит искру за вас",
    )
    val streaksNote = t(
        "Works while TikTok is open or in the background, at most once a day per chat. " +
            "The spark is TikTok's own, the one the chat button sends, and the other person sees it.",
        "Работает, пока TikTok открыт или в фоне, не чаще раза в день на чат. " +
            "Искра родная: её же отправляет кнопка в чате, и собеседник её видит.",
    )
    val sectionYourStreaks = t("Your streaks", "Ваши серии")
    val loading = t("Loading…", "Загружаю…")
    val streaksEmpty = t("No streaks yet", "Серий пока нет")
    val signedOut = t("Sign in to TikTok first", "Сначала войдите в аккаунт TikTok")
    fun streakDays(days: Int) = t("$days days", "$days дн.")
    val streakSafe = t("kept for today", "сегодня уже продлена")
    fun streakAtRisk(until: String) = t("needs a spark by $until", "продлить до $until")
    fun todayAt(time: String) = t("today, $time", "сегодня, $time")
    fun tomorrowAt(time: String) = t("tomorrow, $time", "завтра, $time")
    val streaksListNote = t("Switch a chat off to leave its streak to you.", "Выключите чат, чтобы продлевать его серию самому.")
    val sectionDevSend = t("Send a spark now (dev build)", "Отправить искру сейчас (dev-сборка)")
    fun sparkTo(who: String) = t("Spark to $who", "Искра: $who")
    val streakLost = t("ended", "закончилась")
    val streakNone = t("not started", "не началась")
    val sectionDev = t("Testing (dev build)", "Проверка (dev-сборка)")
    val sparkSelf = t("Send a spark to myself", "Отправить искру себе")
    val sparkSelfHint = t("The same call auto-streak makes", "Тот же вызов, что делает автопродление")
    val sparkHere = t("Send a spark to this chat?", "Отправить искру в этот чат?")
    val send = t("Send", "Отправить")
    val cancel = t("Cancel", "Отмена")
    val sparkSent = t("Spark sent", "Искра отправлена")
    fun sparkFailed(detail: String) = t("Not sent: $detail", "Не отправилось: $detail")
    val dumpStreaks = t("Write streaks to the diary", "Записать серии в журнал")

    val saveAvatar = t("Save profile photo", "Сохранить фото профиля")
    val savedAvatar = t("Profile photo saved", "Фото профиля сохранено")
    val more = t("More", "Ещё")
    val copyName = t("Copy name", "Скопировать имя")
    val copyBio = t("Copy bio", "Скопировать био")
    val copyUid = t("Copy UID", "Скопировать UID")
    val copyHandle = t("Copy @username", "Скопировать @ник")
    val copyTitle = t("Copy", "Копировать")
    val myBadge = t("My badge", "Мой бейдж")
    val myBadgeHint = t("Which badge others see next to your name", "Какой бейдж видят другие рядом с вашим именем")
    val badgesOwned = t("Your badges", "Ваши бейджи")
    val badgeNone = t("Don't show", "Не показывать")
    val badgeNoneHint = t("No badge next to your name", "Рядом с именем не будет бейджа")
    val badgesNote = t(
        "Badges are given by the TikTok Riba team. Others with the mod see the chosen one next to your @username.",
        "Бейджи выдаёт команда TikTok Riba. Выбранный бейдж видят рядом с вашим @ник другие пользователи мода.",
    )
    val badgeNotSaved = t("Couldn't save: no connection to the server", "Не сохранилось: нет связи с сервером")
    val tabBadges = t("Badges", "Бейджи")
    val tabFrames = t("Frames", "Рамки")
    val myFrame = t("Avatar frame", "Рамка аватарки")
    val myFrameHint = t("A frame others see around your avatar", "Рамка, которую другие видят вокруг вашей аватарки")
    val framesOwned = t("Your frames", "Ваши рамки")
    val frameNone = t("No frame", "Без рамки")
    val frameNoneHint = t("Just your avatar", "Только аватарка")
    val frameWorn = t("On now", "Надета")
    val frameTrying = t("Preview", "Примерка")
    val framePutOn = t("Put the frame on", "Надеть рамку")
    val frameTakeOff = t("Take the frame off", "Снять рамку")
    val framesEmpty = t(
        "No frames yet. Frames come from promo codes and the TikTok Riba team.",
        "Рамок пока нет. Их дают промокоды и команда TikTok Riba.",
    )
    val framesNote = t(
        "Tap a frame to try it on. Others with the mod see the one you put on around your avatar: in comments, under videos, on your profile and in chats.",
        "Нажмите на рамку, чтобы примерить. Надетую рамку видят вокруг вашей аватарки другие пользователи мода: в комментариях, под видео, в профиле и в чатах.",
    )
    val nameStyle = t("Name style", "Стиль имени")
    val nameStyleHint = t("Colour, gradient, glow and animation of your name", "Цвет, градиент, свечение и анимация вашего имени")
    val nameStyleOff = t("TikTok's", "Обычный")
    val nameStyleOn = t("Yours", "Свой")
    val nameStylePreview = t("How others see it", "Так видят другие")
    val nameStylePresets = t("Ready-made", "Готовые")
    val nameStyleColors = t("Your colours", "Свои цвета")
    val nameStyleColorsHint = t(
        "Up to four: two or more make a gradient. Tap a colour to change it, hold it to remove it.",
        "До четырёх: из двух и больше получится градиент. Нажмите на цвет, чтобы поменять, удерживайте, чтобы убрать.",
    )
    val nameStyleHex = t("Colour code", "Код цвета")
    val nameStyleHexHint = "#FE2C55"
    val nameStyleGlow = t("Glow", "Свечение")
    val nameStyleGlowHint = t("A soft light around the letters", "Мягкий свет вокруг букв")
    val nameStyleMotion = t("Animation", "Анимация")
    val motionNone = t("None", "Нет")
    val motionFlow = t("Flow", "Перелив")
    val motionShimmer = t("Shine", "Блик")
    val motionPulse = t("Pulse", "Пульс")
    val motionRainbow = t("Rainbow", "Радуга")
    fun motionName(animation: String) = when (animation) {
        "flow" -> motionFlow
        "shimmer" -> motionShimmer
        "pulse" -> motionPulse
        "rainbow" -> motionRainbow
        else -> motionNone
    }
    val needSupporter = t(
        "A gradient of two or more colours is for those who supported the mod. You can try it here; to save, pick one colour or get the supporter badge.",
        "Градиент из двух и больше цветов — для тех, кто поддержал мод. Здесь его можно примерить; чтобы сохранить, оставьте один цвет или получите бейдж саппортера.",
    )
    fun needEffect(animation: String) = t(
        "The \u201C${motionName(animation)}\u201D animation comes with an effect from a promo code. You can try it here; it is saved once you have the effect.",
        "Анимация «${motionName(animation)}» — это эффект, его дают промокоды. Здесь её можно примерить, сохранится она, когда эффект будет у вас.",
    )
    val howToGet = t("How to get it", "Как получить")
    val locked = t("not yours yet", "пока не ваше")
    val tabEffects = t("Effects", "Эффекты")
    val effectsOwned = t("Your effects", "Ваши эффекты")
    val effectsEmpty = t(
        "No effects yet. An effect unlocks an animation of your name: flow, shine, pulse or rainbow. Promo codes give them.",
        "Эффектов пока нет. Эффект открывает анимацию имени: перелив, блик, пульс или радугу. Их дают промокоды.",
    )
    val effectsNote = t(
        "Tap an effect to put it on your name in Name style.",
        "Нажмите на эффект, чтобы включить его в «Стиле имени».",
    )
    val catalog = t("You can get", "Можно получить")
    val catalogNote = t(
        "What the TikTok Riba team gives out now, and how. Frames can be tried on before you have them.",
        "Что сейчас раздаёт команда TikTok Riba и как это получить. Рамки можно примерить заранее.",
    )
    val frameNotYours = t("This frame is not yours yet", "Этой рамки у вас пока нет")
    val othersStyles = t("Others' styles and frames", "Стили и рамки других")
    val othersStylesHint = t(
        "Colours of names and avatar frames other people chose. Yours are always shown",
        "Цвета имён и рамки аватарок, которые выбрали другие. Ваши видны всегда",
    )
    val styleMotion = t("Animated names", "Анимация имён")
    val styleMotionHint = t("Off: names are drawn still, which saves battery", "Выключено: имена рисуются без движения, бережёт батарею")
    val looks = t("Looks", "Внешний вид")
    val nameStyleSave = t("Save", "Сохранить")
    val nameStyleReset = t("Back to TikTok's", "Вернуть обычный")
    val nameStyleSaved = t("Saved. Others will see it within 10 minutes", "Сохранено. Другие увидят в течение 10 минут")
    val nameStyleNote = t(
        "Everyone with TikTok Riba sees your name like this: in comments, under videos, on your profile and in chats.",
        "Так ваше имя видят все, у кого стоит TikTok Riba: в комментариях, под видео, в профиле и в чатах.",
    )
    val gotIt = t("Got it", "Понятно")
    val badgeWant = t("I want one too", "Хочу такой же")
    val badgeGet = t("Get the badge", "Получить бейдж")
    val supporterText = t(
        "This badge is for people who support TikTok Riba. Others with the mod see it next to your @username.",
        "Этот бейдж для тех, кто поддерживает TikTok Riba. Другие пользователи мода видят его рядом с вашим @ником.",
    )
    val donateFunpay = t("Buy on FunPay", "Купить через FunPay")
    val donateFunpayHint = t("You get a promo code for the badge after paying", "После оплаты придёт промокод на бейдж")
    val donateCrypto = t("Pay with crypto", "Купить за криптовалюту")
    val donateOther = t("Other ways to pay", "Другие способы")
    val donateTelegram = t("Message us on Telegram", "Написать нам в Telegram")
    val donateLoading = t("Loading the ways to pay…", "Загружаю способы оплаты…")
    val donateOffline = t("Couldn't load the ways to pay: no connection to the server", "Не удалось загрузить способы оплаты: нет связи с сервером")
    val donateNone = t("There is no way to pay right now. Watch t.me/tikriba for news.", "Сейчас купить нельзя. Новости в t.me/tikriba.")
    val donateRetry = t("Try again", "Повторить")
    val donateNote = t(
        "The money goes to the mod's development. The badge comes as a promo code, which you enter in Riba account.",
        "Деньги пойдут на разработку мода. Бейдж выдаётся промокодом, его вводят в «Riba аккаунт».",
    )
    val supportDev = t("Support the development", "Поддержать разработку")
    val searchSettings = t("Search settings", "Поиск по настройкам")
    val searchNothing = t("Nothing found", "Ничего не найдено")
    val supportDevHint = t("Ways to pay, and a badge for it", "Отправить свои кровные и получить бейдж")
    val supportText = t(
        "TikTok Riba is free and its code is open. If you want to help it grow, the ways are below. Those who support get the supporter badge.",
        "TikTok Riba это бесплатный мод для крутых, потрать несчастные 300 рублей и получи бейдж поддержки а может и бетки в будущем.",
    )
    val donateHaveCode = t("I have a promo code", "У меня есть промокод")
    val supporterOwned = t("You already have this badge", "Этот бейдж у вас уже есть")
    val ribaAccount = t("Riba account", "Riba аккаунт")
    val ribaSignIn = t("Sign in to Riba", "Входить в Riba")
    val ribaSignInHint = t("Badges, promo codes, reports", "Значки, промокоды, жалобы")
    val ribaSignInNote = t(
        "To prove the account is yours, the mod leaves a comment of a few random words under one video and deletes it a few seconds later. Off: other people's badges and marks are still shown.",
        "Чтобы доказать, что аккаунт ваш, мод оставляет под одним видео комментарий из нескольких случайных слов и через пару секунд удаляет его. Если выключить, чужие значки и метки всё равно видны.",
    )

    val setupTitle = t("First start", "Первый запуск")
    val setupWelcome = t("Welcome to TikTok Riba", "Добро пожаловать в TikTok Riba")
    val setupText = t(
        "TikTok hasn't started yet. Choose a few things now; everything else is in TikTok's settings, under TikTok Riba.",
        "TikTok ещё не запускался. Выберите пару вещей сейчас, остальное в настройках TikTok, раздел TikTok Riba.",
    )
    val setupThemeNote = t("Colours and the font are in the menu later.", "Цвета и шрифт потом в меню.")
    val setupDeviceNote = t(
        "Turn the own Android ID on now if you want it: TikTok hasn't seen this phone yet.",
        "Свой Android ID лучше включать сейчас, пока TikTok ещё не видел этот телефон.",
    )
    val setupStart = t("Start TikTok", "Запустить TikTok")
    val setupBegin = t("Set up", "Настроить")
    val setupSkip = t("Skip and start TikTok", "Пропустить и запустить TikTok")
    val setupNext = t("Next", "Далее")
    val setupBack = t("Back", "Назад")
    fun setupStep(n: Int, of: Int) = t("Step $n of $of", "Шаг $n из $of")
    val setupPointAds = t("No ads and sponsored videos", "Без рекламы и спонсорских видео")
    val setupPointLook = t("Material 3, your colours, icon and loaders", "Material 3, свои цвета, иконка и лоадеры")
    val setupPointLangs = t("Languages, badges and fish in Riba", "Языки, бейджи и рибки в Riba")
    val setupLookTitle = t("Look", "Внешний вид")
    val setupLookHint = t("How TikTok will look. Colours, the font and the icon are in the menu.", "Как будет выглядеть TikTok. Цвета, шрифт и иконка — потом в меню.")
    val setupFeedTitle = t("Feed", "Лента")
    val setupFeedHint = t("What you watch and how.", "Что смотреть и как.")
    val setupPrivacyTitle = t("Privacy", "Приватность")
    val setupPrivacyHint = t("Best decided now, before TikTok first starts.", "Лучше решить сейчас, до первого запуска TikTok.")
    val setupAccountTitle = t("Riba account", "Riba аккаунт")
    val setupAccountHint = t("Badges, frames, languages and fish. Optional.", "Бейджи, рамки, языки и рибки. По желанию.")
    val setupLater = t("All of this can be changed later.", "Всё это можно поменять потом.")
    val setupAgain = t("First-start screen", "Экран первого запуска")
    val setupAgainHint = t("Shown again on the next start", "Покажется при следующем запуске")
    val accountStatus = t("Status", "Статус")
    val myStyle = t("My style", "Мой стиль")
    val othersLooks = t("Other people's styles", "Чужие стили")
    val fishOpenHistory = t("History", "История")
    val fishOf = t("fish", "рибок")
    val accountSignedOut = t("Not signed in to Riba", "Не вошёл в Riba")
    val accountSignedOutHint = t("Turn on signing in under Privacy; it takes a minute", "Включи вход в Riba в настройках, это займёт минуту")
    val accountCopyUid = t("Tap to copy the UID", "Нажми, чтобы скопировать UID")
    val accountTikTok = t("TikTok account", "Аккаунт TikTok")
    val accountServer = t("Riba server", "Сервер Riba")
    val accountConnected = t("connected", "подключён")
    val accountOffline = t("no connection", "нет связи")
    val accountRole = t("Role", "Роль")
    val roleAdmin = t("admin", "админ")
    val accountScam = t("SCAM mark", "Метка SCAM")
    val scamYes = t("yes", "есть")
    val inventory = t("Inventory", "Инвентарь")
    val inventoryEmpty = t("Nothing here yet", "Пока пусто")
    val inventoryNote = t(
        "Your badges, avatar frames and name effects. They come from the market, promo codes and the TikTok Riba team; tap one to see it.",
        "Ваши бейджи, рамки аватарки и эффекты имени. Их можно купить в маркете за рибки, получить по промокоду или от команды TikTok Riba.",
    )
    val avatarShape = t("Avatar shape", "Форма аватарок")
    val avatarShapeHint = t("A circle, a Material 3 shape or the hammer", "Круг, фигура Material 3 или молоток")
    val avatarShapeNote = t("Applies to avatars everywhere in TikTok. Scroll or reopen a screen to see it.", "Меняет аватарки по всему TikTok. Пролистай или открой экран заново, чтобы увидеть.")
    fun avatarShapeName(key: String) = when (key) {
        "circle" -> t("Circle", "Круг")
        "squircle" -> t("Square", "Квадрат")
        "cookie4" -> t("Cookie 4", "Печенье 4")
        "cookie6" -> t("Cookie 6", "Печенье 6")
        "cookie9" -> t("Cookie 9", "Печенье 9")
        "clover" -> t("Clover", "Клевер")
        "flower" -> t("Flower", "Цветок")
        "sunny" -> t("Sunny", "Солнце")
        "burst" -> t("Burst", "Вспышка")
        "pentagon" -> t("Pentagon", "Пятиугольник")
        "triangle" -> t("Triangle", "Треугольник")
        "gem" -> t("Gem", "Ромб")
        "arch" -> t("Arch", "Арка")
        "oval" -> t("Oval", "Овал")
        "hammer" -> t("Hammer", "Молоток")
        else -> key
    }
    val fish = t("Fish", "Рибки")
    val fishHint = t("Earned in the mod, spent in the market", "Даются за активность, тратятся в маркете")
    val fishBalance = t("Balance", "Баланс")
    fun fishToday(n: Int, max: Int) = t("Today: $n of $max", "Сегодня: $n из $max")
    val fishFrozen = t("Balance frozen", "Баланс заморожен")
    val fishFrozenNote = t("Fish are not earned or spent until an admin unfreezes them.", "Рибки не начисляются и не тратятся, пока админ не разморозит.")
    val fishHow = t("How to get them", "Как получить")
    val fishDaily = t("A day in the mod", "День в моде")
    val fishLike = t("A like on your language", "Лайк на твоём языке")
    fun fishLikeHint(days: Int) = t("From accounts in Riba for $days+ days, once per person", "От аккаунтов в Riba от $days дн., один раз с человека")
    val fishLanguage = t("Your new language", "Твой новый язык")
    fun fishLanguageHint(n: Int) = t("From $n texts, one a day; taken back if removed", "От $n текстов, один в день; забирается при удалении")
    fun fishPerDay(n: Int) = t("Up to $n a day in all", "Не больше $n в день")
    val fishHistory = t("History", "История")
    val fishHistoryEmpty = t("Nothing yet", "Пока пусто")
    fun fishReason(reason: String) = when (reason) {
        "daily" -> fishDaily
        "language_like" -> t("Language like", "Лайк языка")
        "language_created" -> t("New language", "Новый язык")
        "purchase" -> t("Purchase", "Покупка")
        "admin" -> t("From the admins", "От админов")
        "reversal" -> t("Taken back", "Отозвано")
        else -> reason
    }
    val market = t("Market", "Маркет")
    val marketHint = t("Profile decorations for fish", "Декорации для профиля за рибки")
    val marketEmpty = t("Nothing on sale yet", "Пока ничего не продаётся")
    val marketOwned = t("Owned", "Есть")
    val kindBadge = t("Badge", "Бейдж")
    fun marketBuy(price: Int) = t("Buy for $price", "Купить за $price")
    fun marketConfirm(name: String, price: Int) = t("Buy \"$name\" for $price fish?", "Купить «$name» за $price рибок?")
    val marketDone = t("Bought, it's in your inventory", "Куплено, лежит в инвентаре")
    val marketPoor = t("Not enough fish", "Не хватает рибок")
    val marketOwnedAlready = t("You already have it", "Уже есть")
    val fishOffline = t("The server did not answer", "Сервер не ответил")
    val signInFirst = t("Sign in to Riba first", "Сначала войди в Riba аккаунт")
    val promoActivate = t("Activate a promo code", "Активировать промокод")
    val promoActivateHint = t("A code gives a badge, a frame or a name effect", "Промокод даёт бейдж, рамку или эффект имени")
    val promoTitle = t("Promo code", "Промокод")
    val promoIntro = t(
        "Enter the code you got after paying, from a TikTok Riba post or from the team. It adds a badge, a frame or a name effect to your inventory.",
        "Введите код, полученный после оплаты или от кого-то, и он добавит бейдж, рамку или эффект имени в ваш инвентарь.",
    )
    val promoNote = t("Each code works for an account once.", "(код можно активировать только один раз на аккаунт)")
    val promoShown = t("It is shown next to your name", "Он уже показан рядом с вашим именем")
    val promoInInventory = t("It is in your inventory", "Он лежит в инвентаре")
    val promoShowIt = t("Show it next to my name", "Показывать рядом с именем")
    val promoRedeemed = t("You already activated this promo code", "Вы уже активировали этот промокод")
    val promoPlaceholder = "XXXX-XXXX-XXXX"
    val promoSend = t("Activate", "Активировать")
    fun promoDone(badge: String) = t("Badge \u201C$badge\u201D is yours", "Бейдж «$badge» получен")
    fun promoFrameDone(frame: String) = t("Frame \u201C$frame\u201D is yours", "Рамка «$frame» получена")
    val promoFrameTry = t("Try it on", "Примерить")
    fun promoEffectDone(effect: String) = t("Effect \u201C$effect\u201D is yours", "Эффект «$effect» получен")
    val promoEffectUse = t("Put it on my name", "Включить на имени")
    val promoFrameInInventory = t("It is in your inventory, under Frames", "Она лежит в инвентаре, во вкладке «Рамки»")
    val promoNotFound = t("There is no such promo code", "Такого промокода нет")
    val promoUsed = t("This promo code has no activations left", "У этого промокода закончились активации")
    val promoOwned = t("You already have this badge. The code was not used up", "Этот бейдж у вас уже есть. Промокод не потрачен")
    val promoLimit = t("Too many tries. Wait a minute and try again", "Слишком много попыток. Подождите минуту")
    val promoOffline = t("No connection to the Riba server", "Нет связи с сервером Riba")
    val checkUpdates = t("Check for updates", "Проверить обновления")
    val checking = t("Checking…", "Проверяю…")
    val upToDate = t("No updates: you have the latest version", "Обновлений нет, у вас последняя версия")
    val checkFailed = t("Couldn't check: no connection to the server", "Не удалось проверить: нет связи с сервером")
    val updatesOff = t("This build doesn't check for updates", "Эта сборка не проверяет обновления")
    val updatesOffHint = t("Updates come with the next build", "Обновления придут со следующей сборкой")
    val updatesTitle = t("Updates", "Обновления")
    val updatesMenuHint = t("Version, what's new, feedback", "Версия, что нового, отзыв")
    val updatesLatest = t("You have the latest version", "У вас последняя версия")
    val updatesAvailable = t("An update is out", "Вышло обновление")
    val updatesFailed = t("Couldn't check", "Не удалось проверить")
    val updatesCheckedNow = t("Checked just now", "Проверено только что")
    fun updatesChecked(ago: String) = t("Checked $ago", "Проверено $ago")
    val updatesCheckAgain = t("Check again", "Проверить ещё раз")
    fun updateVersion(name: String) = t("Version $name", "Версия $name")
    val updateMandatory = t("required", "обязательное")
    val updatesThisBuild = t("This build", "Эта сборка")
    val updatesModVersion = t("TikTok Riba", "TikTok Riba")
    val updatesVersionCode = t("Build number", "Номер сборки")
    val updatesTikTok = t("TikTok inside", "TikTok внутри")
    val updatesChannel = t("Channel", "Канал")
    val channelStable = t("Stable", "Стабильный")
    val channelDev = t("Test builds", "Тестовые сборки")
    val updatesAuto = t("Check by itself", "Проверять самому")
    val updatesAutoHint = t("At start and every 10 minutes", "При запуске и каждые 10 минут")
    val updatesWhatsNew = t("What's new", "Что нового")
    val updatesHistoryEmpty = t("No releases yet", "Релизов пока нет")
    val updatesHistoryFailed = t("The server didn't answer", "Сервер не ответил")
    val updatesYours = t("yours", "у вас")
    val updatesMore = t("Show all", "Показать всё")
    val updatesLess = t("Show less", "Свернуть")
    val updatesChannelLink = t("Channel in Telegram", "Канал в Telegram")

    val feedback = t("Send feedback", "Оставить отзыв")
    val feedbackHint = t("A bug, an idea, anything", "Баг, идея, что угодно")
    val feedbackHeadline = t("Tell us", "Расскажите нам")
    val feedbackIntro = t(
        "The TikTok Riba team reads every message. For a bug, say what you did and what happened.",
        "Команда TikTok Riba читает каждое сообщение. Для бага напишите, что вы делали и что случилось.",
    )
    val feedbackBug = t("Bug", "Баг")
    val feedbackIdea = t("Idea", "Идея")
    val feedbackOther = t("Other", "Другое")
    val feedbackBugHint = t("What did you do, and what went wrong?", "Что вы делали и что пошло не так?")
    val feedbackIdeaHint = t("What would you add or change?", "Что бы вы добавили или поменяли?")
    val feedbackOtherHint = t("Anything you want to say", "Всё, что хотите сказать")
    val feedbackContactHint = t("How to reach you, optional: @telegram", "Как с вами связаться, по желанию: @telegram")
    val feedbackDiary = t("Attach the diary", "Приложить журнал")
    val feedbackDiaryHint = t(
        "The mod's log: errors, versions, ids of accounts and videos it worked with",
        "Лог мода: ошибки, версии, id аккаунтов и видео, с которыми он работал",
    )
    fun feedbackAsAccount(handle: String?) = t(
        "Sent as ${handle?.let { "@$it" } ?: "your Riba account"}, so the team can answer.",
        "Уйдёт от ${handle?.let { "@$it" } ?: "вашего Riba аккаунта"}, чтобы команда могла ответить.",
    )
    val feedbackNoAccount = t(
        "Feedback is sent from a Riba account. Sign in: Riba account in your profile's menu.",
        "Отзыв отправляется от Riba аккаунта. Войдите в него: «Riba аккаунт» в меню профиля.",
    )
    val feedbackSend = t("Send", "Отправить")
    val feedbackSending = t("Sending…", "Отправляю…")
    val feedbackTooOften = t("Too many messages lately. Try again later", "Слишком много сообщений подряд. Попробуйте позже")
    val feedbackRefused = t("The server didn't take it. Try again later", "Сервер не принял отзыв. Попробуйте позже")
    val feedbackNote = t("A few messages per 10 minutes at most.", "Не больше нескольких сообщений за 10 минут.")
    val feedbackThanks = t("Sent, thank you", "Отправлено, спасибо")
    val feedbackThanksText = t(
        "The team will read it. If you left a contact, they may write back.",
        "Команда его прочитает. Если вы оставили контакт, вам могут ответить.",
    )
    val feedbackMore = t("Write another", "Написать ещё")
    val profileWebLoading = t("Loading more from tiktok.com…", "Загружаю дополнительные данные с tiktok.com…")
    val profileWebFailed = t("tiktok.com didn't answer: only what the app knows is shown.", "tiktok.com не ответил, показано только то, что знает приложение.")
    val profileWebNote = t("Some of this comes from the profile's page on tiktok.com.", "Часть данных взята со страницы профиля на tiktok.com.")
    val myUid = t("My UID", "Мой UID")
    val myUidHint = t("Your account's number in TikTok. Tap to copy", "Номер вашего аккаунта в TikTok. Нажмите, чтобы скопировать")
    val profileInfo = t("Profile info", "Информация о профиле")
    val profileInfoHint = t("Region, dates, IDs", "Регион, даты, ID")
    val profileAccount = t("Account", "Аккаунт")
    val profileRegion = t("Account region", "Регион аккаунта")
    val profileCreated = t("Created", "Создан")
    val profileAge = t("Account age", "Возраст аккаунта")
    val profileCreatedFromUid = t(
        "The date is worked out from the UID: TikTok writes the sign-up time into it.",
        "Дата вычислена из UID: TikTok записывает в него время регистрации.",
    )
    val profileAccess = t("Account", "Доступ")
    val profilePrivate = t("private", "закрытый")
    val profilePublic = t("public", "открытый")
    val profileVerified = t("Verified", "Подтверждён")
    val profileChanges = t("Changes", "Изменения")
    val profileUsernameChanged = t("Username changed", "Ник изменён")
    val profileNameChanged = t("Name changed", "Имя изменено")
    val profileBioChanged = t("Bio changed", "Био изменено")
    val profilePlace = t("Language and place", "Язык и место")
    val profileLanguage = t("App language", "Язык приложения")
    val profileBioLanguage = t("Bio language", "Язык био")
    val profileCountry = t("Country", "Страна")
    val profileCity = t("City", "Город")
    val profileLocation = t("Location in bio", "Место в профиле")
    val profileLastActive = t("Last active", "Был в сети")
    val profileNumbers = t("Numbers", "Цифры")
    val profileFollowers = t("Followers", "Подписчики")
    val profileFollowing = t("Following", "Подписки")
    val profileLikes = t("Likes received", "Получено лайков")
    val profileVideos = t("Videos", "Видео")
    val profileLiked = t("Videos liked", "Поставил лайков")
    val profileFriends = t("Friends", "Друзья")
    val profileLinked = t("Linked accounts", "Привязанные аккаунты")
    val profileBioLink = t("Link in bio", "Ссылка в профиле")
    val profileShortId = t("Short ID", "Короткий ID")
    fun monthsOld(m: Long) = t("$m months", "$m мес.")
    fun yearsMonths(y: Long, m: Long) = if (m == 0L) t("$y years", "$y г.") else t("$y years $m months", "$y г. $m мес.")
    val updateRequired = t("Required update", "Обязательное обновление")
    val updateDownload = t("Download in Telegram", "Скачать в Telegram")
    val updateDownloadHint = t("The file is in t.me/tikriba", "Файл лежит в t.me/tikriba")
    val updateSkip = t("Skip this release", "Пропустить релиз")
    val reportScam = t("Report a scammer", "Сообщить о мошенничестве")
    val reportScamHint = t("TikTok Riba's admins will look into it", "Жалобу разберут админы TikTok Riba")
    val reportScamTitle = t("What happened?", "Что случилось?")
    val reportScamPlaceholder = t("What they did, when, how much. At least 10 characters", "Что сделал, когда, на какую сумму. Не меньше 10 символов")
    val reportSend = t("Send", "Отправить")
    val reportSent = t("Report sent", "Жалоба отправлена")
    val reportAlready = t("You have already reported this account", "Вы уже жаловались на этот аккаунт")
    val reportLimit = t("Too many reports today", "Слишком много жалоб за сегодня")
    val reportSignedOut = t("Not signed in to TikTok Riba yet, try in a minute", "Вход в TikTok Riba ещё не выполнен, попробуйте через минуту")
    val sendFailed = t("Could not send, check the connection", "Не отправилось, проверьте интернет")
    val scamLabel = "SCAM"
    val scamTitle = t("Marked as a scammer", "Отмечен как мошенник")
    val scamFooter = t("Marked by TikTok Riba's admins", "Пометили админы TikTok Riba")
    val scamReason = t("Reason", "Причина")
    val adminGiveBadge = t("Give a badge", "Выдать бейдж")
    val adminNoBadge = t("No badge", "Без бейджа")
    val adminMarkScam = t("Mark as SCAM", "Пометить SCAM")
    val adminMarkScamTitle = t("Reason everyone will see", "Причина, её увидят все")
    val adminUnmarkScam = t("Remove the SCAM mark", "Снять метку SCAM")
    val adminDone = t("Done", "Готово")
    val adminHint = t("TikTok Riba admin", "Админ TikTok Riba")
    val details = t("Details", "Детали")
    val detailsTitle = t("Video details", "Детали видео")
    val detailsStats = t("Statistics", "Статистика")
    val detailsViews = t("Views", "Просмотры")
    val detailsPerHour = t("Views per hour", "Просмотров в час")
    val detailsEngagement = t("Engagement (ER)", "Вовлечённость (ER)")
    val detailsLikes = t("Likes", "Лайки")
    val detailsComments = t("Comments", "Комментарии")
    val detailsShares = t("Shares", "Репосты")
    val detailsSaves = t("Saves", "Сохранения")
    val detailsPublication = t("Publication", "Публикация")
    val detailsPublished = t("Published", "Опубликовано")
    val detailsRegion = t("Country", "Страна публикации")
    val detailsDuration = t("Length", "Длительность")
    val seconds = t("s", "с")
    val detailsQuality = t("Best quality", "Лучшее качество")
    val detailsAge = t("Age", "Возраст")
    fun hoursOld(h: Long) = t("$h h", "$h ч")
    fun daysOld(d: Long) = t("$d days", "$d дн.")
    val detailsLanguage = t("Description language", "Язык описания")
    val detailsWhy = t("Why it's in the feed", "Почему в ленте")
    val detailsPosition = t("Place in the batch", "Место в выдаче")
    val detailsSource = t("Source", "Источник")
    val detailsPermissions = t("What others may do", "Разрешения")
    val detailsSharing = t("Sharing", "Поделиться")
    val detailsDownload = t("Download", "Скачивание")
    val detailsDuet = t("Duet", "Дуэт")
    val detailsStitch = t("Stitch", "Сшивание")
    val allowed = t("allowed", "можно")
    val notAllowed = t("not allowed", "нельзя")
    val detailsDistribution = t("Distribution", "Распространение")
    val detailsAudience = t("Who can see it", "Кто видит")
    val audienceEveryone = t("everyone", "все")
    val audienceAuthor = t("only the author", "только автор")
    val audienceFriends = t("friends", "друзья")
    val detailsReview = t("Under review", "На проверке")
    val detailsRestricted = t("Restricted", "Ограничено")
    val detailsWarning = t("Warning", "Предупреждение")
    val detailsCountries = t("Only in", "Только в странах")
    val detailsAd = t("Advertising", "Реклама")
    val yes = t("yes", "да")
    val detailsSound = t("Sound", "Звук")
    val detailsSoundName = t("Track", "Трек")
    val detailsSoundId = t("Sound ID", "ID звука")
    val detailsJson = t("Copy JSON", "Скопировать JSON")
    val detailsJsonHint = t("The whole post as TikTok has it", "Весь пост так, как его хранит TikTok")
    val detailsJsonFailed = t("Could not make the JSON", "Не удалось собрать JSON")
    val detailsAuthor = t("Author", "Автор")
    val detailsUsername = t("Username", "Ник")
    val detailsUid = t("User ID", "ID автора")
    val detailsIds = t("For developers", "Для разработчиков")
    val detailsVideoId = t("Video ID", "ID видео")
    val detailsLink = t("Link", "Ссылка")
    val descriptionCopied = t("Description copied", "Описание скопировано")

    val stickerDownload = t("Download sticker", "Скачать стикер")
    val stickerDownloadHint = t("To the gallery, Pictures/TikTok Riba", "В галерею, Pictures/TikTok Riba")
    val stickerOpen = t("Open sticker", "Открыть стикер")
    val stickerOpenHint = t("TikTok's own sticker panel", "Обычная панель стикера TikTok")
    val stickerDownloadShort = t("Download", "Скачать")
    val savedImage = t("Sticker saved", "Стикер сохранён")

    val langs = t("Languages", "Языки")
    val langsHint = t("TikTok's texts in other words: make your own or take someone's", "Тексты TikTok другими словами: свои или чужие")
    val langCatalog = t("Catalog", "Каталог")
    val langMine = t("Mine", "Мои")
    val langPopular = t("Popular", "Популярные")
    val langNew = t("New", "Новые")
    val langMostLiked = t("Most liked", "По лайкам")
    val langSort = t("Order", "Порядок")
    val langAnyBase = t("Any language", "Любая база")
    val langLikedByMe = t("Liked by me", "С моим лайком")
    val langNow = t("Now on this phone", "Сейчас стоит")
    val langAbout = t("About", "Обзор")
    fun langTextsTab(n: Int) = t("Texts $n", "Тексты $n")
    fun langCommentsTab(n: Int) = if (n == 0) t("Comments", "Комментарии") else t("Comments ${short(n)}", "Комментарии ${short(n)}")
    val langFindText = t("Find a text, old or new", "Найти текст, старый или новый")
    val langCover = t("Cover colour", "Цвет обложки")
    val langByAuthor = t("Author", "Автор")
    val langReply = t("Reply", "Ответить")
    fun langReplyTo(name: String) = t("Reply to $name", "Ответ для $name")
    fun langReplies(n: Int) = t("View replies ($n)", "Посмотреть ответы ($n)")
    val langMoreReplies = t("More replies", "Ещё ответы")
    val langHideReplies = t("Hide", "Скрыть")
    val langLikedByAuthor = t("Liked by the author", "Нравится автору")
    val langAddComment = t("Add comment...", "Добавить комментарий...")
    val langCopy = t("Copy", "Копировать")
    val langCommentFilter = t("Comments", "Комментарии")
    val langCommentsPopular = t("Popular first", "Сначала популярные")
    val langCommentsNew = t("Newest first", "Сначала новые")
    val langCommentsAuthor = t("Only where the author wrote", "Только где писал автор")
    val langCommentsMine = t("Only where I wrote", "Только где писал я")
    val langCommentSettings = t("Comment settings", "Настройки комментариев")
    val langCommentSettingsHint = t("Close them or ban words", "Закрыть или запретить слова")
    val langCommentsOff = t("Close comments", "Закрыть комментарии")
    val langCommentsOffHint = t("Only you can write. Those already there stay", "Писать сможете только вы. Старые останутся")
    val langBannedWords = t("Banned words", "Запрещённые слова")
    val langBannedWordsHint = t("One on each line, or with commas", "По одному на строке или через запятую")
    val langBannedWordsNote = t("A comment with any of them, even as a part of a word, won't be sent. Up to 100.", "Комментарий с таким словом, даже внутри другого, не отправится. До 100 слов.")
    val langSaved = t("Saved", "Сохранено")
    val langCommentsClosed = t("The author closed the comments", "Автор закрыл комментарии")
    val langCommentFiltered = t("The author doesn't allow comments with such words", "Автор запретил комментарии с такими словами")
    fun langUpdateTo(version: Int) = t("Update to v$version", "Обновить до v$version")
    fun langUpdateOut(name: String, version: Int) = t("$name v$version is out", "Вышла версия v$version языка «$name»")
    fun langUpdated(name: String, version: Int) = t("$name is v$version now, after a restart", "Язык «$name» обновился до v$version. Покажется после перезапуска")
    val langAutoUpdate = t("Update by itself", "Обновлять самому")
    val langAutoUpdateHint = t("The author's new versions install without asking", "Новые версии автора ставятся без вопроса")
    val langVersions = t("Versions", "Версии")
    val langVersionsNote = t("The last 30 are kept. Any of them can be installed.", "Хранятся последние 30. Поставить можно любую.")
    val langVersionGone = t("That version isn't kept any more", "Та версия уже не хранится")
    val langInstalledHere = t("on this phone", "стоит у вас")
    val langInstallOld = t("Install this version", "Поставить эту версию")
    val langGoBack = t("Go back to this version", "Откатить к этой версии")
    fun langGoBackText(version: Int) = t(
        "It becomes a new version with the texts of v$version, and everyone who has the language gets it as an update. The draft on this phone becomes the same.",
        "Выйдет новая версия с текстами из v$version, и все, у кого стоит язык, получат её как обновление. Черновик на этом телефоне станет таким же.")
    fun langWentBack(version: Int) = t("Back to v$version", "Откат к v$version")
    val langWhatChanged = t("What changed", "Что изменилось")
    fun langChangedSince(version: Int) = t("Since v$version", "С версии v$version")
    val langSameTexts = t("The texts are the same", "Тексты те же")
    val langAsTikTok = t("as in TikTok", "как в TikTok")
    fun langDelta(v: app.riba.feature.lang.Langs.Version) = if (v.added + v.changed + v.removed == 0) langSameTexts else listOfNotNull(
        t("new ${v.added}", "новых ${v.added}").takeIf { v.added > 0 }, t("changed ${v.changed}", "изменено ${v.changed}").takeIf { v.changed > 0 },
        t("removed ${v.removed}", "убрано ${v.removed}").takeIf { v.removed > 0 },
    ).joinToString(", ")
    val langNoteHint = t("What changed", "Что изменилось")
    val langNoteNote = t("People who have the language will see it. Can be left empty.", "Это увидят те, у кого стоит язык. Можно не писать.")
    val langPublishingOff = t("The catalog takes no languages now", "Каталог сейчас не принимает языки")
    val langCommentsDisabled = t("Comments are off now", "Комментарии сейчас отключены")
    val langPublishBanned = t("You can't publish languages", "Вам запрещено выкладывать языки")
    val langCommentsBanned = t("You can't write comments", "Вам запрещено писать комментарии")
    fun langBanned(what: String, until: String?, reason: String) = "$what${until?.let { t(" until ${date(it)}", " до ${date(it)}") }.orEmpty()}. ${t("Reason", "Причина")}: $reason"
    val notifications = t("Notifications", "Уведомления")
    val notificationsHint = t("Replies and likes under your languages", "Ответы и лайки у ваших языков")
    val newsBanner = t("Show over TikTok", "Показывать поверх TikTok")
    val newsBannerHint = t("A banner at the top while TikTok is open", "Плашка сверху, пока TikTok открыт")
    val newsEmpty = t("Nothing yet", "Пока ничего нет")
    fun newsMore(n: Int) = t("and $n more", "и ещё $n")
    fun news(item: app.riba.feature.server.News.Item): String {
        val who = item.actor?.name.orEmpty()
        val what = item.language.orEmpty()
        val one = item.count <= 1
        return when (item.kind) {
            "reply" -> t("$who replied to you", "$who отвечает вам")
            "comment" -> t("$who commented on $what", "$who: комментарий к языку «$what»")
            "language_likes" -> if (one) t("$who likes your language $what", "$who нравится ваш язык «$what»")
                else t("${short(item.count)} people like your language $what", "${short(item.count)} пользователям понравился ваш язык «$what»")
            "language_downloads" -> if (one) t("$who installed your language $what", "Ваш язык «$what» впервые скачали")
                else t("${short(item.count)} people installed your language $what", "${short(item.count)} пользователей скачали ваш язык «$what»")
            "comment_likes" -> if (one) t("$who likes your comment", "$who нравится ваш комментарий")
                else t("${short(item.count)} people like your comment", "${short(item.count)} пользователям понравился ваш комментарий")
            "language_hidden" -> t("A moderator took down your language $what", "Модератор скрыл ваш язык «$what»")
            "language_shown" -> t("Your language $what is back in the catalog", "Ваш язык «$what» снова в каталоге")
            "language_deleted" -> t("A moderator deleted your language", "Модератор удалил ваш язык")
            "comment_removed" -> t("A moderator deleted your comment", "Модератор удалил ваш комментарий")
            "publish_ban" -> langPublishBanned
            "comments_ban" -> langCommentsBanned
            // From a newer server.
            else -> modName
        }
    }
    private fun utc(time: String) = runCatching {
        java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", java.util.Locale.US).apply { timeZone = java.util.TimeZone.getTimeZone("UTC") }.parse(time.take(19))
    }.getOrNull()
    private fun date(time: String) = utc(time)?.let { java.text.DateFormat.getDateTimeInstance(java.text.DateFormat.SHORT, java.text.DateFormat.SHORT, locale).format(it) } ?: time
    /** 950, 12,4 тыс., 3,1 млн: as TikTok writes counts. */
    fun short(n: Int): String {
        fun part(by: Int) = String.format(locale, "%.1f", n / (by / 10) / 10.0).removeSuffix(",0").removeSuffix(".0")
        return when {
            n < 10_000 -> n.toString()
            n < 1_000_000 -> t("${part(1000)}K", "${part(1000)} тыс.")
            else -> t("${part(1_000_000)}M", "${part(1_000_000)} млн")
        }
    }
    /** How long ago, as under TikTok's comments. [time] is the server's, in UTC. */
    fun ago(time: String): String {
        val at = utc(time) ?: return ""
        val minutes = (System.currentTimeMillis() - at.time) / 60_000
        return when {
            minutes < 1 -> t("now", "сейчас")
            minutes < 60 -> t("${minutes}m", "$minutes мин")
            minutes < 24 * 60 -> t("${minutes / 60}h", "${minutes / 60} ч")
            minutes < 7 * 24 * 60 -> t("${minutes / 1440}d", "${minutes / 1440} дн")
            else -> java.text.DateFormat.getDateInstance(java.text.DateFormat.SHORT, locale).format(at)
        }
    }
    val langSearch = t("Name, description or @author", "Название, описание или @автор")
    val langLoading = t("Loading…", "Загружаю…")
    val langNoneFound = t("Nothing found", "Ничего не нашлось")
    val langEmpty = t("Nobody has published a language yet. Yours can be the first", "Языков пока никто не выложил. Ваш может стать первым")
    val langMore = t("Show more", "Показать ещё")
    val langRetry = t("Try again", "Повторить")
    val langInstalled = t("Installed", "Установлен")
    val langInstall = t("Download and install", "Скачать и установить")
    val langInstalling = t("Installing…", "Устанавливаю…")
    val langUpdate = t("Update", "Обновить")
    val langRemove = t("Turn off", "Отключить")
    val langRestartNote = t("TikTok shows the change after a restart.", "TikTok покажет изменения после перезапуска.")
    val langNotHere = t("This TikTok has none of these texts", "В этом TikTok таких текстов нет")
    fun langPartly(n: Int, of: Int) = t("Installed $n of $of texts: this TikTok lacks the rest", "Установлено текстов: $n из $of. Остальных в этом TikTok нет")
    fun langOtherBase(name: String) = t("Written for TikTok in: $name. Texts it doesn't change stay in your TikTok's language.", "Написан для языка: $name. Остальные тексты останутся на языке вашего TikTok.")
    val langCreate = t("New language", "Новый язык")
    val langName = t("Name", "Название")
    val langNameHint = t("Pirate English", "Например, «Рыбацкий»")
    val langCreateButton = t("Create", "Создать")
    val langDescription = t("Short description", "Краткое описание")
    val langDescriptionHint = t("What is different in it", "Что в нём не так, как у всех")
    val langBase = t("Base language", "Базовый язык")
    val langBaseLocked = t("The base can change only while no text is changed", "Базу можно сменить, пока не изменён ни один текст")
    val langNoDrafts = t("No languages of your own yet", "Своих языков пока нет")
    val langDraft = t("draft", "черновик")
    val langPublished = t("in the catalog", "в каталоге")
    val langHidden = t("taken down", "скрыт")
    fun langHiddenWhy(reason: String) = t("An admin took this language down: $reason. Only you see it.", "Админ скрыл этот язык: $reason. Видите его только вы.")
    fun langTexts(n: Int): String {
        val word = when {
            n % 10 == 1 && n % 100 != 11 -> "текст"
            n % 10 in 2..4 && n % 100 !in 12..14 -> "текста"
            else -> "текстов"
        }
        return t(if (n == 1) "1 text" else "$n texts", "$n $word")
    }
    val langEditTexts = t("Change texts", "Изменить тексты")
    val langEditTextsHint = t("Search by word or id", "Поиск по слову или id")
    val langEdit = t("Edit", "Изменить")
    val langTry = t("Install on this phone", "Установить на этот телефон")
    val langPublish = t("Publish to the catalog", "Выложить в каталог")
    val langPublishUpdate = t("Update in the catalog", "Обновить в каталоге")
    val langPublishing = t("Sending…", "Отправляю…")
    val langPublishedNow = t("Published", "Язык в каталоге")
    val langPublishNote = t("Everyone with the mod will see it, with your @username.", "Его увидят все, у кого есть мод, вместе с вашим @именем.")
    val langOpen = t("Open in the catalog", "Открыть в каталоге")
    val langWithdraw = t("Remove from the catalog", "Убрать из каталога")
    val langWithdrawText = t("Its likes and comments go too. The draft on this phone stays.", "Лайки и комментарии тоже удалятся. Черновик на телефоне останется.")
    val langDeleteDraft = t("Delete the draft", "Удалить черновик")
    val langDeleteDraftText = t("Its changes on this phone will be gone.", "Изменения на этом телефоне пропадут.")
    val langDelete = t("Delete", "Удалить")
    val langNoChanges = t("Change at least one text first", "Сначала измените хотя бы один текст")
    val langTooMany = t("An account can have 20 languages in the catalog", "В каталоге может быть не больше 20 языков от одного аккаунта")
    val langSignIn = t("Sign in to the Riba account first", "Сначала войдите в аккаунт Riba")
    val langGone = t("This language is no longer in the catalog", "Этого языка больше нет в каталоге")
    val langRefused = t("The server didn't take it. Try again later", "Сервер не принял запрос. Попробуйте позже")
    val langTooOften = t("Too often. Try again later", "Слишком часто. Попробуйте позже")
    val langPreview = t("Preview", "Предпросмотр")
    val langChanged = t("Changed texts", "Изменённые тексты")
    val langComments = t("Comments", "Комментарии")
    val langNoComments = t("No comments yet", "Комментариев пока нет")
    val langComment = t("Write a comment", "Написать комментарий")
    val langCommentSend = t("Send", "Отправить")
    val langCommentDelete = t("Delete the comment?", "Удалить комментарий?")
    val langAuthor = t("Author", "Автор")
    val langTextSearch = t("A word or an id, e.g. 7f114c77", "Слово или id, например 7f114c77")
    fun langFound(n: Int) = t("Found: $n", "Найдено: $n")
    val langTextsHelp = t("Changed texts come first. A text used in several places changes in all of them.", "Сначала изменённые. Текст, который встречается в нескольких местах, меняется сразу везде.")
    fun langPlaces(n: Int) = t("$n places", "мест: $n")
    fun langWas(text: String) = t("was: $text", "было: $text")
    val langOneByOne = t("Change places one by one", "Менять места по отдельности")
    val langRevert = t("Back to the original", "Вернуть как было")
    fun langInserts(list: String) = t("Keep as they are: $list", "Оставьте как есть: $list")
    fun langInsertsWrong(list: String) = t("TikTok crashes unless the text has exactly these inserts: $list", "TikTok вылетит, если вставки не останутся ровно такими: $list")
    val langInsertsExtra = t("The original has no inserts like %s, {name} or <b>: TikTok would crash on them", "В исходном тексте нет вставок вроде %s, {name} или <b>: TikTok на них вылетит")

    val sectionLinks = t("Links", "Ссылки")
    val cleanLinks = t("Clean share links", "Чистые ссылки «Поделиться»")
    val cleanLinksHint = t("Without who shared it and from where", "Без меток о том, кто и откуда поделился")
    val externalBrowser = t("Open links in the browser", "Открывать ссылки в браузере")
    val externalBrowserHint = t("Other sites open in your browser, not inside TikTok", "Сторонние сайты открываются в вашем браузере, а не внутри TikTok")

    val saveTitle = t("Save", "Сохранить")
    val saveClean = t("Video without watermark", "Видео без водяного знака")
    val saveCleanHint = t("To the gallery, Movies/TikTok Riba", "В галерею, Movies/TikTok Riba")
    fun savePhotos(n: Int) = t("All photos ($n), without watermark", "Все фото ($n), без водяного знака")
    val savePhotosHint = t("To the gallery, Pictures/TikTok Riba", "В галерею, Pictures/TikTok Riba")
    fun savedPhotos(saved: Int, of: Int) = t("Photos saved: $saved of $of", "Сохранено фото: $saved из $of")
    val saveAudio = t("Sound only", "Только звук")
    val saveSound = t("Download sound", "Скачать звук")
    val saveTikTok = t("As in TikTok", "Как в TikTok")
    val saveTikTokHint = t("TikTok's own save, with its watermark", "Обычное сохранение TikTok, с водяным знаком")
    val saveStarted = t("Saving…", "Сохраняю…")
    val savedVideo = t("Video saved", "Видео сохранено")
    val savedAudio = t("Sound saved", "Звук сохранён")
    val saveFailed = t("Could not save", "Не удалось сохранить")
    val saveNothing = t("Nothing to save here", "Здесь нечего сохранять")

    val regionWarning = t(
        "Without a spoofed region TikTok may limit your account: some features and content depend on the region it sees.",
        "Без подмены региона TikTok может ограничить аккаунт: часть функций и контента зависит от региона, который он видит.",
    )

    companion object {
        fun of(resources: Resources?): Strings {
            val config = (resources ?: Resources.getSystem()).configuration
            val locale = if (Build.VERSION.SDK_INT >= 24) config.locales[0] else @Suppress("DEPRECATION") config.locale
            return Strings(locale ?: Locale.getDefault())
        }
    }
}
