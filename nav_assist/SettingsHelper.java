import android.content.AttributionSource;
import android.os.Binder;
import android.os.Bundle;
import android.os.IBinder;
import android.os.Process;
import java.lang.reflect.Method;

/**
 * Direct SettingsProvider CLI for uid 1000.
 * Android 17 / OriginOS 7 throws NPE in AppOpsService.checkPackage when
 * `settings` or `content` passes callingPackage=null. Passing AttributionSource
 * with packageName="android" passes the uid 1000 check for global/secure/system.
 */
public class SettingsHelper {
    public static void main(String[] args) {
        if (args.length < 3) {
            System.err.println("usage: SettingsHelper <put|get|delete> <global|secure|system> <key> [value]");
            System.exit(2);
        }
        String op = args[0];
        String ns = args[1];
        String key = args[2];
        if (!"global".equals(ns) && !"secure".equals(ns) && !"system".equals(ns)) {
            System.err.println("ERR: invalid namespace: " + ns);
            System.exit(2);
        }
        if (!"put".equals(op) && !"get".equals(op) && !"delete".equals(op)) {
            System.err.println("ERR: invalid op: " + op);
            System.exit(2);
        }
        if ("put".equals(op) && args.length < 4) {
            System.err.println("ERR: missing value for put");
            System.exit(2);
        }
        String value = args.length >= 4 ? args[3] : "";

        Object am = null;
        IBinder token = new Binder();
        try {
            int uid = Process.myUid();
            String pkg = uid == 2000 ? "com.android.shell" : "android";

            Class<?> amClass = Class.forName("android.app.ActivityManager");
            am = amClass.getMethod("getService").invoke(null);
            Method getCp = am.getClass().getMethod(
                    "getContentProviderExternal",
                    String.class, int.class, IBinder.class, String.class);
            Object holder = getCp.invoke(am, "settings", 0, token, "*gctune*");
            if (holder == null) {
                throw new IllegalStateException("settings provider holder is null");
            }
            Object provider = holder.getClass().getField("provider").get(holder);
            if (provider == null) {
                throw new IllegalStateException("settings provider binder is null");
            }

            Method callMethod = null;
            for (Method m : provider.getClass().getMethods()) {
                if ("call".equals(m.getName()) && m.getParameterTypes().length == 5) {
                    callMethod = m;
                    break;
                }
            }
            if (callMethod == null) {
                throw new NoSuchMethodException("IContentProvider.call(5) not found");
            }

            AttributionSource attr = new AttributionSource.Builder(uid)
                    .setPackageName(pkg)
                    .build();

            if ("put".equals(op)) {
                Bundle extras = new Bundle();
                extras.putString("value", value);
                callMethod.invoke(provider, attr, "settings", "PUT_" + ns, key, extras);
                System.out.println("OK");
            } else if ("get".equals(op)) {
                Object res = callMethod.invoke(provider, attr, "settings", "GET_" + ns, key, null);
                String out = (res instanceof Bundle) ? ((Bundle) res).getString("value") : null;
                System.out.println(out == null ? "null" : out);
            } else {
                callMethod.invoke(provider, attr, "settings", "DELETE_" + ns, key, null);
                System.out.println("OK");
            }
        } catch (Throwable t) {
            Throwable c = t;
            while (c.getCause() != null && c.getCause() != c) {
                c = c.getCause();
            }
            System.err.println("ERR: " + c.getClass().getSimpleName() + ": " + c.getMessage());
            StackTraceElement[] st = c.getStackTrace();
            if (st != null && st.length > 0) {
                System.err.println("AT: " + st[0]);
            }
            System.exit(1);
        } finally {
            if (am != null) {
                try {
                    Method rm = am.getClass().getMethod("removeContentProviderExternal", String.class, IBinder.class);
                    rm.invoke(am, "settings", token);
                } catch (Throwable ignored) {}
            }
        }
    }
}
