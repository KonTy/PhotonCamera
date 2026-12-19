package com.particlesdevs.photoncamera.ui.settings;

import android.app.Activity;
import android.content.Context;
import android.content.SharedPreferences;

import androidx.appcompat.app.AlertDialog;
import androidx.preference.Preference;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** Dialog flow for moving or reordering a setting; writes {@link SettingsOverrides}. */
final class SettingsArranger {
    private SettingsArranger() {}

    static void show(Context context, SharedPreferences prefs,
                     List<SettingsRegistry.TabPlan> plan, Map<String, Preference> live,
                     SettingsOverrides overrides) {
        List<String> keys = new ArrayList<>();
        List<String> groupOfKey = new ArrayList<>();
        List<CharSequence> labels = new ArrayList<>();
        for (SettingsRegistry.TabPlan tp : plan) {
            for (SettingsRegistry.GroupPlan gp : tp.groups) {
                for (String key : gp.keys) {
                    Preference p = live.get(key);
                    if (p == null || p.getTitle() == null) continue;
                    keys.add(key);
                    groupOfKey.add(gp.group.id);
                    labels.add(p.getTitle() + "  \u2022  " + gp.group.title);
                }
            }
        }
        new AlertDialog.Builder(context).setTitle("Choose a setting")
                .setItems(labels.toArray(new CharSequence[0]), (d, i) ->
                        actions(context, prefs, plan, overrides, keys.get(i), groupOfKey.get(i),
                                labels.get(i)))
                .setNegativeButton("Close", null).show();
    }

    private static List<String> keysIn(List<SettingsRegistry.TabPlan> plan, String groupId) {
        for (SettingsRegistry.TabPlan tp : plan)
            for (SettingsRegistry.GroupPlan gp : tp.groups)
                if (gp.group.id.equals(groupId)) return gp.keys;
        return new ArrayList<>();
    }

    private static void actions(Context context, SharedPreferences prefs,
                                List<SettingsRegistry.TabPlan> plan, SettingsOverrides overrides,
                                String key, String groupId, CharSequence label) {
        CharSequence[] items = {"Move up", "Move down", "Move to another group\u2026"};
        new AlertDialog.Builder(context).setTitle(label)
                .setItems(items, (d, which) -> {
                    if (which == 2) {
                        chooseGroup(context, prefs, plan, overrides, key);
                        return;
                    }
                    overrides.shift(key, groupId, keysIn(plan, groupId), which == 0 ? -1 : 1);
                    save(context, prefs, overrides);
                })
                .setNegativeButton("Cancel", null).show();
    }

    private static void chooseGroup(Context context, SharedPreferences prefs,
                                    List<SettingsRegistry.TabPlan> plan,
                                    SettingsOverrides overrides, String key) {
        List<SettingsRegistry.Group> groups = new ArrayList<>(SettingsRegistry.GROUPS);
        CharSequence[] names = new CharSequence[groups.size()];
        for (int i = 0; i < names.length; i++) {
            names[i] = groups.get(i).tab.title + "  \u203A  " + groups.get(i).title;
        }
        new AlertDialog.Builder(context).setTitle("Move to")
                .setItems(names, (d, i) -> {
                    String target = groups.get(i).id;
                    overrides.moveToGroup(key, target, keysIn(plan, target));
                    save(context, prefs, overrides);
                })
                .setNegativeButton("Cancel", null).show();
    }

    static void reset(Context context, SharedPreferences prefs) {
        new AlertDialog.Builder(context).setTitle("Reset layout?")
                .setMessage("Every setting returns to its default group and position. "
                        + "Your setting values are not changed.")
                .setPositiveButton("Reset", (d, w) -> {
                    prefs.edit().remove(SettingsOverrides.PREF_KEY).apply();
                    refresh(context);
                })
                .setNegativeButton("Cancel", null).show();
    }

    private static void save(Context context, SharedPreferences prefs, SettingsOverrides overrides) {
        prefs.edit().putString(SettingsOverrides.PREF_KEY, overrides.serialize()).apply();
        refresh(context);
    }

    private static void refresh(Context context) {
        if (context instanceof Activity) ((Activity) context).recreate();
    }
}
