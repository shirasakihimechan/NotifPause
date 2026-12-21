package local.houji.pause;

import android.app.*;
import android.content.*;
import android.graphics.drawable.GradientDrawable;
import android.os.*;
import android.view.*;
import android.widget.*;
import java.util.*;

public class SettingsActivity extends Activity {
  final Handler handler = new Handler(Looper.getMainLooper());
  final EditText[] inputs = new EditText[4];
  final int blue = 0xff4155db, ink = 0xff172039, muted = 0xff626e86, pale = 0xffedf0ff;
  Switch hint, lockscreen;
  LinearLayout list;
  TextView status, save, addApp;
  int[] savedTimes;
  Set<String> activePackages = Collections.emptySet();
  final Runnable refreshExpired = () -> sync("read", null);
  boolean loaded;
  int seq;

  int dp(int x) {
    return Math.round(x * getResources().getDisplayMetrics().density);
  }

  GradientDrawable bg(int color, int r) {
    GradientDrawable g = new GradientDrawable();
    g.setColor(color);
    g.setCornerRadius(dp(r));
    return g;
  }

  LinearLayout box(boolean horizontal) {
    LinearLayout l = new LinearLayout(this);
    l.setOrientation(horizontal ? 0 : 1);
    if (horizontal) l.setGravity(Gravity.CENTER_VERTICAL);
    return l;
  }

  void add(LinearLayout p, View v, int width, int height, int gap, float weight) {
    LinearLayout.LayoutParams lp =
        new LinearLayout.LayoutParams(
            width < 0 ? width : dp(width), height < 0 ? height : dp(height), weight);
    if (p.getOrientation() == 0) lp.leftMargin = dp(gap);
    else lp.topMargin = dp(gap);
    p.addView(v, lp);
  }

  TextView text(String s, int size, int color, boolean bold) {
    TextView t = new TextView(this);
    t.setText(s);
    t.setTextSize(size);
    t.setTextColor(color);
    if (bold) t.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
    return t;
  }

  TextView button(String s, boolean primary, View.OnClickListener click) {
    TextView b = text(s, 15, primary ? 0xffffffff : blue, true);
    b.setGravity(Gravity.CENTER);
    b.setBackground(bg(primary ? blue : pale, 18));
    b.setOnClickListener(click);
    return b;
  }

  LinearLayout card(LinearLayout root) {
    LinearLayout l = box(false);
    l.setBackground(bg(0xffffffff, 24));
    l.setPadding(dp(18), dp(18), dp(18), dp(18));
    add(root, l, -1, -2, 16, 0);
    return l;
  }

  void toast(String s) {
    Toast.makeText(this, s, Toast.LENGTH_SHORT).show();
  }

