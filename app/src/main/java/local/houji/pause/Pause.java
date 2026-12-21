package local.houji.pause;

import android.app.*;
import android.content.*;
import android.net.Uri;
import android.os.*;
import android.view.*;
import android.widget.*;
import de.robv.android.xposed.*;
import de.robv.android.xposed.callbacks.XC_LoadPackage;
import java.util.*;

public class Pause implements IXposedHookLoadPackage {
  static final String UI = "com.android.systemui";
  static final String[] GET = {"canShowOnKeyguard", "canFloat", "canSound", "canVibrate"};
  static final String[] SET = {"setShowOnKeyguard", "setFloat", "setSound", "setVibrate"};
  static final String[] KEY = {"canShowOnKeyguard", "canShowFloat", "canSound", "canVibrate"};
  static final String PKG = "local.houji.pause", CHAN = "houji_pause_active";
  static SharedPreferences cfg;
  static volatile int[] presets = {15, 30, 60, 120};
  static boolean indicator;
  static final String LOCK_PREF = "allowLockscreen";
  static volatile boolean allowLockscreen;
  static PopupWindow activePanel;

  // Keep a reference to the process-wide monitor, never a past authentication result.
  static volatile Object keyguardMonitor;

  static void observeKeyguard(ClassLoader loader) {
    try {
      Class<?> type = XposedHelpers.findClass("com.android.keyguard.KeyguardUpdateMonitor", loader);
      XposedBridge.hookAllConstructors(
          type,
          new XC_MethodHook() {
            @Override
            protected void afterHookedMethod(MethodHookParam param) {
              if (!param.hasThrowable()) keyguardMonitor = param.thisObject;
            }
          });
    } catch (Throwable t) {
      log(t);
    }
  }

  static boolean faceVerified() {
    Object monitor = keyguardMonitor;
    if (monitor == null) return false;
    try {
      Object face = XposedHelpers.getObjectField(monitor, "mFaceAuthInteractor");
      Object state = XposedHelpers.getObjectField(face, "isAuthenticated");
      return Boolean.TRUE.equals(XposedHelpers.callMethod(state, "getValue"))
          && Boolean.TRUE.equals(
              XposedHelpers.callMethod(monitor, "getUserUnlockedWithBiometric", 0));
    } catch (Throwable ignored) {
      // Unknown ROMs keep the existing explicit opt-in behavior.
      return false;
    }
  }

  static MenuAccess access(Context c) {
    try {
      KeyguardManager kg = c.getSystemService(KeyguardManager.class);
      PowerManager power = c.getSystemService(PowerManager.class);
      boolean interactive = power.isInteractive();
      boolean showing = kg.isKeyguardLocked();
      boolean deviceLocked = kg.isDeviceLocked();
      boolean face = interactive && showing && !deviceLocked && !allowLockscreen && faceVerified();
      return MenuAccess.resolve(interactive, showing, deviceLocked, face, allowLockscreen);
    } catch (Throwable t) {
      log(t);
      return MenuAccess.CLOSED;
    }
  }

  static void dismissMenus() {
    try {
      if (activeButton != null) activeButton.dismiss();
      if (activePanel != null) activePanel.dismiss();
    } catch (Throwable t) {
      log(t);
    }
  }

