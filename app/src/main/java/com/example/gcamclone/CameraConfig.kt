package com.example.gcamclone

import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserFactory
import java.io.StringReader

data class CameraConfig(
    // Mode AI Otomatis
    val aiSceneEnabled: Boolean = true,

    // Parameter Manual Sensor (Camera2)
    val isManualExposure: Boolean = false,
    val iso: Int = 400,                      // Rentang umum: 100 - 3200
    val shutterSpeedNs: Long = 16_666_666L,  // 1/60s dalam nanodetik

    val isManualFocus: Boolean = false,
    val focusDistance: Float = 0.0f,         // 0.0 = Infinity, max = macro

    val isManualWb: Boolean = false,
    val whiteBalanceKelvin: Int = 5500,      // Rentang: 2500K - 8000K

    // Parameter Pemrosesan Ala Libpatcher
    val sharpness: Float = 1.0f,             // 0.0 (Soft) - 2.0 (Tajam)
    val contrast: Float = 1.0f,              // 0.5 - 2.0
    val saturation: Float = 1.0f             // 0.0 (B&W) - 2.0 (Vivid)
) {
    fun toXmlString(): String {
        return """
            <?xml version='1.0' encoding='utf-8' standalone='yes' ?>
            <map>
                <boolean name="ai_scene_enabled" value="$aiSceneEnabled" />
                <boolean name="manual_exposure" value="$isManualExposure" />
                <int name="pref_iso_key" value="$iso" />
                <long name="pref_shutter_ns_key" value="$shutterSpeedNs" />
                <boolean name="manual_focus" value="$isManualFocus" />
                <float name="pref_focus_distance_key" value="$focusDistance" />
                <boolean name="manual_wb" value="$isManualWb" />
                <int name="pref_wb_kelvin_key" value="$whiteBalanceKelvin" />
                <float name="lib_sharpness_key" value="$sharpness" />
                <float name="lib_contrast_key" value="$contrast" />
                <float name="lib_saturation_key" value="$saturation" />
            </map>
        """.trimIndent()
    }

    companion object {
        fun fromXmlString(xmlContent: String): CameraConfig {
            var config = CameraConfig()
            val factory = XmlPullParserFactory.newInstance()
            val parser = factory.newPullParser()
            parser.setInput(StringReader(xmlContent))

            var eventType = parser.eventType
            while (eventType != XmlPullParser.END_DOCUMENT) {
                if (eventType == XmlPullParser.START_TAG) {
                    val name = parser.getAttributeValue(null, "name")
                    val value = parser.getAttributeValue(null, "value")
                    if (name != null && value != null) {
                        when (name) {
                            "ai_scene_enabled" -> config = config.copy(aiSceneEnabled = value.toBooleanStrictOrNull() ?: true)
                            "manual_exposure" -> config = config.copy(isManualExposure = value.toBooleanStrictOrNull() ?: false)
                            "pref_iso_key" -> config = config.copy(iso = value.toIntOrNull() ?: 400)
                            "pref_shutter_ns_key" -> config = config.copy(shutterSpeedNs = value.toLongOrNull() ?: 16_666_666L)
                            "manual_focus" -> config = config.copy(isManualFocus = value.toBooleanStrictOrNull() ?: false)
                            "pref_focus_distance_key" -> config = config.copy(focusDistance = value.toFloatOrNull() ?: 0f)
                            "manual_wb" -> config = config.copy(isManualWb = value.toBooleanStrictOrNull() ?: false)
                            "pref_wb_kelvin_key" -> config = config.copy(whiteBalanceKelvin = value.toIntOrNull() ?: 5500)
                            "lib_sharpness_key" -> config = config.copy(sharpness = value.toFloatOrNull() ?: 1.0f)
                            "lib_contrast_key" -> config = config.copy(contrast = value.toFloatOrNull() ?: 1.0f)
                            "lib_saturation_key" -> config = config.copy(saturation = value.toFloatOrNull() ?: 1.0f)
                        }
                    }
                }
                eventType = parser.next()
            }
            return config
        }
    }
}
