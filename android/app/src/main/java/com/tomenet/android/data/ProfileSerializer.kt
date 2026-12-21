package com.tomenet.android.data

import org.json.JSONArray
import org.json.JSONObject

/**
 * Versioned JSON serialization for WindowLayoutProfiles and KeyboardProfiles using org.json
 * (zero extra external dependencies; runs identically on Android and JVM unit tests).
 */
object ProfileSerializer {
    private const val SCHEMA_VERSION = 1

    fun workspaceToJson(bundle: WorkspaceProfilesBundle): String {
        val root = JSONObject()
        root.put("version", SCHEMA_VERSION)

        val slotsObj = JSONObject()
        for ((slot, id) in bundle.slotAssignments) {
            slotsObj.put(slot.name, id)
        }
        root.put("slotAssignments", slotsObj)

        val profilesArr = JSONArray()
        for (profile in bundle.profiles) {
            profilesArr.put(windowProfileToJson(profile))
        }
        root.put("profiles", profilesArr)
        return root.toString(2)
    }

    fun workspaceFromJson(raw: String): WorkspaceProfilesBundle {
        val root = JSONObject(raw)
        val slotsObj = root.optJSONObject("slotAssignments") ?: JSONObject()
        val slots = mutableMapOf<LayoutSlot, String>()
        for (slot in LayoutSlot.entries) {
            val id = slotsObj.optString(slot.name, "")
            if (id.isNotEmpty()) slots[slot] = id
        }

        val profilesArr = root.optJSONArray("profiles") ?: JSONArray()
        val profiles = mutableListOf<WindowLayoutProfile>()
        for (i in 0 until profilesArr.length()) {
            profiles += windowProfileFromJson(profilesArr.getJSONObject(i))
        }

        if (profiles.isEmpty()) return DefaultWindowLayouts.defaultBundle()
        return WorkspaceProfilesBundle(slots, profiles)
    }

    private fun windowProfileToJson(p: WindowLayoutProfile): JSONObject {
        val obj = JSONObject()
        obj.put("id", p.id)
        obj.put("name", p.name)
        obj.put("showBordersInPlayMode", p.showBordersInPlayMode)
        obj.put("showTitleBarsInPlayMode", p.showTitleBarsInPlayMode)
        obj.put("bigMap", p.bigMap)
        val arr = JSONArray()
        for (pane in p.panes) {
            val po = JSONObject()
            po.put("termIdx", pane.termIdx)
            po.put("visible", pane.visible)
            po.put("x", pane.x.toDouble())
            po.put("y", pane.y.toDouble())
            po.put("width", pane.width.toDouble())
            po.put("height", pane.height.toDouble())
            po.put("zIndex", pane.zIndex)
            po.put("resizeMode", pane.resizeMode.name)
            po.put("reflowFontSizeSp", pane.reflowFontSizeSp.toDouble())
            po.put("showTitleBar", pane.showTitleBar)
            arr.put(po)
        }
        obj.put("panes", arr)
        return obj
    }

