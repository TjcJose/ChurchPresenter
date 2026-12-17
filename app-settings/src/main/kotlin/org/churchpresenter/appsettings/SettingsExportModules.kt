package org.churchpresenter.appsettings

import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import org.churchpresenter.settings.AppSettings
import org.churchpresenter.settings.CalendarSyncSettings
import org.churchpresenter.settings.withoutSecrets
import org.churchpresenter.strings.generated.resources.Res
import org.churchpresenter.strings.generated.resources.export_settings_module_advanced
import org.churchpresenter.strings.generated.resources.export_settings_module_announcements
import org.churchpresenter.strings.generated.resources.export_settings_module_appearance
import org.churchpresenter.strings.generated.resources.export_settings_module_bible
import org.churchpresenter.strings.generated.resources.export_settings_module_content
import org.churchpresenter.strings.generated.resources.export_settings_module_hymns
import org.churchpresenter.strings.generated.resources.export_settings_module_integrations
import org.churchpresenter.strings.generated.resources.export_settings_module_language
import org.churchpresenter.strings.generated.resources.export_settings_module_media
import org.churchpresenter.strings.generated.resources.export_settings_module_pictures
import org.churchpresenter.strings.generated.resources.export_settings_module_projection
import org.churchpresenter.strings.generated.resources.export_settings_module_schedule
import org.churchpresenter.strings.generated.resources.export_settings_module_songs
import org.churchpresenter.strings.generated.resources.export_settings_module_window
import org.jetbrains.compose.resources.StringResource

/** The JSON key marking which modules an export carries; import reads it to merge only those. */
const val EXPORTED_MODULES_KEY = "__exportedModules"

/**
 * One group of [AppSettings] fields the operator can export on its own, so a share or a backup
 * carries only what they chose. [keys] are the JSON property names the group writes; [labelKey] is
 * the module's name in the export dialog. [defaultSelected] marks the modules the dialog starts
 * checked.
 *
 * `settingsVersion` is always exported, whatever is selected, so import still migrates; the calendar
 * relay's pairing is never exported, being a credential rather than a preference.
 */
enum class SettingsExportModule(
    val labelKey: StringResource,
    val keys: Set<String>,
    val defaultSelected: Boolean = false,
) {
    BIBLE(Res.string.export_settings_module_bible, setOf("bibleSettings", "bibleEngineSettings"), defaultSelected = true),
    SONGS(
        Res.string.export_settings_module_songs,
        setOf(
            "songSettings", "songFavorites", "songFavoritesPanelHeightDp", "songBpm", "songCapo",
            "songColOrder", "songColWidthOrder", "songColWidthAlias", "songPanelHiddenLanguages",
            "songHiddenCols", "newSongSongbook",
        ),
        defaultSelected = true,
    ),
    APPEARANCE(
        Res.string.export_settings_module_appearance,
        setOf(
            "theme", "customThemeAccent", "customThemeColors", "customThemeDark",
            "uiFontFamily", "uiFontScale", "uiScale", "uiRowSpacing", "tabLabelStyle", "tabLabelMargin",
        ),
    ),
    PROJECTION(
        Res.string.export_settings_module_projection,
        setOf(
            "projectionSettings", "presentationSettings", "presentationRemoteSettings",
            "stageMonitorSettings", "presentationStorageDirectory", "clientPlaybackSettings",
        ),
    ),
    LANGUAGE(Res.string.export_settings_module_language, setOf("language")),
    WINDOW(
        Res.string.export_settings_module_window,
        setOf(
            "windowedLayout", "maximizedLayout", "windowPlacement", "windowWidth", "windowHeight",
            "windowX", "windowY", "hiddenTabs", "previewPanelWidthDp", "previewPanelCollapsed", "helper",
        ),
    ),
    HYMNS(Res.string.export_settings_module_hymns, setOf("hymnSettings", "hymnFavorites")),
    SCHEDULE(
        Res.string.export_settings_module_schedule,
        setOf(
            "scheduleStorageDirectory", "schedulePanelWidthDp", "schedulePanelCollapsed",
            "scheduleItemZoomPercent", "scheduleLegacyRowActions", "scheduleThumbnails",
            "scheduleHighlightLive", "scheduleToolbarIconSize", "hiddenScheduleButtons",
        ),
    ),
    MEDIA(Res.string.export_settings_module_media, setOf("mediaSettings", "mediaStorageDirectory", "mediaScaleMode")),
    PICTURES(
        Res.string.export_settings_module_pictures,
        setOf("pictureSettings", "backgroundSettings", "quickBackgrounds", "quickBackgroundsExpanded", "stockPhotoSettings"),
    ),
    ANNOUNCEMENTS(Res.string.export_settings_module_announcements, setOf("announcementsSettings")),
    CONTENT(
        Res.string.export_settings_module_content,
        setOf("messageTemplates", "props", "clearGroups", "macros", "control"),
    ),
    INTEGRATIONS(
        Res.string.export_settings_module_integrations,
        setOf(
            "serverSettings", "obsSettings", "atemSettings", "planningCenterSettings",
            "smugMugApiKey", "instanceLink", "companionSatelliteConnections",
        ),
    ),
    ADVANCED(
        Res.string.export_settings_module_advanced,
        setOf(
            "dictionarySettings", "qaSettings", "sttSettings", "keyboardShortcutSettings",
            "audioRecordingSettings", "webBookmarks", "crosswordUnlockedLevel", "crosswordProgress",
            "setupWizardShown", "analyticsReportingEnabled", "participateInPrereleases",
            "updateCheckInterval", "lastUpdateCheckTimestamp", "skippedUpdateVersion", "storyPrompt",
            "startupPrompts", "logRetentionDays", "profilesAdvanced", "profilesFoldedGroups",
            "signageStorageDirectory", "calendarStorageDirectory", "eulaAcceptedVersion",
        ),
    );

    companion object {
        /** The modules the export dialog starts with checked. */
        fun defaultSelection(): Set<SettingsExportModule> = entries.filter { it.defaultSelected }.toSet()
    }
}

