package com.particlesdevs.photoncamera.ui.settings;

import android.content.Context;

import androidx.preference.Preference;
import androidx.preference.PreferenceCategory;
import androidx.preference.PreferenceGroup;
import androidx.preference.PreferenceManager;
import androidx.preference.PreferenceScreen;

import com.particlesdevs.photoncamera.R;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Rebuilds the inflated preference tree into the registry's tab/group layout.
 * Widgets keep their XML definition; only their parent and order change.
 */
final class SettingsLayout {
    private SettingsLayout() {}

    /**
     * @param root   inflated {@code preferences.xml} screen; replaced in place
     * @param spare  a second inflation, the source of My Menu's duplicate widgets
     */
    static void apply(Context context, PreferenceManager manager, PreferenceScreen root,
                      PreferenceScreen spare, SettingsRegistry.Context state) {
        Map<String, Preference> live = new HashMap<>();
        for (SettingsRegistry.Setting st : SettingsRegistry.SETTINGS) {
            Preference p = root.findPreference(st.key);
            if (p != null) {
                detach(p);
                live.put(st.key, p);
            }
        }
        // Whatever is left (old categories and screens) is structure that the registry replaces.
        root.removeAll();
        root.setOrderingAsAdded(false);

        int tabOrder = 0;
        for (SettingsRegistry.TabPlan tp : SettingsRegistry.plan(state)) {
            PreferenceScreen tab = newScreen(context, manager, tp.tab.key, tp.tab.title);
            tab.setOrder(tabOrder++);
            root.addPreference(tab);
            tab.setOrderingAsAdded(false);
            int groupOrder = 0;
            for (SettingsRegistry.GroupPlan gp : tp.groups) {
                PreferenceCategory cat = newCategory(context, gp.group.preferenceKey(), gp.group.title);
                cat.setOrder(groupOrder++);
                tab.addPreference(cat);
                cat.setOrderingAsAdded(false);
                fill(cat, live, null, gp.keys);
            }
        }

        List<String> pinned = SettingsRegistry.myMenuKeys();
        if (!pinned.isEmpty()) {
            PreferenceScreen menu = newScreen(context, manager, SettingsRegistry.MY_MENU_KEY,
                    SettingsRegistry.MY_MENU_TITLE);
            menu.setOrder(tabOrder);
            root.addPreference(menu);
            menu.setOrderingAsAdded(false);
            PreferenceCategory cat = newCategory(context, "pref_group_mymenu", SettingsRegistry.MY_MENU_TITLE);
            cat.setOrder(0);
            menu.addPreference(cat);
            cat.setOrderingAsAdded(false);
            fill(cat, null, spare, pinned);
        }
    }

    private static void fill(PreferenceCategory cat, Map<String, Preference> live,
                             PreferenceScreen spare, List<String> keys) {
        int i = 0;
        for (String key : keys) {
            Preference p = spare != null ? spare.findPreference(key) : live.get(key);
            if (p == null) continue;
            if (spare != null) detach(p);
            p.setOrder(i++);
            cat.addPreference(p);
        }
    }

    private static void detach(Preference p) {
        if (p == null) return;
        PreferenceGroup parent = p.getParent();
        if (parent != null) parent.removePreference(p);
    }

    private static PreferenceScreen newScreen(Context context, PreferenceManager manager, String key,
                                              String title) {
        PreferenceScreen screen = manager.createPreferenceScreen(context);
        screen.setKey(key);
        screen.setTitle(title);
        screen.setPersistent(false);
        screen.setLayoutResource(R.layout.preference_with_margin);
        return screen;
    }

    private static PreferenceCategory newCategory(Context context, String key, String title) {
        PreferenceCategory cat = new PreferenceCategory(context);
        cat.setKey(key);
        cat.setTitle(title);
        cat.setLayoutResource(R.layout.preference_category_layout);
        cat.setPersistent(false);
        return cat;
    }
}
