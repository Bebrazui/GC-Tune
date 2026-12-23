package com.poc.gctune;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.view.View;
import android.widget.EditText;
import android.widget.LinearLayout;

/** Assistant / MiCTS / custom app / custom intent picker helpers extracted from Main. */
final class MainAssistantHelper {
    static final String MICTS_PKG = "com.parallelc.micts";

    interface TargetCallback {
        void onPick(String pkg, String target, String label);
    }

    private MainAssistantHelper() {}

static String resolveMictsComponent(Context ctx) {
        try {
            android.content.pm.PackageManager pm = ctx.getPackageManager();
            pm.getPackageInfo(MICTS_PKG, 0);
            Intent li = pm.getLaunchIntentForPackage(MICTS_PKG);
            if (li != null && li.getComponent() != null) {
                return li.getComponent().flattenToShortString();
            }
            return MICTS_PKG + "/.ui.activity.MainActivity";
        } catch (Throwable ignored) {
            return null;
        }
    }

static java.util.List<com.poc.gctune.ui.AssistantOptionItem> buildAssistantOptions(Context ctx) {
        java.util.List<com.poc.gctune.ui.AssistantOptionItem> out = new java.util.ArrayList<>();
        out.add(new com.poc.gctune.ui.AssistantOptionItem("Встроенный", "Сбросить на сток OriginOS", "", "stock"));
        out.add(new com.poc.gctune.ui.AssistantOptionItem("Circle to Search", "com.google.android.googlequicksearchbox",
                "com.google.android.googlequicksearchbox", "cts"));
        out.add(new com.poc.gctune.ui.AssistantOptionItem("Gemini", "com.google.android.googlequicksearchbox",
                "com.google.android.googlequicksearchbox", "gemini"));
        String mictsComp = resolveMictsComponent(ctx);
        if (mictsComp != null) {
            out.add(new com.poc.gctune.ui.AssistantOptionItem("MiCTS", mictsComp, MICTS_PKG, "app:" + mictsComp));
        }
        try {
            android.content.pm.PackageManager pm = ctx.getPackageManager();
            Intent q = new Intent(Intent.ACTION_ASSIST);
            java.util.List<android.content.pm.ResolveInfo> list = pm.queryIntentActivities(q, 0);
            if (list != null) {
                for (android.content.pm.ResolveInfo ri : list) {
                    if (ri.activityInfo == null) continue;
                    String pkg = ri.activityInfo.packageName;
                    String cls = ri.activityInfo.name;
                    if ("com.google.android.googlequicksearchbox".equals(pkg)) continue;
                    if (MICTS_PKG.equals(pkg)) continue;
                    CharSequence appName = pkg;
                    try { appName = pm.getApplicationLabel(ri.activityInfo.applicationInfo); } catch (Throwable ignored) {}
                    out.add(new com.poc.gctune.ui.AssistantOptionItem(appName.toString(), pkg, pkg, pkg + "/" + cls));
                }
            }
        } catch (Throwable ignored) {}
        out.add(new com.poc.gctune.ui.AssistantOptionItem(ctx.getString(R.string.assist_opt_custom_app), ctx.getString(R.string.assist_opt_custom_app_sub), "", "pick_app"));
        out.add(new com.poc.gctune.ui.AssistantOptionItem(ctx.getString(R.string.assist_opt_custom_intent), ctx.getString(R.string.assist_opt_custom_intent_sub), "", "custom_intent"));
        return out;
    }

static void showCustomAppPicker(final android.app.Activity act, final TargetCallback cb) {
        try {
            final android.content.pm.PackageManager pm = act.getPackageManager();
            Intent q = new Intent(Intent.ACTION_MAIN);
            q.addCategory(Intent.CATEGORY_LAUNCHER);
            java.util.List<android.content.pm.ResolveInfo> raw = pm.queryIntentActivities(q, 0);
            final java.util.List<String[]> all = new java.util.ArrayList<>();
            java.util.HashSet<String> seen = new java.util.HashSet<>();
            if (raw != null) {
                for (android.content.pm.ResolveInfo ri : raw) {
                    if (ri.activityInfo == null) continue;
                    String pkg = ri.activityInfo.packageName;
                    String cls = ri.activityInfo.name;
                    String comp = pkg + "/" + cls;
                    if (!seen.add(comp)) continue;
                    String name = pkg;
                    try { name = pm.getApplicationLabel(ri.activityInfo.applicationInfo).toString(); } catch (Throwable ignored) {}
                    all.add(new String[]{name, pkg, comp});
                }
            }
            java.util.Collections.sort(all, new java.util.Comparator<String[]>() {
                @Override public int compare(String[] a, String[] b) {
                    return a[0].compareToIgnoreCase(b[0]);
                }
            });
            final java.util.List<String[]> filtered = new java.util.ArrayList<>(all);
            int pad = (int) (16 * act.getResources().getDisplayMetrics().density);
            LinearLayout root = new LinearLayout(act);
            root.setOrientation(LinearLayout.VERTICAL);
            root.setPadding(pad, pad / 2, pad, 0);
            final EditText search = new EditText(act);
            search.setHint(R.string.assist_search_app_hint);
            search.setSingleLine(true);
            root.addView(search);
            final android.widget.ListView lv = new android.widget.ListView(act);
            final android.widget.ArrayAdapter<String> adapter = new android.widget.ArrayAdapter<>(
                    act, android.R.layout.simple_list_item_1);
            lv.setAdapter(adapter);
            int listH = (int) (340 * act.getResources().getDisplayMetrics().density);
            root.addView(lv, new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, listH));
            final Runnable refill = new Runnable() {
                @Override public void run() {
                    String qStr = search.getText().toString().trim().toLowerCase(java.util.Locale.ROOT);
                    filtered.clear();
                    adapter.clear();
                    for (String[] item : all) {
                        if (qStr.isEmpty()
                                || item[0].toLowerCase(java.util.Locale.ROOT).contains(qStr)
                                || item[1].toLowerCase(java.util.Locale.ROOT).contains(qStr)) {
                            filtered.add(item);
                            adapter.add(item[0] + "\n" + item[1]);
                        }
                    }
                    adapter.notifyDataSetChanged();
                }
            };
            refill.run();
            search.addTextChangedListener(new android.text.TextWatcher() {
                @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
                @Override public void onTextChanged(CharSequence s, int start, int before, int count) { refill.run(); }
                @Override public void afterTextChanged(android.text.Editable s) {}
            });
            final android.app.AlertDialog dlg = new android.app.AlertDialog.Builder(act)
                    .setTitle(R.string.assist_pick_app_title)
                    .setView(root)
                    .setNegativeButton(android.R.string.cancel, null)
                    .create();
            lv.setOnItemClickListener(new android.widget.AdapterView.OnItemClickListener() {
                @Override public void onItemClick(android.widget.AdapterView<?> parent, View view, int pos, long id) {
                    if (pos < 0 || pos >= filtered.size()) return;
                    String[] picked = filtered.get(pos);
                    dlg.dismiss();
                    cb.onPick(picked[1], "app:" + picked[2], picked[0]);
                }
            });
            dlg.show();
        } catch (Throwable t) {
            android.widget.Toast.makeText(act, "Ошибка: " + t.getMessage(), android.widget.Toast.LENGTH_SHORT).show();
        }
    }

