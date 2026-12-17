package org.churchpresenter.settings

import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals

/** The top bar's tab order, saved with the rest of the settings. */
class TabOrderSettingTest {

    private val json = Json { ignoreUnknownKeys = true }

    @Test
    fun `an absent tab order keeps the enum order`() {
        // A settings file from before this field existed must not need migrating — the default is
        // the enum's own order.
        assertEquals(emptyList(), json.decodeFromString(AppSettings.serializer(), "{}").tabOrder)
    }

    @Test
    fun `tab order survives the settings file`() {
        val order = listOf("MEDIA", "BIBLE", "SONGS")
        val settings = AppSettings(tabOrder = order)
        val written = json.encodeToString(AppSettings.serializer(), settings)
        val back = json.decodeFromString(AppSettings.serializer(), written)
        assertEquals(order, back.tabOrder)
    }
}
