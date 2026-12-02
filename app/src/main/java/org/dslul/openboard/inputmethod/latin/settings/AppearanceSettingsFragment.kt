/*
 * Copyright (C) 2014 The Android Open Source Project
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package org.dslul.openboard.inputmethod.latin.settings

import android.os.Build
import android.os.Bundle
import android.preference.ListPreference
import android.preference.Preference
import android.preference.PreferenceGroup
import android.preference.TwoStatePreference
import org.dslul.openboard.inputmethod.keyboard.KeyboardTheme
import org.dslul.openboard.inputmethod.latin.R
import org.dslul.openboard.inputmethod.latin.common.Constants
import org.dslul.openboard.inputmethod.latin.define.ProductionFlags
import java.util.*

/**
 * "Appearance" settings sub screen.
 * TASK 3: Cleaned up — only theme_family, theme_variant, theme_key_borders,
 * and pref_show_voice_input_key remain in the XML.
 * References to removed prefs (amoledMode, dayNight, customInputStyles,
 * splitKeyboard, keyboardHeight) are guarded with null-safety.
 */
class AppearanceSettingsFragment : SubScreenFragment(), Preference.OnPreferenceChangeListener {

    private var selectedThemeId = 0

    private lateinit var themeFamilyPref: ListPreference
    private lateinit var themeVariantPref: ListPreference
    private lateinit var keyBordersPref: TwoStatePreference
    private var heightScalePref: SeekBarDialogPreference? = null
    private var appearanceGroup: PreferenceGroup? = null

    // TASK 3: amoledModePref and dayNightPref removed from XML → nullable to avoid crash
    private var amoledModePref: TwoStatePreference? = null
    private var dayNightPref: TwoStatePreference? = null


    override fun onCreate(icicle: Bundle?) {
        super.onCreate(icicle)
        addPreferencesFromResource(R.xml.prefs_screen_appearance)
        val keyboardTheme = KeyboardTheme.getKeyboardTheme(activity)
        selectedThemeId = keyboardTheme.mThemeId

        // TASK 3: dayNight removed from XML; removePreference is safe (no-op if not found)
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            removePreference(Settings.PREF_THEME_DAY_NIGHT)
        }
        setupTheme()

