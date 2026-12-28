param(
    [string]$Serial = 'emulator-5554',
    [string]$PreviousPromptTitle,
    [switch]$CompactOnly
)

$ErrorActionPreference = 'Stop'
$PSNativeCommandUseErrorActionPreference = $true
if ($Serial -notmatch '^emulator-\d+$') { throw 'Use a dedicated Android emulator.' }
$adb = if ($env:ANDROID_HOME) { Join-Path $env:ANDROID_HOME 'platform-tools/adb.exe' } else { 'adb' }
$app = 'app.promptforge.studio'
$dump = '/sdcard/promptforge-smoke.xml'
$fixture = 'ForgeSmoke' + [DateTimeOffset]::UtcNow.ToUnixTimeSeconds()
$body = 'OfflineSavedPrompt'
$draft = $fixture + 'Draft'
$editorDraft = $body + 'Extra'

function Read-Screen {
    # uiautomator returns no tree while a screen is changing; an old dump must not be read instead.
    for ($attempt = 0; $attempt -lt 5; $attempt++) {
        & $adb -s $Serial shell rm -f $dump
        & $adb -s $Serial shell uiautomator dump $dump 2>&1 | Out-Null
        $xml = (& $adb -s $Serial shell "cat $dump 2>/dev/null || true") -join ''
        if ($xml) { return [xml]$xml }
        Start-Sleep -Milliseconds 400
    }
    throw 'The emulator did not return the screen.'
}

function Find-Node([xml]$Screen, [string]$Text) {
    $Screen.SelectNodes('//node') | Where-Object { $_.text -ceq $Text -or $_.'content-desc' -ceq $Text } | Select-Object -First 1
}

function Get-Node([string]$Text, [int]$Scroll = 0) {
    for ($attempt = 0; $attempt -le $Scroll; $attempt++) {
        $screen = Read-Screen
        $node = Find-Node $screen $Text
        if ($node) {
            if ($attempt -eq 0) { return $node }
            # After a swipe the list may still be moving: a tap would only stop it.
            for ($settle = 0; $settle -lt 5; $settle++) {
                $again = Find-Node (Read-Screen) $Text
                if ($again -and $again.bounds -eq $node.bounds) { return $again }
                if ($again) { $node = $again }
            }
            return $node
        }
        if ($attempt -eq $Scroll) { break }
        $root = $screen.SelectSingleNode('/hierarchy/node')
        $bounds = [regex]::Matches($root.bounds, '\d+')
        $width = [int]$bounds[2].Value
        $height = [int]$bounds[3].Value
        & $adb -s $Serial shell input swipe ([int]($width * .965)) ([int]($height * .70)) ([int]($width * .965)) ([int]($height * .29)) 320
    }
    $visible = @($screen.SelectNodes('//node') | ForEach-Object { $_.text } | Where-Object { $_ }) -join ' / '
    throw "Cannot find [$Text]. Visible: $visible"
}

function Tap-Node($node) {
    $bounds = [regex]::Matches($node.bounds, '\d+')
    $x = ([int]$bounds[0].Value + [int]$bounds[2].Value) / 2
    $y = ([int]$bounds[1].Value + [int]$bounds[3].Value) / 2
    & $adb -s $Serial shell input tap ([int]$x) ([int]$y)
}