static void showCustomIntentDialog(final android.app.Activity act, final SharedPreferences prefs, final TargetCallback cb) {
        int pad = (int) (16 * act.getResources().getDisplayMetrics().density);
        LinearLayout root = new LinearLayout(act);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(pad, pad / 2, pad, 0);
        final EditText nameEt = new EditText(act);
        nameEt.setHint(R.string.assist_intent_name_hint);
        nameEt.setSingleLine(true);
        nameEt.setText(prefs.getString("custom_intent_label", ""));
        root.addView(nameEt);
        final EditText argsEt = new EditText(act);
        argsEt.setHint(R.string.assist_intent_args_hint);
        argsEt.setText(prefs.getString("custom_intent_args", ""));
        argsEt.setMinLines(2);
        root.addView(argsEt);
        new android.app.AlertDialog.Builder(act)
                .setTitle(R.string.assist_intent_title)
                .setView(root)
                .setPositiveButton(R.string.assist_intent_save, new android.content.DialogInterface.OnClickListener() {
                    @Override public void onClick(android.content.DialogInterface d, int which) {
                        String rawArgs = argsEt.getText().toString().trim();
                        if (rawArgs.isEmpty()) {
                            android.widget.Toast.makeText(act, act.getString(R.string.assist_intent_empty), android.widget.Toast.LENGTH_SHORT).show();
                            return;
                        }
                        if (rawArgs.startsWith("am start ")) {
                            rawArgs = rawArgs.substring(9).trim();
                        }
                        String label = nameEt.getText().toString().trim();
                        if (label.isEmpty()) label = act.getString(R.string.assist_intent_default_label);
                        prefs.edit()
                                .putString("custom_intent_label", label)
                                .putString("custom_intent_args", rawArgs)
                                .apply();
                        String pkgHint = rawArgs.contains("/") ? rawArgs : "intent";
                        cb.onPick(pkgHint, "intent:" + rawArgs, label);
                    }
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

static void pickSystemAssistant(final android.app.Activity act, final TargetCallback cb, final Runnable onStock) {
        try {
            android.content.pm.PackageManager pm = act.getPackageManager();
            Intent q = new Intent(Intent.ACTION_ASSIST);
            java.util.List<android.content.pm.ResolveInfo> list = pm.queryIntentActivities(q, 0);
            if (list == null || list.isEmpty()) {
                android.widget.Toast.makeText(act, "Ассистенты не найдены", android.widget.Toast.LENGTH_SHORT).show();
                return;
            }
            final java.util.List<String> labels = new java.util.ArrayList<>();
            final java.util.List<String> pkgs = new java.util.ArrayList<>();
            final java.util.List<String> targets = new java.util.ArrayList<>();
            labels.add("Встроенный (сбросить на сток)");
            pkgs.add("");
            targets.add("stock");
            labels.add("Circle to Search");
            pkgs.add("com.google.android.googlequicksearchbox");
            targets.add("cts");
            labels.add("Gemini");
            pkgs.add("com.google.android.googlequicksearchbox");
            targets.add("gemini");
            for (android.content.pm.ResolveInfo ri : list) {
                if (ri.activityInfo == null) continue;
                String pkg = ri.activityInfo.packageName;
                String cls = ri.activityInfo.name;
                if ("com.google.android.googlequicksearchbox".equals(pkg)) continue;
                CharSequence appName = pkg;
                try { appName = pm.getApplicationLabel(ri.activityInfo.applicationInfo); } catch (Throwable ignored) {}
                labels.add(appName + " — " + pkg);
                pkgs.add(pkg);
                targets.add(pkg + "/" + cls);
            }
            new android.app.AlertDialog.Builder(act)
                    .setTitle("Ассистент на полоске")
                    .setItems(labels.toArray(new String[0]), new android.content.DialogInterface.OnClickListener() {
                        @Override
                        public void onClick(android.content.DialogInterface d, int which) {
                            String tgt = targets.get(which);
                            if ("stock".equals(tgt)) {
                                onStock.run();
                            } else {
                                cb.onPick(pkgs.get(which), tgt, labels.get(which));
                            }
                        }
                    })
                    .setNegativeButton("Отмена", null)
                    .show();
        } catch (Throwable t) {
            android.widget.Toast.makeText(act, "Ошибка: " + t.getMessage(), android.widget.Toast.LENGTH_SHORT).show();
        }
    }

}