    private fun windowProfileFromJson(obj: JSONObject): WindowLayoutProfile {
        val panesArr = obj.optJSONArray("panes") ?: JSONArray()
        val parsed = mutableMapOf<Int, WindowPaneConfig>()
        for (i in 0 until panesArr.length()) {
            val po = panesArr.getJSONObject(i)
            val idx = po.optInt("termIdx", i).coerceIn(0, 9)
            val mode = runCatching {
                SubWindowResizeMode.valueOf(po.optString("resizeMode", SubWindowResizeMode.FONT_SCALE.name))
            }.getOrDefault(SubWindowResizeMode.FONT_SCALE)
            parsed[idx] = WorkspaceGeometry.clampAndSnapPane(
                WindowPaneConfig(
                    termIdx = idx,
                    visible = if (idx == 0) true else po.optBoolean("visible", false),
                    x = po.optDouble("x", 0.0).toFloat(),
                    y = po.optDouble("y", 0.0).toFloat(),
                    width = po.optDouble("width", 0.4).toFloat(),
                    height = po.optDouble("height", 0.35).toFloat(),
                    zIndex = po.optInt("zIndex", idx),
                    resizeMode = if (idx == 0) SubWindowResizeMode.FONT_SCALE else mode,
                    reflowFontSizeSp = po.optDouble("reflowFontSizeSp", 11.0).toFloat().coerceIn(7f, 28f),
                    showTitleBar = po.optBoolean("showTitleBar", idx != 0)
                )
            )
        }
        val complete = (0..9).map { idx -> parsed[idx] ?: DefaultWindowLayouts.fallbackPane(idx) }
        return WindowLayoutProfile(
            id = obj.optString("id", "custom_layout"),
            name = obj.optString("name", "Custom Layout"),
            showBordersInPlayMode = obj.optBoolean("showBordersInPlayMode", true),
            showTitleBarsInPlayMode = obj.optBoolean("showTitleBarsInPlayMode", true),
            bigMap = obj.optBoolean("bigMap", false),
            panes = complete
        )
    }

    fun keyboardToJson(profile: KeyboardProfile): String {
        val obj = JSONObject()
        obj.put("version", SCHEMA_VERSION)
        obj.put("id", profile.id)
        obj.put("name", profile.name)
        obj.put("displayMode", profile.displayMode.name)
        obj.put("dockHeightDp", profile.dockHeightDp.toDouble())
        obj.put("overlayAlpha", profile.overlayAlpha.toDouble())
        obj.put("snapGridDp", profile.snapGridDp.toDouble())
        obj.put("activeLayerId", profile.activeLayerId)

        val layersArr = JSONArray()
        for (layer in profile.layers) {
            val lo = JSONObject()
            lo.put("id", layer.id)
            lo.put("name", layer.name)
            val btnsArr = JSONArray()
            for (btn in layer.buttons) {
                val bo = JSONObject()
                bo.put("id", btn.id)
                bo.put("label", btn.label)
                bo.put("subLabel", btn.subLabel)
                bo.put("xDp", btn.xDp.toDouble())
                bo.put("yDp", btn.yDp.toDouble())
                bo.put("widthDp", btn.widthDp.toDouble())
                bo.put("heightDp", btn.heightDp.toDouble())
                bo.put("zIndex", btn.zIndex)
                bo.put("actionType", btn.actionType.name)
                bo.put("value", btn.value)
                bo.put("ctrl", btn.ctrl)
                bo.put("shift", btn.shift)
                bo.put("alt", btn.alt)
                bo.put("repeatOnHold", btn.repeatOnHold)

                val so = JSONObject()
                so.put("fontSizeSp", btn.style.fontSizeSp.toDouble())
                so.put("textColorArgb", btn.style.textColorArgb)
                so.put("bgColorArgb", btn.style.bgColorArgb)
                so.put("pressedBgColorArgb", btn.style.pressedBgColorArgb)
                so.put("borderColorArgb", btn.style.borderColorArgb)
                so.put("borderWidthDp", btn.style.borderWidthDp.toDouble())
                so.put("cornerRadiusDp", btn.style.cornerRadiusDp.toDouble())
                so.put("alpha", btn.style.alpha.toDouble())
                bo.put("style", so)

                btnsArr.put(bo)
            }
            lo.put("buttons", btnsArr)
            layersArr.put(lo)
        }
        obj.put("layers", layersArr)
        return obj.toString(2)
    }