function Tap-Text([string]$Text, [int]$Scroll = 0, [switch]$Prefix) {
    if ($Prefix) {
        # Labels that end with a changing number, such as "Fix all (3)".
        $node = (Read-Screen).SelectSingleNode("//node[starts-with(@text, `"$Text`")]")
        if (!$node) { throw "Cannot find a label that starts with [$Text]." }
        Tap-Node $node
    } else { Tap-Node (Get-Node $Text $Scroll) }
}

function Close-Keyboard {
    # Back closes the screen itself when the keyboard is not open, so wait for the keyboard first.
    for ($attempt = 0; $attempt -lt 10; $attempt++) {
        if (@(& $adb -s $Serial shell dumpsys input_method) -match 'mInputShown=true') {
            & $adb -s $Serial shell input keyevent 4
            return
        }
        Start-Sleep -Milliseconds 200
    }
}

function Start-Studio {
    & $adb -s $Serial shell am force-stop $app
    & $adb -s $Serial shell am start -W -n "$app/.MainActivity" | Out-Null
    Get-Node 'PromptForge AI' | Out-Null
    # A fresh install opens the three-step first run; the smoke test works without AI.
    if (Find-Node (Read-Screen) 'Шаг 1 / 3') {
        Tap-Text 'Русский'
        Tap-Text 'Работать без AI'
        Tap-Text 'Пропустить'
    }
    Get-Node 'Что сделать?' | Out-Null
    Tap-Text 'Студия'
}

function Open-Library([string]$Tab) {
    Tap-Text 'Библиотека'
    Tap-Text $Tab
}

function Clear-StudioDraft {
    Tap-Text 'Очистить черновик' 4
    Tap-Text 'Очистить'
}

function Choose-Mode([string]$Mode) {
    Tap-Text 'Сменить' 3
    Tap-Text $Mode
    Get-Node "Режим: $Mode" | Out-Null
}

function Test-CompactTemplate {
    Open-Library 'Шаблоны'
    $action = $null
    for ($attempt = 0; $attempt -lt 4 -and !$action; $attempt++) {
        $compact = Get-Node 'Короткий и точный промпт' 9
        $titleBounds = [regex]::Matches($compact.bounds, '\d+')
        $titleBottom = [int]$titleBounds[3].Value
        $screen = $compact.OwnerDocument
        $action = $screen.SelectNodes('//node[@text="В студию"]') | Where-Object {
            [int]([regex]::Matches($_.bounds, '\d+')[1].Value) -ge $titleBottom
        } | Sort-Object { [int]([regex]::Matches($_.bounds, '\d+')[1].Value) } | Select-Object -First 1
        if (!$action) {
            $rootBounds = [regex]::Matches($screen.SelectSingleNode('/hierarchy/node').bounds, '\d+')
            $width = [int]$rootBounds[2].Value
            $height = [int]$rootBounds[3].Value
            & $adb -s $Serial shell input swipe ([int]($width * .965)) ([int]($height * .72)) ([int]($width * .965)) ([int]($height * .54)) 380
        }
    }
    if (!$action) { throw 'Cannot find the compact template action.' }
    Tap-Node $action
    Get-Node 'Переменные шаблона' | Out-Null
    Tap-Text 'задача'
    & $adb -s $Serial shell input text 'CompactFixture'
    Close-Keyboard
    Tap-Text 'Подставить в студию'
    $filled = (Read-Screen).SelectSingleNode('//node[contains(@text, "CompactFixture")]')
    if (!$filled) {
        Get-Node 'Опишите задачу или вставьте промпт' 3 | Out-Null
        $filled = (Read-Screen).SelectSingleNode('//node[contains(@text, "CompactFixture")]')
    }
    if (!$filled -or $filled.text.Contains('{{задача}}')) { throw 'Compact template variable did not expand in the studio.' }
    Clear-StudioDraft
}

# Rare editor actions live in the "More" list since 2.0.0.
function Tap-Action([string]$Action) {
    Tap-Text 'Ещё' 5
    Get-Node 'Действия с промптом' | Out-Null
    Tap-Text $Action 3
}

function Set-Rotation([int]$Value) {
    & $adb -s $Serial shell settings put system accelerometer_rotation 0
    & $adb -s $Serial shell settings put system user_rotation $Value
    Start-Sleep -Seconds 2
}

function Test-DialogKeepsInput {
    Open-Library 'Проекты'
    Tap-Text 'Новый проект'
    Tap-Text 'Название'
    & $adb -s $Serial shell input text 'RotationFixture'
    Close-Keyboard
    Set-Rotation 1
    Get-Node 'RotationFixture' | Out-Null
    Set-Rotation 0
    & $adb -s $Serial shell input tap 20 200
    Get-Node 'RotationFixture' | Out-Null
    Tap-Text 'Отмена'
}

function Send-Text([string]$Action, [string]$Extra, [string]$Value) {
    & $adb -s $Serial shell am start -W -a "android.intent.action.$Action" -t text/plain --es "android.intent.extra.$Extra" $Value -n "$app/.MainActivity" | Out-Null
}

function Test-IncomingText {
    $resolved = (& $adb -s $Serial shell cmd package query-activities --brief -a android.intent.action.SEND -t text/plain) -join ' '
    if (!$resolved.Contains($app)) { throw 'The app is not offered as a share target.' }
    Tap-Text 'Студия'
    Send-Text 'SEND' 'TEXT' 'SharedFixture'
    Get-Node 'SharedFixture' 3 | Out-Null
    Send-Text 'PROCESS_TEXT' 'PROCESS_TEXT' 'SelectedFixture'
    Get-Node 'Заменить черновик?' | Out-Null
    Tap-Text 'Отмена'
    Get-Node 'SharedFixture' | Out-Null
    & $adb -s $Serial shell am force-stop $app
    Send-Text 'SEND' 'TEXT' 'ColdFixture'
    Get-Node 'Заменить черновик?' | Out-Null
    Tap-Text 'Заменить'
    Get-Node 'ColdFixture' 3 | Out-Null
    Clear-StudioDraft
}

function Test-EditorTools {
    $name = $fixture + 'Tools'
    $line = 'Return%severy%sorder%sas%sa%srow%swith%sits%stotal'
    Tap-Text 'Редактор'
    Tap-Text 'Новый промпт'
    Tap-Text 'Название'
    & $adb -s $Serial shell input text $name
    Close-Keyboard
    Tap-Text 'Текст промпта'
    & $adb -s $Serial shell input text $line
    & $adb -s $Serial shell input keyevent 66
    & $adb -s $Serial shell input text $line
    & $adb -s $Serial shell input keyevent 66
    & $adb -s $Serial shell input text '{{who}}'
    Close-Keyboard
    Tap-Text 'Проверить и исправить' 4
    Get-Node 'Проверка и исправление' | Out-Null
    Start-Sleep -Seconds 1
    Tap-Text 'Исправить всё' 0 -Prefix
    Start-Sleep -Seconds 1
    Tap-Text 'Применить'
    Get-Node 'Вернуть как было' 4 | Out-Null
    Tap-Text 'Заполнить и копировать' 4
    Tap-Text 'who'
    & $adb -s $Serial shell input text 'FilledValue'
    Close-Keyboard
    Tap-Text 'Копировать результат'
    Tap-Action 'Поделиться'
    Start-Sleep -Seconds 2
    $focus = (& $adb -s $Serial shell dumpsys window | Select-String 'mCurrentFocus') -join ' '
    if ($focus -notmatch 'Chooser|intentresolver|Resolver') { throw "Share sheet did not open: $focus" }
    & $adb -s $Serial shell input keyevent 4
    Tap-Text 'Сохранить' 4
    Open-Library 'История'
    Tap-Text 'Поиск по названию и тексту'
    & $adb -s $Serial shell input keyevent 279
    & $adb -s $Serial shell input keyevent 4
    $pasted = (Read-Screen).SelectSingleNode('//node[contains(@text, "FilledValue")]')
    if (!$pasted) { throw 'The filled prompt was not copied to the clipboard.' }
    if ([regex]::Matches($pasted.text, 'Return every order').Count -ne 1) { throw 'The fix did not remove the repeated line.' }
    Tap-Text 'Студия'
    Open-Library 'История'
    Tap-Text 'Дублировать' 4
    Get-Node ($name + ' (копия)') 3 | Out-Null
}

function Open-More([string]$Item) {
    # Every extra screen lives in the Tools section since 1.7.0.
    Tap-Text 'Инструменты'
    Tap-Text $Item 2
}

function Test-MasterAndAssistant {
    $role = 'Аналитик продаж интернет-магазина'
    Open-More 'Мастер и мета'
    if (Find-Node (Read-Screen) 'Очистить поля') {
        Tap-Text 'Очистить поля'
        Tap-Text 'Очистить'
    }
    Tap-Text 'Заполнить примером'
    Get-Node $role | Out-Null
    Start-Studio
    Open-More 'Мастер и мета'
    Get-Node $role | Out-Null
    $preview = $null
    for ($attempt = 0; $attempt -lt 12 -and !$preview; $attempt++) {
        $screen = Read-Screen
        $preview = $screen.SelectSingleNode('//node[contains(@text, "{{период}}")]')
        if (!$preview) {
            $bounds = [regex]::Matches($screen.SelectSingleNode('/hierarchy/node').bounds, '\d+')
            $width = [int]$bounds[2].Value
            $height = [int]$bounds[3].Value
            & $adb -s $Serial shell input swipe ([int]($width * .965)) ([int]($height * .70)) ([int]($width * .965)) ([int]($height * .29)) 320
        }
    }
    if (!$preview) { throw 'The master prompt preview has no variables.' }
    Tap-Text 'Открыть в редакторе' 4
    Get-Node ('Мастер-промпт: ' + $role) 3 | Out-Null
    Get-Node 'Заполнить и копировать' 4 | Out-Null
    Tap-Text 'Сохранить' 4
    Open-More 'Мастер и мета'
    Tap-Text 'Очистить поля'
    Tap-Text 'Очистить'
    Get-Node 'Заполнить примером' | Out-Null

    Open-More 'AI-помощник'
    Get-Node 'Ключ OpenRouter не сохранён.' 2 | Out-Null
    Tap-Text 'Найди противоречия и пробелы.' 3
    Tap-Text 'Спросить' 4
    Get-Node 'Сохраните ключ OpenRouter в настройках.' | Out-Null
}

function Find-Containing([string]$Part, [int]$Scroll = 12) {
    for ($attempt = 0; $attempt -le $Scroll; $attempt++) {
        $screen = Read-Screen
        $node = $screen.SelectSingleNode("//node[contains(@text, `"$Part`")]")
        if ($node) { return $node }
        $bounds = [regex]::Matches($screen.SelectSingleNode('/hierarchy/node').bounds, '\d+')
        & $adb -s $Serial shell input swipe ([int]([int]$bounds[2].Value * .965)) ([int]([int]$bounds[3].Value * .70)) ([int]([int]$bounds[2].Value * .965)) ([int]([int]$bounds[3].Value * .29)) 320
    }
    throw "Cannot find text containing [$Part]."
}

