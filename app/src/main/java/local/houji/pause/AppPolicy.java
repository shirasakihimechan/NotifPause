package local.houji.pause;

import android.content.Context;
import android.telecom.TelecomManager;

/** Shared by the picker and SystemUI. Always check again before writing settings. */
final class AppPolicy {
  private AppPolicy() {}

  static String dialer(Context ctx) {
    TelecomManager tm = ctx.getSystemService(TelecomManager.class);
    return tm == null ? null : tm.getDefaultDialerPackage();
  }

  static boolean allowed(String p, String dialer) {
    if (p == null || p.isEmpty() || p.equals(dialer)) return false;
    switch (p) {
      case "android":
      case "com.android.systemui":
      case "com.android.phone":
      case "com.android.server.telecom":
      case "com.android.incallui":
      case "com.android.dialer":
      case "com.google.android.dialer":
      case "local.houji.pause":
        return false;
      default:
        return true;
    }
  }
}