  public void onCreate(Bundle state) {
    super.onCreate(state);
    getWindow().getDecorView().setSystemUiVisibility(0x2010);
    ScrollView scroll = new ScrollView(this);
    scroll.setBackgroundColor(0xfff3f5fc);
    LinearLayout root = box(false);
    root.setPadding(dp(18), dp(22), dp(18), dp(28));
    scroll.addView(root);
    scroll.setOnApplyWindowInsetsListener(
        (v, i) -> {
          android.graphics.Insets bars =
              i.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.ime());
          v.setPadding(bars.left, bars.top, bars.right, bars.bottom);
          return i;
        });
    LinearLayout head = box(true);
    add(root, head, -1, -2, 0, 0);
    ImageView icon = new ImageView(this);
    icon.setImageDrawable(getApplicationInfo().loadIcon(getPackageManager()));
    add(head, icon, 54, 54, 0, 0);
    LinearLayout titles = box(false);
    add(head, titles, 0, -2, 12, 1);
    add(titles, text("通知小憩", 24, ink, true), -1, -2, 0, 0);
    status = text("正在连接系统界面…", 13, muted, false);
    add(titles, status, -1, -2, 2, 0);
    LinearLayout active = card(root);
    LinearLayout h = box(true);
    add(active, h, -1, -2, 0, 0);
    add(h, text("正在静音", 18, ink, true), 0, -2, 0, 1);
    TextView refresh = text("刷新", 14, blue, true);
    refresh.setGravity(Gravity.CENTER);
    refresh.setOnClickListener(v -> sync("read", null));
    add(h, refresh, 46, 40, 0, 0);
    addApp = button("＋ 添加应用", true, v -> new AppPicker(this, activePackages));
    addApp.setEnabled(false);
    addApp.setAlpha(.5f);
    add(h, addApp, 102, 40, 6, 0);
    list = box(false);
    add(active, list, -1, -2, 0, 0);
    LinearLayout config = card(root);
    add(config, text("快捷时长", 18, ink, true), -1, -2, 0, 0);
    add(config, text("按左滑菜单的顺序填写，每项 1–1440 分钟", 13, muted, false), -1, -2, 5, 0);
    for (int i = 0; i < 4; i += 2) {
      LinearLayout row = box(true);
      add(config, row, -1, 50, 10, 0);
      for (int j = i; j < i + 2; j++) {
        LinearLayout cell = box(true);
        cell.setBackground(bg(0xfff4f6fc, 16));
        cell.setPadding(dp(4), 0, dp(14), 0);
        add(row, cell, 0, 50, j == i ? 0 : 10, 1);
        EditText e = new EditText(this);
        inputs[j] = e;
        e.setBackground(null);
        e.setTextColor(ink);
        e.setSelectAllOnFocus(true);
        e.setTextSize(18);
        e.setGravity(Gravity.CENTER);
        e.setSingleLine();
        e.setInputType(2);
        e.setContentDescription("时长 " + (j + 1));
        e.setEnabled(false);
        add(cell, e, 0, 50, 0, 1);
        add(cell, text("分钟", 13, muted, false), -2, -2, 0, 0);
      }
    }
    hint = new Switch(this);
    hint.setText("状态栏静音提示");
    hint.setTextColor(ink);
    hint.setTextSize(16);
    hint.setEnabled(false);
    add(config, hint, -1, 50, 10, 0);
    add(config, text("仅在有应用静音时显示，点按通知即可管理。", 13, muted, false), -1, -2, 0, 0);
    lockscreen = new Switch(this);
    lockscreen.setText("未验证时也允许锁屏暂停");
    lockscreen.setTextColor(ink);
    lockscreen.setTextSize(16);
    lockscreen.setEnabled(false);
    add(config, lockscreen, -1, 50, 10, 0);
    add(
        config,
        text("人脸验证通过后，不用上滑就能暂停。开启此项后，未通过验证的人也能暂停。查看和恢复任务仍需进入系统。", 13, muted, false),
        -1,
        -2,
        0,
        0);
    save = button("保存设置", true, v -> sync("save", null));
    save.setEnabled(false);
    add(config, save, -1, 50, 16, 0);
    add(root, text("轻轻左滑通知，点「暂停」选择时长。停用或卸载模块前，请先恢复全部提醒。", 13, muted, false), -1, -2, 17, 0);
    setContentView(scroll);
    root.setFocusableInTouchMode(true);
    root.requestFocus();
  }

  protected void onResume() {
    super.onResume();
    sync("read", null);
  }

  @Override
  protected void onPause() {
    handler.removeCallbacks(refreshExpired);
    super.onPause();
  }

  void sync(String op, String target) {
    sync(op, target, 0);
  }

  void sync(String op, String target, int minutes) {
    handler.removeCallbacks(refreshExpired);
    Intent intent = new Intent("local.houji.pause.SYNC").setPackage("com.android.systemui");
    intent.putExtra("op", op);
    intent.putExtra("minutes", minutes);
    intent.putExtra("target", target);
    if (op.equals("save")) {
      int[] times = new int[4];
      for (int i = 0; i < 4; i++) {
        try {
          times[i] = Integer.parseInt(inputs[i].getText().toString());
        } catch (Exception ignored) {
        }
        if (times[i] < 1 || times[i] > 1440) {
          inputs[i].setError("请输入 1–1440");
          inputs[i].requestFocus();
          return;
        }
      }
      intent.putExtra("times", times);
      intent.putExtra("show", hint.isChecked());
      if (lockscreen.isEnabled()) intent.putExtra("allowLockscreen", lockscreen.isChecked());
    }
    final int token = ++seq;
    ResultReceiver receiver =
        new ResultReceiver(handler) {
          protected void onReceiveResult(int code, Bundle b) {
            if (token != seq || isDestroyed()) return;
            seq++;
            savedTimes = b.getIntArray("times");
            boolean canAdd = b.getBoolean("canAdd", false);
            boolean supportsLockscreen = b.containsKey("allowLockscreen");
            boolean supportsFace = b.getBoolean("facePause", false);
            lockscreen.setEnabled(supportsLockscreen);
            addApp.setEnabled(canAdd);
            addApp.setAlpha(canAdd ? 1f : .5f);
            if (!loaded || op.equals("save")) {
              int[] vals = b.getIntArray("times");
              for (int i = 0; i < 4; i++) {
                inputs[i].setEnabled(true);
                inputs[i].setText("" + vals[i]);
              }
              hint.setEnabled(true);
              hint.setChecked(b.getBoolean("show"));
              lockscreen.setChecked(b.getBoolean("allowLockscreen", false));
              save.setEnabled(true);
              loaded = true;
            }
            if (code == 0) toast(b.getString("error") == null ? "操作未完成，请重试" : b.getString("error"));
            else if (op.equals("pause"))
              toast(b.getBundle("names").getString(target, target) + " 已静音 " + minutes + " 分钟");
            else if (!op.equals("read")) toast(op.equals("save") ? "设置已保存" : "提醒已恢复");
            render(b.getBundle("active"), b.getBundle("names"));
            if (!canAdd || !supportsLockscreen || !supportsFace) status.setText("请重启系统界面以加载新版模块");
          }
        };
    // SystemUI must not need this Activity's anonymous subclass to read the reply.
    Parcel parcel = Parcel.obtain();
    try {
      receiver.writeToParcel(parcel, 0);
      parcel.setDataPosition(0);
      intent.putExtra("reply", ResultReceiver.CREATOR.createFromParcel(parcel));
    } finally {
      parcel.recycle();
    }
    BroadcastOptions options = BroadcastOptions.makeBasic().setShareIdentityEnabled(true);
    sendBroadcast(intent, null, options.toBundle());
    handler.postDelayed(
        () -> {
          if (token == seq && !isDestroyed()) status.setText("未连接，请检查 LSPosed 作用域后刷新");
        },
        5000);
  }

  void render(Bundle active, Bundle names) {
    list.removeAllViews();
    activePackages = new HashSet<>(active.keySet());
    long next = Long.MAX_VALUE;
    status.setText(active.isEmpty() ? "已连接 · 当前没有静音任务" : "已连接 · " + active.size() + " 个应用静音中");
    if (active.isEmpty()) add(list, text("所有提醒均按原设置工作", 14, muted, false), -1, -2, 8, 0);
    for (String p : active.keySet()) {
      LinearLayout row = box(true);
      add(list, row, -1, 55, 8, 0);
      LinearLayout labels = box(false);
      add(row, labels, 0, -2, 0, 1);
      TextView title = text(names.getString(p, p), 16, ink, true);
      title.setSingleLine();
      title.setEllipsize(android.text.TextUtils.TruncateAt.END);
      add(labels, title, -1, -2, 0, 0);
      long end = active.getLong(p);
      next = Math.min(next, end);
      String when =
          end <= System.currentTimeMillis()
              ? "正在恢复"
              : (android.text.format.DateUtils.isToday(end) ? "今天 " : "明天 ")
                  + android.text.format.DateFormat.format("HH:mm", end)
                  + " 恢复";
      add(labels, text(when, 13, muted, false), -1, -2, 3, 0);
      add(row, button("恢复", false, v -> sync("restore", p)), 74, 40, 6, 0);
    }
    if (next != Long.MAX_VALUE && !isFinishing()) {
      long delay = next - System.currentTimeMillis();
      handler.postDelayed(refreshExpired, delay > 0 ? delay + 900 : 5000);
    }
    if (active.size() > 1)
      add(list, button("全部恢复", false, v -> sync("restore", "*")), -1, 44, 14, 0);
  }
}
