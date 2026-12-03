package tv.relay.transit;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.role.RoleManager;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.os.Build;
import android.provider.Settings;
import android.widget.Toast;
import java.util.ArrayList;
import java.util.List;

public final class TvHome {
    private static Intent home() {
        return new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME);
    }

    private static boolean selected(Activity activity) {
        ResolveInfo result = activity.getPackageManager().resolveActivity(home(), PackageManager.MATCH_DEFAULT_ONLY);
        return result != null && result.activityInfo != null &&
                activity.getPackageName().equals(result.activityInfo.packageName);
    }

    static void open(Activity activity) {
        boolean current = selected(activity);
        String[] choices = {current ? "שינוי מסך הבית" : "הגדרת Relay TV כמסך הבית",
                "אפליקציות בטלוויזיה", "הגדרות המכשיר"};
        new AlertDialog.Builder(activity)
                .setTitle(current ? "מסך הבית · Relay TV פעיל" : "מסך הבית")
                .setItems(choices, (dialog, index) -> {
                    if (index == 0) select(activity, current);
                    else if (index == 1) apps(activity);
                    else launch(activity, new Intent(Settings.ACTION_SETTINGS));
                }).setNegativeButton("חזרה", null).show();
    }

    private static void select(Activity activity, boolean current) {
        if (!current && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            RoleManager roles = activity.getSystemService(RoleManager.class);
            if (roles != null && roles.isRoleAvailable(RoleManager.ROLE_HOME)) {
                try {
                    activity.startActivityForResult(roles.createRequestRoleIntent(RoleManager.ROLE_HOME), 1701);
                    return;
                } catch (ActivityNotFoundException | SecurityException ignored) { }
            }
        }
        if (openSelector(activity, Settings.ACTION_HOME_SETTINGS)) return;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N &&
                openSelector(activity, Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS)) return;
        new AlertDialog.Builder(activity).setTitle("בחירת מסך בית")
                .setMessage("במכשיר הזה אפשר לבדוק בהגדרות המערכת אם קיימת בחירת אפליקציית בית. בחלק מהטלוויזיות היצרן מגביל את האפשרות.")
                .setPositiveButton("הגדרות המכשיר", (d, w) -> launch(activity, new Intent(Settings.ACTION_SETTINGS)))
                .setNegativeButton("חזרה", null).show();
    }

    private static boolean openSelector(Activity activity, String action) {
        Intent intent = new Intent(action);
        ResolveInfo target = activity.getPackageManager().resolveActivity(intent, PackageManager.MATCH_DEFAULT_ONLY);
        if (target == null || target.activityInfo == null || target.activityInfo.name.endsWith(".EmptyStubActivity")) return false;
        return launch(activity, intent);
    }

    private static boolean launch(Activity activity, Intent intent) {
        try { activity.startActivity(intent); return true; }
        catch (ActivityNotFoundException | SecurityException e) { return false; }
    }

    private static void apps(Activity activity) {
        PackageManager manager = activity.getPackageManager();
        Intent query = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LEANBACK_LAUNCHER);
        List<ResolveInfo> entries = new ArrayList<>(manager.queryIntentActivities(query, 0));
        java.util.Iterator<ResolveInfo> it = entries.iterator();
        while (it.hasNext()) if (activity.getPackageName().equals(it.next().activityInfo.packageName)) it.remove();
        java.util.Collections.sort(entries, new ResolveInfo.DisplayNameComparator(manager));
        CharSequence[] labels = new CharSequence[entries.size()];
        for (int i = 0; i < entries.size(); i++) labels[i] = entries.get(i).loadLabel(manager);
        AlertDialog.Builder dialog = new AlertDialog.Builder(activity).setTitle("אפליקציות בטלוויזיה");
        if (entries.isEmpty()) dialog.setMessage("לא נמצאו אפליקציות טלוויזיה נוספות.");
        else dialog.setItems(labels, (d, i) -> {
            ResolveInfo target = entries.get(i);
            Intent intent = new Intent(query).setClassName(target.activityInfo.packageName, target.activityInfo.name)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED);
            if (!launch(activity, intent)) Toast.makeText(activity, "לא ניתן לפתוח את האפליקציה", Toast.LENGTH_SHORT).show();
        });
        dialog.setNegativeButton("חזרה", null).show();
    }
}