private val exportJsonFormat = Json {
    encodeDefaults = true
    prettyPrint = true
}

/** This machine's settings as an export carrying only [selected] modules, plus the version key and
 *  the module marker. [withoutSecrets] leaves out every password, sign-in and API key. */
fun AppSettings.toExportJson(selected: Set<SettingsExportModule>, withoutSecrets: Boolean): String {
    val sanitized = if (withoutSecrets) withoutSecrets() else copy(calendarSync = CalendarSyncSettings())
    val full = exportJsonFormat.encodeToJsonElement(AppSettings.serializer(), sanitized).jsonObject
    val selectedKeys = selected.flatMap { it.keys }.toSet() + SETTINGS_VERSION_KEY
    val out = buildJsonObject {
        put(EXPORTED_MODULES_KEY, JsonArray(selected.map { JsonPrimitive(it.name) }))
        for ((key, value) in full) if (key in selectedKeys) put(key, value)
    }
    return exportJsonFormat.encodeToString(JsonObject.serializer(), out)
}

/** The modules an export file marked, or null when it is a full export (no marker, e.g. an old one). */
fun exportedModulesIn(raw: String): Set<SettingsExportModule>? {
    val root = runCatching { exportJsonFormat.parseToJsonElement(raw).jsonObject }.getOrNull() ?: return null
    val names = root[EXPORTED_MODULES_KEY]?.jsonArray?.mapNotNull { it.jsonPrimitive.contentOrNull } ?: return null
    return names.mapNotNull { name -> SettingsExportModule.entries.firstOrNull { it.name == name } }.toSet()
}

/**
 * [imported] (the migrated file) merged into this machine's current settings: the modules the file
 * exported keep the file's values, everything else stays as it is. A file with no module marker is
 * a full export and replaces the whole set.
 */
fun AppSettings.mergeImported(imported: AppSettings, raw: String): AppSettings {
    val selected = exportedModulesIn(raw) ?: return imported
    val importedJson = exportJsonFormat.encodeToJsonElement(AppSettings.serializer(), imported).jsonObject
    val currentJson = exportJsonFormat.encodeToJsonElement(AppSettings.serializer(), this).jsonObject
    val selectedKeys = selected.flatMap { it.keys }.toSet() + SETTINGS_VERSION_KEY
    val merged = buildJsonObject {
        for ((key, value) in currentJson) {
            put(key, if (key in selectedKeys) importedJson.getValue(key) else value)
        }
    }
    return exportJsonFormat.decodeFromJsonElement(AppSettings.serializer(), merged)
}

/** The JSON property name of the schema-version field, always exported so import still migrates. */
private const val SETTINGS_VERSION_KEY = "settingsVersion"