  static void updateIndicator() {
    try {
      boolean on = !db.getAll().isEmpty() && cfg.getBoolean("show", true);
      NotificationManager nm = ctx.getSystemService(NotificationManager.class);
      if (!on) {
        nm.cancel(CHAN, 7415);
        indicator = false;
        return;
      }
      if (indicator) return;
      NotificationChannel ch =
          new NotificationChannel(CHAN, "通知小憩", NotificationManager.IMPORTANCE_LOW);
      ch.setSound(null, null);
      ch.enableVibration(false);
      ch.setShowBadge(false);
      nm.createNotificationChannel(ch);
      Intent open =
          new Intent()
              .setClassName(PKG, PKG + ".SettingsActivity")
              .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
      PendingIntent pi =
          PendingIntent.getActivity(
              ctx, 7415, open, PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
      Notification note =
          new Notification.Builder(ctx, CHAN)
              .setSmallIcon(android.R.drawable.ic_lock_silent_mode)
              .setContentTitle("有应用正在静音")
              .setContentText("点按管理或恢复提醒")
              .setContentIntent(pi)
              .setShowWhen(false)
              .setOnlyAlertOnce(true)
              .setOngoing(true)
              .setLocalOnly(true)
              .build();
      nm.notify(CHAN, 7415, note);
      indicator = true;
    } catch (Throwable t) {
      log(t);
    }
  }

  static void setupControl() {
    cfg = ctx.getSharedPreferences("houji_pause_config", 0);
    allowLockscreen = cfg.getBoolean(LOCK_PREF, false);
    IntentFilter transitions = new IntentFilter(Intent.ACTION_SCREEN_OFF);
    transitions.addAction(Intent.ACTION_USER_PRESENT);
    ctx.registerReceiver(
        new BroadcastReceiver() {
          @Override
          public void onReceive(Context c, Intent intent) {
            dismissMenus();
          }
        },
        transitions,
        null,
        main,
        Context.RECEIVER_NOT_EXPORTED);
    int[] a = presets.clone();
    for (int i = 0; i < 4; i++) a[i] = cfg.getInt("m" + i, a[i]);
    presets = a;
    ctx.registerReceiver(
        new BroadcastReceiver() {
          public void onReceive(Context c, Intent in) {
            try {
              if (!PKG.equals(getSentFromPackage())
                  && getSentFromUid() != ctx.getPackageManager().getPackageUid(PKG, 0)) return;
              ResultReceiver reply = in.getParcelableExtra("reply", ResultReceiver.class);
              if (reply == null) return;
              String op = in.getStringExtra("op");
              boolean ok = true;
              String error = null;
              if ("pause".equals(op)) {
                String target = in.getStringExtra("target");
                int minutes = in.getIntExtra("minutes", 0);
                error = startPause(target, minutes, true);
                ok = error == null;
              } else if ("save".equals(op)) {
                int[] v = in.getIntArrayExtra("times");
                if (v == null || v.length != 4) return;
                SharedPreferences.Editor ed = cfg.edit();
                for (int i = 0; i < 4; i++) {
                  if (v[i] < 1 || v[i] > 1440) return;
                  ed.putInt("m" + i, v[i]);
                }
                boolean next = in.getBooleanExtra(LOCK_PREF, allowLockscreen);
                ok =
                    ed.putBoolean("show", in.getBooleanExtra("show", true))
                        .putBoolean(LOCK_PREF, next)
                        .commit();
                if (ok) {
                  presets = v.clone();
                  allowLockscreen = next;
                  main.post(Pause::dismissMenus);
                }
              } else if ("restore".equals(op)) {
                String target = in.getStringExtra("target");
                for (String p : db.getAll().keySet())
                  if ("*".equals(target) || p.equals(target)) ok &= restore(p);
              }
              Bundle out = new Bundle();
              out.putBoolean("canAdd", true);
              out.putBoolean("facePause", true);
              out.putBoolean(LOCK_PREF, allowLockscreen);
              out.putString("error", error);
              out.putIntArray("times", presets);
              out.putBoolean("show", cfg.getBoolean("show", true));
              Bundle active = new Bundle(), names = new Bundle();
              for (String p : db.getAll().keySet()) {
                active.putLong(p, db.getLong(p, 0) >>> 4);
                names.putString(p, label(p));
              }
              out.putBundle("active", active);
              out.putBundle("names", names);
              updateIndicator();
              reply.send(ok ? 1 : 0, out);
            } catch (Throwable t) {
              log(t);
            }
          }
        },
        new IntentFilter(PKG + ".SYNC"),
        PKG + ".CONTROL",
        worker,
        Context.RECEIVER_EXPORTED);
  }

  static Context ctx;
  static SharedPreferences db;
  static Handler worker, main;
  static final Runnable timer =
      new Runnable() {
        public void run() {
          try {
            worker.removeCallbacks(this);
            long delay = 60000;
            for (String p : db.getAll().keySet()) {
              long left = (db.getLong(p, 0) >>> 4) - System.currentTimeMillis();
              if (left <= 0) restore(p);
              else delay = Math.min(delay, left);
            }
            updateIndicator();
            if (!db.getAll().isEmpty()) worker.postDelayed(this, delay);
          } catch (Throwable t) {
            log(t);
            worker.postDelayed(this, 60000);
          }
        }
      };

  static void log(Throwable t) {
    XposedBridge.log("Pause: " + t);
  }

  static synchronized void init(Context c) {
    if (db != null) return;
    ctx = c.getApplicationContext();
    main = new Handler(Looper.getMainLooper());
    HandlerThread ht = new HandlerThread("NotifPause");
    ht.start();
    worker = new Handler(ht.getLooper());
    db = ctx.getSharedPreferences("houji_local_pause_v1", 0);
    worker.postDelayed(timer, 4000);
    try {
      setupControl();
    } catch (Throwable t) {
      log(t);
    }
  }

  static void say(String text) {
    main.post(
        () -> {
          try {
            Toast.makeText(ctx, text, Toast.LENGTH_SHORT).show();
          } catch (Throwable t) {
            log(t);
          }
        });
  }

  static boolean option(String p, int i, Boolean set) {
    Bundle b = new Bundle();
    b.putString("package", p);
    Uri u = Uri.parse("content://statusbar.notification");
    if (set != null) {
      b.putBoolean(KEY[i], set);
      ctx.getContentResolver().call(u, SET[i], null, b);
      b.remove(KEY[i]);
    }
    Bundle r = ctx.getContentResolver().call(u, GET[i], null, b);
    if (r == null || !r.containsKey(KEY[i])) throw new IllegalStateException(GET[i]);
    return r.getBoolean(KEY[i]);
  }

  // The upper bits store the expiry in epoch milliseconds. The four low bits
  // record which settings were enabled before the first pause.
  static boolean restore(String p) {
    long state = db.getLong(p, 0);
    boolean ok = true;
    for (int i = 0; i < 4; i++)
      if ((state & (1 << i)) != 0) {
        try {
          if (!option(p, i, true)) ok = false;
        } catch (Throwable t) {
          log(t);
          ok = false;
        }
      }
    if (ok) return db.edit().remove(p).commit();
    db.edit().putLong(p, state & 15).commit();
    return false;
  }

  // Both entry points run on the same worker. Only reply after the timer and
  // the four notification switches agree, so the app can refresh immediately.
  static String startPause(String p, int minutes, boolean fromPicker) {
    boolean wrote = false;
    try {
      if (minutes < 1 || minutes > 1440) return "请输入 1–1440 分钟";
      if (!AppPolicy.allowed(p, AppPolicy.dialer(ctx))) return "此应用不可暂停";
      if (fromPicker) {
        Intent launcher =
            new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER).setPackage(p);
        if (ctx.getPackageManager().queryIntentActivities(launcher, 0).isEmpty())
          return "未找到该应用，请刷新后重试";
      }
      long previous = db.getLong(p, 0);
      int mask = (int) (previous & 15);
      int enabled = 0;
      for (int i = 0; i < 4; i++) if (option(p, i, null)) enabled |= 1 << i;
      mask |= enabled;
      if (mask == 0) return "该应用的提醒已关闭";
      long expiry = System.currentTimeMillis() + minutes * 60000L;
      if (!db.edit().putLong(p, (expiry << 4) | mask).commit()) {
        if (previous == 0) db.edit().remove(p).apply();
        else db.edit().putLong(p, previous).apply();
        return "无法保存计时";
      }
      wrote = true;
      for (int i = 0; i < 4; i++)
        if ((enabled & (1 << i)) != 0 && option(p, i, false))
          throw new IllegalStateException(SET[i]);
      return null;
    } catch (Throwable t) {
      log(t);
      if (wrote && !restore(p)) return "暂停失败，稍后将重试恢复";
      return "未能暂停，请检查通知设置";
    } finally {
      worker.post(timer);
    }
  }