        // TASK 3: PREF_ENABLE_SPLIT_KEYBOARD removed from XML → removePreference is safe (no-op)
        if (!ProductionFlags.IS_SPLIT_KEYBOARD_SUPPORTED ||
                Constants.isPhone(Settings.readScreenMetrics(resources))) {
            removePreference(Settings.PREF_ENABLE_SPLIT_KEYBOARD)
        }
        setupKeyboardHeight(
                Settings.PREF_KEYBOARD_HEIGHT_SCALE, SettingsValues.DEFAULT_SIZE_SCALE)
        appearanceGroup = preferenceScreen.findPreference(Settings.PREF_THEME_FAMILY)
                ?.parent as? PreferenceGroup
        heightScalePref = findPreference(Settings.PREF_KEYBOARD_HEIGHT_SCALE) as? SeekBarDialogPreference
        syncKeyboardHeightVisibility(
                sharedPreferences.getBoolean(DebugSettings.PREF_RESIZE_KEYBOARD, false))
    }

    override fun onResume() {
        super.onResume()
        updateThemePreferencesState()
        // TASK 3: PREF_CUSTOM_INPUT_STYLES removed from XML.
        // updateCustomInputStylesSummary() does NOT handle null → NPE crash.
        // Solution: skip this call entirely since the preference no longer exists.
        // CustomInputStyleSettingsFragment.updateCustomInputStylesSummary(
        //         findPreference(Settings.PREF_CUSTOM_INPUT_STYLES))
    }

    override fun onPreferenceChange(preference: Preference, value: Any?): Boolean {
        (preference as? ListPreference)?.apply {
            summary = entries[entryValues.indexOfFirst { it == value }]
        }
        saveSelectedThemeId()
        return true
    }

    private fun saveSelectedThemeId(
            family: String = themeFamilyPref.value,
            variant: String = themeVariantPref.value,
            keyBorders: Boolean = keyBordersPref.isChecked,
            dayNight: Boolean = dayNightPref?.isChecked ?: false,
            amoledMode: Boolean = amoledModePref?.isChecked ?: false
    ) {
        selectedThemeId = KeyboardTheme.getThemeForParameters(family, variant, keyBorders, dayNight, amoledMode)
        KeyboardTheme.saveKeyboardThemeId(selectedThemeId, sharedPreferences)
    }

    private fun updateThemePreferencesState(skipThemeFamily: Boolean = false, skipThemeVariant: Boolean = false) {
        val themeFamily = KeyboardTheme.getThemeFamily(selectedThemeId)
        val isLegacyFamily = KeyboardTheme.THEME_FAMILY_HOLO == themeFamily
        if (!skipThemeFamily) {
            themeFamilyPref.apply {
                value = themeFamily
                summary = entries[entryValues.indexOf(themeFamily)]
            }
        }
        val variants = KeyboardTheme.THEME_VARIANTS[themeFamily]
            ?: KeyboardTheme.THEME_VARIANTS[KeyboardTheme.THEME_FAMILY_MATERIAL]!!
        val variantEntries = if (KeyboardTheme.THEME_FAMILY_HOLO == themeFamily) {
            resources.getTextArray(R.array.settings_theme_variant_holo_entries)
        } else {
            resources.getTextArray(R.array.settings_theme_variant_material_entries)
        }
        val variantValues = if (KeyboardTheme.THEME_FAMILY_HOLO == themeFamily) {
            resources.getTextArray(R.array.settings_theme_variant_holo_values)
        } else {
            resources.getTextArray(R.array.settings_theme_variant_material_values)
        }
        val variant = KeyboardTheme.getThemeVariant(selectedThemeId)
        if (!skipThemeVariant) {
            themeVariantPref.apply {
                entries = variantEntries
                entryValues = variantValues.map { it.toString() }.toTypedArray()
                value = (variant ?: variantValues[0]).toString()
                summary = variantEntries.getOrNull(variantValues.indexOfFirst { it.toString() == variant }) ?: variantEntries[0]
                isEnabled = isLegacyFamily || !KeyboardTheme.getIsDayNight(selectedThemeId)
            }
        }
        keyBordersPref.apply {
            isEnabled = !isLegacyFamily && !(amoledModePref?.isChecked ?: false)
            isChecked = isLegacyFamily || KeyboardTheme.getHasKeyBorders(selectedThemeId)
        }
        // TASK 3: amoledModePref is null (removed from XML) — skip safely
        amoledModePref?.apply {
            isEnabled = !isLegacyFamily && variant != KeyboardTheme.THEME_VARIANT_LIGHT
                    && !KeyboardTheme.getHasKeyBorders(selectedThemeId)
            isChecked = !isLegacyFamily && KeyboardTheme.getIsAmoledMode(selectedThemeId)
        }
        dayNightPref?.apply {
            isEnabled = !isLegacyFamily
            isChecked = !isLegacyFamily && KeyboardTheme.getIsDayNight(selectedThemeId)
        }
    }

    private fun setupTheme() {
        themeFamilyPref = preferenceScreen.findPreference(Settings.PREF_THEME_FAMILY) as ListPreference
        themeFamilyPref.apply {
            entries = resources.getTextArray(R.array.settings_theme_family_entries)
            entryValues = resources.getTextArray(R.array.settings_theme_family_values)
            onPreferenceChangeListener = Preference.OnPreferenceChangeListener { _, value ->
                summary = entries[entryValues.indexOfFirst { it == value }]
                saveSelectedThemeId(family = value as String)
                updateThemePreferencesState(skipThemeFamily = true)
                true
            }
        }
        themeVariantPref = preferenceScreen.findPreference(Settings.PREF_THEME_VARIANT) as ListPreference
        themeVariantPref.apply {
            onPreferenceChangeListener = Preference.OnPreferenceChangeListener { _, value ->
                summary = entries[entryValues.indexOfFirst { it == value }]
                saveSelectedThemeId(variant = value as String)
                updateThemePreferencesState(skipThemeFamily = true, skipThemeVariant = true)
                true
            }
        }
        keyBordersPref = preferenceScreen.findPreference(Settings.PREF_THEME_KEY_BORDERS) as TwoStatePreference
        keyBordersPref.onPreferenceChangeListener = Preference.OnPreferenceChangeListener { _, value ->
            saveSelectedThemeId(keyBorders = value as Boolean)
            updateThemePreferencesState(skipThemeFamily = true)
            true
        }
        // TASK 3: amoledModePref removed from XML → findPreference returns null → nullable var
        amoledModePref = preferenceScreen.findPreference(Settings.PREF_THEME_AMOLED_MODE) as? TwoStatePreference
        amoledModePref?.onPreferenceChangeListener = Preference.OnPreferenceChangeListener { _, value ->
            saveSelectedThemeId(amoledMode = value as Boolean)
            updateThemePreferencesState(skipThemeFamily = true)
            true
        }
        // TASK 3: dayNightPref removed from XML → stays null → all usages already null-safe
        dayNightPref = preferenceScreen.findPreference(Settings.PREF_THEME_DAY_NIGHT) as? TwoStatePreference
        dayNightPref?.onPreferenceChangeListener = Preference.OnPreferenceChangeListener { _, value ->
            saveSelectedThemeId(dayNight = value as Boolean)
            updateThemePreferencesState(skipThemeFamily = true)
            true
        }
    }

    private fun setupKeyboardHeight(prefKey: String, defaultValue: Float) {
        val prefs = sharedPreferences
        val pref = findPreference(prefKey) as? SeekBarDialogPreference
        val resizePref = findPreference(DebugSettings.PREF_RESIZE_KEYBOARD) as? TwoStatePreference
        heightScalePref = pref
        pref?.setInterface(object : SeekBarDialogPreference.ValueProxy {

            private fun getValueFromPercentage(percentage: Int) =  percentage / PERCENTAGE_FLOAT

            private fun getPercentageFromValue(floatValue: Float) = (floatValue * PERCENTAGE_FLOAT).toInt()

            override fun writeValue(value: Int, key: String) = prefs.edit()
                    .putFloat(key, getValueFromPercentage(value)).apply()

            override fun writeDefaultValue(key: String) = prefs.edit().remove(key).apply()

            override fun readValue(key: String) = getPercentageFromValue(
                    Settings.readKeyboardHeight(prefs, defaultValue))

            override fun readDefaultValue(key: String) = getPercentageFromValue(defaultValue)

            override fun getValueText(value: Int) = String.format(Locale.ROOT, "%d%%", value)

            override fun feedbackValue(value: Int) = Unit
        })
        resizePref?.let { checkbox ->
            pref?.isEnabled = checkbox.isChecked
            checkbox.onPreferenceChangeListener = Preference.OnPreferenceChangeListener { _, value ->
                syncKeyboardHeightVisibility(value as Boolean)
                true
            }
        }
    }

    private fun syncKeyboardHeightVisibility(isResizeEnabled: Boolean) {
        val group = appearanceGroup ?: return
        val preference = heightScalePref ?: return
        val isPresent = group.findPreference(Settings.PREF_KEYBOARD_HEIGHT_SCALE) != null
        if (isResizeEnabled && !isPresent) {
            group.addPreference(preference)
        } else if (!isResizeEnabled && isPresent) {
            group.removePreference(preference)
        }
        preference.isEnabled = isResizeEnabled
    }

    companion object {
        private const val PERCENTAGE_FLOAT = 100.0f
    }
}
