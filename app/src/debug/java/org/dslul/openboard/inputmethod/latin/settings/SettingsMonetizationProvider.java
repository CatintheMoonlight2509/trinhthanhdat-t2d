package org.dslul.openboard.inputmethod.latin.settings;

final class SettingsMonetizationProvider {
    private SettingsMonetizationProvider() {}

    static SettingsMonetization create() {
        return new SettingsMonetizationImpl();
    }
}