  static void change(String p, String label, int minutes, MenuAccess opened) {
    worker.post(
        () -> {
          try {
            if (!opened.permits(access(ctx), minutes)) return;
            if (minutes == 0) {
              say(restore(p) ? label + " 已恢复" : "恢复失败，将重试");
              worker.post(timer);
            } else {
              String error = startPause(p, minutes, false);
              say(error == null ? label + " 已静音 " + minutes + " 分钟" : error);
            }
          } catch (Throwable t) {
            log(t);
          }
        });
  }

  static String label(String p) {
    try {
      return ctx.getPackageManager()
          .getApplicationLabel(ctx.getPackageManager().getApplicationInfo(p, 0))
          .toString();
    } catch (Throwable t) {
      return p;
    }
  }

  static boolean show(Object row, View v) {
    try {
      init(v.getContext());
      MenuAccess opened = access(ctx);
      if (opened == MenuAccess.CLOSED) {
        say("请先解锁");
        return true;
      }
      Object sbn = XposedHelpers.getObjectField(row, "mSbn");
      String p = (String) XposedHelpers.callMethod(sbn, "getPackageName");
      int user = (Integer) XposedHelpers.callMethod(sbn, "getUserId");
      String name = opened.showsTasks() ? label(p) : "当前应用";
      boolean allowed = user == 0 && AppPolicy.allowed(p, AppPolicy.dialer(ctx));
      panel(v, p, name, allowed, opened);
      return true;
    } catch (Throwable t) {
      log(t);
      return false;
    }
  }