    fun keyboardFromJson(raw: String): KeyboardProfile {
        val obj = JSONObject(raw)
        val displayMode = runCatching {
            KeyboardDisplayMode.valueOf(obj.optString("displayMode", KeyboardDisplayMode.DOCKED.name))
        }.getOrDefault(KeyboardDisplayMode.DOCKED)

        val layersArr = obj.optJSONArray("layers") ?: JSONArray()
        val layers = mutableListOf<KeyboardLayer>()
        for (i in 0 until layersArr.length()) {
            val lo = layersArr.getJSONObject(i)
            val btnsArr = lo.optJSONArray("buttons") ?: JSONArray()
            val buttons = mutableListOf<KeyButtonConfig>()
            for (j in 0 until btnsArr.length()) {
                val bo = btnsArr.getJSONObject(j)
                val actionType = runCatching {
                    KeyActionType.valueOf(bo.optString("actionType", KeyActionType.KEY_CHAR.name))
                }.getOrDefault(KeyActionType.KEY_CHAR)
                val so = bo.optJSONObject("style") ?: JSONObject()
                val style = KeyButtonStyle(
                    fontSizeSp = so.optDouble("fontSizeSp", 15.0).toFloat().coerceIn(8f, 36f),
                    textColorArgb = so.optLong("textColorArgb", 0xFFF1F5F9L),
                    bgColorArgb = so.optLong("bgColorArgb", 0xFF1E293BL),
                    pressedBgColorArgb = so.optLong("pressedBgColorArgb", 0xFF3B82F6L),
                    borderColorArgb = so.optLong("borderColorArgb", 0xFF475569L),
                    borderWidthDp = so.optDouble("borderWidthDp", 1.2).toFloat().coerceIn(0f, 6f),
                    cornerRadiusDp = so.optDouble("cornerRadiusDp", 8.0).toFloat().coerceIn(0f, 48f),
                    alpha = so.optDouble("alpha", 0.94).toFloat().coerceIn(0.15f, 1f)
                )
                buttons += KeyButtonConfig(
                    id = bo.optString("id", "btn_${i}_$j"),
                    label = bo.optString("label", "?"),
                    subLabel = bo.optString("subLabel", ""),
                    xDp = bo.optDouble("xDp", 12.0).toFloat().coerceAtLeast(0f),
                    yDp = bo.optDouble("yDp", 12.0).toFloat().coerceAtLeast(0f),
                    widthDp = bo.optDouble("widthDp", 60.0).toFloat()
                        .coerceIn(KeyboardGeometry.MIN_BUTTON_W_DP, KeyboardGeometry.MAX_BUTTON_W_DP),
                    heightDp = bo.optDouble("heightDp", 44.0).toFloat()
                        .coerceIn(KeyboardGeometry.MIN_BUTTON_H_DP, KeyboardGeometry.MAX_BUTTON_H_DP),
                    zIndex = bo.optInt("zIndex", j),
                    actionType = actionType,
                    value = bo.optString("value", ""),
                    ctrl = bo.optBoolean("ctrl", false),
                    shift = bo.optBoolean("shift", false),
                    alt = bo.optBoolean("alt", false),
                    repeatOnHold = bo.optBoolean("repeatOnHold", false),
                    style = style
                )
            }
            layers += KeyboardLayer(
                id = lo.optString("id", "layer_$i"),
                name = lo.optString("name", "Layer ${i + 1}"),
                buttons = buttons
            )
        }

        if (layers.isEmpty()) return DefaultKeyboardProfiles.defaultProfile()
        val activeLayer = obj.optString("activeLayerId", layers.first().id)
            .takeIf { id -> layers.any { it.id == id } } ?: layers.first().id

        return KeyboardProfile(
            id = obj.optString("id", "custom_kb"),
            name = obj.optString("name", "Custom Keyboard"),
            displayMode = displayMode,
            dockHeightDp = obj.optDouble("dockHeightDp", 240.0).toFloat().coerceIn(120f, 520f),
            overlayAlpha = obj.optDouble("overlayAlpha", 0.75).toFloat().coerceIn(0.2f, 1f),
            snapGridDp = obj.optDouble("snapGridDp", 4.0).toFloat().coerceIn(0f, 24f),
            activeLayerId = activeLayer,
            layers = layers
        )
    }
}