function Test-MetaAndAppBuilder {
    # Meta prompt: the kind switch, its example and the fixed core principles.
    Open-More 'Мастер и мета'
    Tap-Text 'Мета-промпт'
    if (Find-Node (Read-Screen) 'Очистить поля') {
        Tap-Text 'Очистить поля'
        Tap-Text 'Очистить'
    }
    Tap-Text 'Заполнить примером'
    Get-Node 'Генератор промптов для карточек товаров' | Out-Null
    Find-Containing '## Базовые принципы' | Out-Null
    # The clear button sits above the result; reopening the screen resets the scroll.
    Tap-Text 'Студия'
    Open-More 'Мастер и мета'
    Tap-Text 'Очистить поля'
    Tap-Text 'Очистить'
    Tap-Text 'Мастер-промпт'

    # App from scratch: the example survives a restart and saving creates a history record.
    $title = 'Программа с нуля: Семейный бюджет'
    Open-More 'Программа с нуля'
    if (Find-Node (Read-Screen) 'Очистить поля') {
        Tap-Text 'Очистить поля'
        Tap-Text 'Очистить'
    }
    Tap-Text 'Заполнить примером'
    Get-Node 'Семейный бюджет' | Out-Null
    Start-Studio
    Open-More 'Программа с нуля'
    Get-Node 'Семейный бюджет' | Out-Null
    Find-Containing ('# ' + $title) | Out-Null
    Find-Containing '### Этап 8. Сборка и выпуск' 2 | Out-Null
    Tap-Text 'Сохранить в проект' 12
    Get-Node 'Этапы сохранены в историю и в новый проект.' | Out-Null
    Tap-Text 'Открыть в редакторе' 2
    Get-Node $title 3 | Out-Null
    Tap-Text 'Проверить и исправить' 4
    Get-Node 'Проверка и исправление' | Out-Null
    Start-Sleep -Seconds 1
    if (!(Read-Screen).SelectSingleNode('//node[starts-with(@text, "Оценка без AI: ")]')) { throw 'The local score is missing.' }
    Tap-Text 'Закрыть'
    Tap-Text 'Сохранить' 4
    Open-Library 'История'
    Get-Node $title 3 | Out-Null
    Open-More 'Программа с нуля'
    Tap-Text 'Очистить поля'
    Tap-Text 'Очистить'
    Get-Node 'Заполнить примером' | Out-Null
}