  static android.graphics.drawable.GradientDrawable round(int color, float radius) {
    android.graphics.drawable.GradientDrawable g = new android.graphics.drawable.GradientDrawable();
    g.setCornerRadius(radius);
    g.setColor(color);
    return g;
  }

  static TextView chip(Context c, String text, boolean dark, float d) {
    TextView b = new TextView(c);
    b.setText(text);
    b.setTextSize(15);
    b.setGravity(Gravity.CENTER);
    b.setTextColor(dark ? 0xffc3d9ff : 0xff184ead);
    android.graphics.drawable.StateListDrawable states =
        new android.graphics.drawable.StateListDrawable();
    states.addState(
        new int[] {android.R.attr.state_pressed}, round(dark ? 0xff40587d : 0xffc5dbff, 19 * d));
    states.addState(new int[] {}, round(dark ? 0xff303d53 : 0xffe9f1ff, 19 * d));
    b.setBackground(states);
    b.setSingleLine(true);
    b.setEllipsize(android.text.TextUtils.TruncateAt.END);
    return b;
  }

  static void panel(View v, String p, String name, boolean allowed, MenuAccess opened) {
    if (activePanel != null) activePanel.dismiss();
    Context c = v.getContext();
    float d = c.getResources().getDisplayMetrics().density;
    boolean dark = (c.getResources().getConfiguration().uiMode & 48) == 32;
    int gap = Math.round(8 * d), pad = Math.round(14 * d), unit = Math.round(44 * d);
    int sw = v.getRootView().getWidth(), sh = v.getRootView().getHeight();
    int w = Math.min(Math.round(240 * d), sw - 2 * pad);
    LinearLayout body = new LinearLayout(c);
    body.setOrientation(1);
    body.setPadding(pad, pad, pad, pad);
    LinearLayout title = new LinearLayout(c);
    title.setGravity(Gravity.CENTER_VERTICAL);
    if (opened.showsTasks())
      try {
        ImageView icon = new ImageView(c);
        icon.setImageDrawable(c.getPackageManager().getApplicationIcon(p));
        title.addView(icon, 3 * gap, 3 * gap);
      } catch (Throwable ignored) {
      }
    TextView t = new TextView(c);
    t.setSingleLine(true);
    t.setEllipsize(android.text.TextUtils.TruncateAt.END);
    t.setTextSize(15);
    t.setTextColor(dark ? 0xfffafaff : 0xff182132);
    t.setPadding(gap, 0, 0, 0);
    t.setText(allowed ? name + " · 暂停提醒" : "此通知不可暂停");
    title.addView(t, -1, -2);
    body.addView(title, -1, 4 * gap);
    ScrollView scroll = new ScrollView(c);
    scroll.addView(body);
    PopupWindow pop = new PopupWindow(scroll, w, -2, true);
    pop.setBackgroundDrawable(round(dark ? 0xff20232b : 0xfffcfcff, 25 * d));
    pop.setOutsideTouchable(true);
    pop.setInputMethodMode(PopupWindow.INPUT_METHOD_NOT_NEEDED);
    try {
      XposedHelpers.callMethod(pop, "setElevation", 10 * d);
    } catch (Throwable ignored) {
    }
    int[] vals = presets;
    if (allowed)
      for (int[] pair : new int[][] {{vals[0], vals[1]}, {vals[2], vals[3]}}) {
        LinearLayout line = new LinearLayout(c);
        for (int min : pair) {
          TextView b = chip(c, min % 60 != 0 ? min + " 分钟" : min / 60 + " 小时", dark, d);
          LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, unit, 1);
          if (line.getChildCount() > 0) lp.leftMargin = gap;
          line.addView(b, lp);
          b.setOnClickListener(
              z -> {
                pop.dismiss();
                change(p, name, min, opened);
              });
        }
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, unit);
        lp.topMargin = gap;
        body.addView(line, lp);
      }
    if (opened.showsTasks())
      for (String active : db.getAll().keySet()) {
        String n = label(active);
        String end =
            android.text.format.DateFormat.format("HH:mm", db.getLong(active, 0) >>> 4).toString();
        TextView b = chip(c, "恢复 " + n + " · " + end + " 到期", dark, d);
        b.setTextSize(13);
        b.setPadding(gap, 0, gap, 0);
        b.setOnClickListener(
            z -> {
              pop.dismiss();
              change(active, n, 0, opened);
            });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, unit);
        lp.topMargin = gap;
        body.addView(b, lp);
      }
    int[] loc = new int[2];
    v.getLocationOnScreen(loc);
    int height = v.getHeight();
    try {
      height = (Integer) XposedHelpers.callMethod(v, "getActualHeight");
    } catch (Throwable ignored) {
    }
    int top = loc[1], bottom = top + height;
    int above = top - gap - 5 * gap, below = sh - bottom - gap - 5 * gap;
    body.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), 0);
    int h = Math.min(body.getMeasuredHeight(), Math.max(unit * 2, Math.max(above, below)));
    pop.setHeight(h);
    int y = below >= h || below >= above ? bottom + gap : top - gap - h;
    if (access(c) != opened) return;
    pop.setOnDismissListener(
        () -> {
          if (activePanel == pop) activePanel = null;
        });
    pop.showAtLocation(
        v,
        Gravity.TOP | Gravity.LEFT,
        sw - pad - w,
        Math.max(5 * gap, Math.min(y, sh - h - 5 * gap)));
    activePanel = pop;
  }

  static PopupWindow activeButton;

  // Intercept only a short left swipe. Leave normal dismiss gestures to SystemUI.
  static void swipe(XC_MethodHook.MethodHookParam a) {
    try {
      MotionEvent e = (MotionEvent) a.args[0];
      View v = (View) a.args[1];
      if (e.getActionMasked() != MotionEvent.ACTION_UP || v == null || v.getWindowToken() == null)
        return;
      if (!v.getClass().getName().contains("NotificationRow")) return;
      Object helper = a.thisObject;
      float d = v.getResources().getDisplayMetrics().density;
      float dx = -(Float) XposedHelpers.callMethod(helper, "getTranslation", v);
      if (dx < 22 * d || dx > v.getWidth() * .36f || ((Float) a.args[2]) > 400 * d) return;
      MenuAccess opened = access(v.getContext());
      if (opened == MenuAccess.CLOSED) return;
      Object entry = XposedHelpers.callMethod(v, "getEntry");
      if (entry == null || XposedHelpers.getObjectField(entry, "mSbn") == null) return;
      int h = (Integer) XposedHelpers.callMethod(v, "getActualHeight");
      int[] pos = new int[2];
      v.getLocationOnScreen(pos);
      int w = Math.round(65 * d), bh = Math.min(h, Math.round(54 * d));
      int x = pos[0] - Math.round(v.getTranslationX()) + v.getWidth() - w;
      int y = pos[1] + (h - bh) / 2;
      if (activeButton != null) activeButton.dismiss();
      TextView b = new TextView(v.getContext());
      b.setText("暂停");
      b.setTextSize(15);
      b.setTextColor(0xffffffff);
      b.setGravity(Gravity.CENTER);
      b.setContentDescription("选择暂停提醒时长");
      android.graphics.drawable.GradientDrawable bg =
          new android.graphics.drawable.GradientDrawable();
      bg.setColor(0xff246be1);
      bg.setCornerRadius(26 * d);
      b.setBackground(bg);
      PopupWindow pop = new PopupWindow(b, w, bh, true);
      pop.setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(0));
      pop.setOutsideTouchable(true);
      pop.setInputMethodMode(PopupWindow.INPUT_METHOD_NOT_NEEDED);
      pop.setAnimationStyle(0);
      pop.setOnDismissListener(
          () -> {
            if (activeButton == pop) activeButton = null;
            try {
              if (v.getWindowToken() != null) XposedHelpers.callMethod(helper, "snapClosed", v, 0f);
            } catch (Throwable t) {
              log(t);
            }
          });
      b.setOnClickListener(
          button -> {
            pop.dismiss();
            v.post(
                () -> {
                  try {
                    if (v.getWindowToken() != null
                        && access(v.getContext()) == opened
                        && XposedHelpers.callMethod(v, "getEntry") == entry) show(entry, v);
                  } catch (Throwable t) {
                    log(t);
                  }
                });
          });
      pop.showAtLocation(v, Gravity.TOP | Gravity.LEFT, x, y);
      activeButton = pop;
      try {
        XposedHelpers.callMethod(helper, "snapChild", v, -74f * d, 0f);
        a.setResult(null);
      } catch (Throwable t) {
        pop.dismiss();
        log(t);
      }
      b.postDelayed(
          () -> {
            try {
              if (pop.isShowing()) pop.dismiss();
            } catch (Throwable t) {
              log(t);
            }
          },
          10000);
    } catch (Throwable t) {
      log(t);
    }
  }

  public void handleLoadPackage(XC_LoadPackage.LoadPackageParam lp) {
    if (!UI.equals(lp.packageName) || !UI.equals(lp.processName)) return;
    try {
      observeKeyguard(lp.classLoader);
      Class<?> app = Instrumentation.class;
      XposedBridge.hookAllMethods(
          app,
          "callApplicationOnCreate",
          new XC_MethodHook() {
            protected void afterHookedMethod(MethodHookParam a) {
              try {
                init((Context) a.args[0]);
              } catch (Throwable t) {
                log(t);
              }
            }
          });
      Class<?> row =
          XposedHelpers.findClass(
              UI + ".statusbar.notification.row.MiuiNotificationMenuRow", lp.classLoader);
      XposedBridge.hookAllMethods(
          row,
          "createMenuViews",
          new XC_MethodHook() {
            protected void afterHookedMethod(MethodHookParam a) {
              try {
                Object obj = a.thisObject;
                ViewGroup group = (ViewGroup) XposedHelpers.getObjectField(obj, "mMenuContainer");
                if (group == null) return;
                View.OnLongClickListener press = v -> show(obj, v);
                for (int i = 0; i < group.getChildCount(); i++)
                  group.getChildAt(i).setOnLongClickListener(press);
                for (Object item : (List<?>) XposedHelpers.getObjectField(obj, "mMenuItems")) {
                  try {
                    View icon = (View) XposedHelpers.getObjectField(item, "mIcon");
                    if (icon != null) icon.setOnLongClickListener(press);
                  } catch (Throwable ignored) {
                  }
                }
              } catch (Throwable t) {
                log(t);
              }
            }
          });
      Class<?> swipeClass =
          XposedHelpers.findClass(
              UI + ".statusbar.notification.stack.MiuiNotificationSwipeHelper", lp.classLoader);
      XposedBridge.hookAllMethods(
          swipeClass,
          "handleMenuRowSwipe",
          new XC_MethodHook() {
            protected void beforeHookedMethod(MethodHookParam a) {
              swipe(a);
            }
          });
    } catch (Throwable t) {
      log(t);
    }
  }
}