function Test-OfflineCreation {
    # No key, no network: an example becomes a prompt, its help opens and the result reaches the editor.
    Tap-Text 'Студия'
    Get-Node 'Без AI: текст остаётся на устройстве' | Out-Null
    Tap-Text 'Справка: Описание задачи' 2
    Get-Node 'Как заполнить' | Out-Null
    Tap-Text 'Вставить пример'
    Find-Containing 'Что я понял' 3 | Out-Null
    Tap-Text 'Создать промпт'
    Get-Node 'Текст промпта' 3 | Out-Null
    Find-Containing 'Как получился промпт' 6 | Out-Null
    Open-Library 'История'
    Open-More 'Справка'
    Get-Node 'С чего начать' | Out-Null
    Tap-Text 'Студия'
    Clear-StudioDraft
}

function Test-RepoOffline {
    # Offline: the repository screen opens from Home and reports the network error in plain words.
    Tap-Text 'Главная'
    Tap-Text 'Промпт по репозиторию GitHub'
    Tap-Text 'https://github.com/owner/repo'
    & $adb -s $Serial shell input text 'octo/demo'
    Close-Keyboard
    Tap-Text 'Загрузить'
    Find-Containing 'Нет связи с GitHub' 2 | Out-Null
}

$wifi = (& $adb -s $Serial shell settings get global wifi_on).Trim()
$mobile = (& $adb -s $Serial shell settings get global mobile_data).Trim()
try {
    & $adb -s $Serial shell svc wifi disable
    & $adb -s $Serial shell svc data disable
    Start-Studio
    if ($CompactOnly) {
        if (Find-Node (Read-Screen) $body) { Clear-StudioDraft }
        Test-CompactTemplate
        Write-Output 'Compact template variable substitution and clearing passed.'
        return
    }
    $priorFixtureDraft = (Read-Screen).SelectNodes('//node') | Where-Object { $_.text -match '^ForgeSmoke\d+Draft$' } | Select-Object -First 1
    if ($priorFixtureDraft) {
        Clear-StudioDraft
        Start-Studio
    }
    if ($PreviousPromptTitle) {
        Open-Library 'История'
        Get-Node $PreviousPromptTitle 10 | Out-Null
        Tap-Text 'Студия'
        Write-Output "Prompt from the prior APK survived upgrade ($PreviousPromptTitle)."
    }

    Tap-Text 'Опишите задачу или вставьте промпт' 2
    & $adb -s $Serial shell input text $draft
    Close-Keyboard
    Get-Node $draft 2 | Out-Null
    Choose-Mode 'Аудит'
    & $adb -s $Serial shell input keyevent 3
    Start-Studio
    Get-Node 'Провести аудит' | Out-Null
    Get-Node $draft 2 | Out-Null

    Tap-Text 'Редактор'
    Tap-Text 'Новый промпт'
    Tap-Text 'Название'
    & $adb -s $Serial shell input text $fixture
    Close-Keyboard
    Tap-Text 'Текст промпта'
    & $adb -s $Serial shell input text $body
    Close-Keyboard
    Tap-Text 'Сохранить' 4
    Start-Sleep -Seconds 1
    if (Find-Node (Read-Screen) 'Черновик редактора') { throw 'The saved prompt is still marked as a draft.' }
    Tap-Action 'Сохранить как шаблон'
    Get-Node 'Шаблон из редактора' | Out-Null
    Tap-Text 'Сохранить'
    Open-Library 'История'
    Get-Node $fixture 3 | Out-Null
    Get-Node $body 2 | Out-Null

    Start-Studio
    Open-Library 'История'
    Get-Node $fixture 3 | Out-Null
    Tap-Text $fixture
    Tap-Text $body 3
    & $adb -s $Serial shell input keyevent 123
    & $adb -s $Serial shell input text 'Extra'
    Close-Keyboard
    Get-Node $editorDraft 2 | Out-Null
    Start-Studio
    Tap-Text 'Редактор'
    Get-Node 'Черновик редактора' 2 | Out-Null
    Get-Node $editorDraft 2 | Out-Null
    Tap-Text 'Новый промпт'
    Get-Node 'Заменить черновик редактора?' | Out-Null
    Tap-Text 'Отмена'
    Get-Node $editorDraft | Out-Null
    Tap-Action 'Сравнить'
    Get-Node 'Сохранённый текст' 2 | Out-Null
    if (!(Read-Screen).SelectSingleNode('//node[starts-with(@text, "Оценка токенов")]')) {
        throw 'Comparison did not display the token estimate.'
    }
    Tap-Text 'Редактор'
    Tap-Text $editorDraft 3
    & $adb -s $Serial shell input keyevent 123
    & $adb -s $Serial shell input text 'Later'
    Close-Keyboard
    Open-More 'Сравнение'
    Tap-Text 'После'
    Get-Node ($editorDraft + 'Later') 3 | Out-Null
    Tap-Text 'Редактор'
    Tap-Text 'Сбросить правки' 2
    Tap-Text 'Сбросить'
    Tap-Action 'Доработать в студии'
    Get-Node 'Заменить черновик?' | Out-Null
    Tap-Text 'Отмена'
    Tap-Text 'Студия'
    Get-Node $draft 2 | Out-Null
    Open-Library 'Шаблоны'
    Tap-Text 'Поиск шаблонов'
    & $adb -s $Serial shell input text $fixture
    Close-Keyboard
    Get-Node $fixture 2 | Out-Null
    Tap-Text 'В студию' 4
    Get-Node 'Заменить черновик?' | Out-Null
    Tap-Text 'Заменить'
    Get-Node $body 3 | Out-Null
    Clear-StudioDraft
    Start-Studio
    Get-Node 'Опишите задачу или вставьте промпт' 3 | Out-Null
    if (Find-Node (Read-Screen) $body) { throw 'The cleared draft came back after restart.' }

    Test-CompactTemplate
    Test-DialogKeepsInput
    Test-IncomingText
    Test-EditorTools
    Test-OfflineCreation
    Test-MasterAndAssistant
    Test-MetaAndAppBuilder
    Test-RepoOffline
    Tap-Text 'Настройки'
    Get-Node 'Сохранённого ключа нет' 3 | Out-Null
    Get-Node 'Экспертный вид' 6 | Out-Null

    Write-Output "First run, home, offline editor and studio recovery, comparison, history, templates, dialogs, replacement confirmation, shared text, editor tools, offline prompt creation with help, master and meta prompt builder, app-from-scratch builder, assistant gate and offline repository error passed ($fixture)."
} finally {
    if ($wifi -ne '0') { & $adb -s $Serial shell svc wifi enable }
    if ($mobile -ne '0' -and $mobile -ne 'null') { & $adb -s $Serial shell svc data enable }
}
