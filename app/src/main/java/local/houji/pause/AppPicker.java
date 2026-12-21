package local.houji.pause;

import android.app.Dialog;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.drawable.ColorDrawable;
import android.text.*;
import android.view.*;
import android.widget.*;
import java.text.Collator;
import java.util.*;

/** Local-only launcher picker, shown on demand. */
final class AppPicker {
  private final SettingsActivity a;
  private final PackageManager pm;
  private final Set<String> active;
  private final ArrayList<Item> all = new ArrayList<>();
  private final ArrayList<Item> visible = new ArrayList<>();
  private final Dialog dialog;
  private final EditText search;
  private final TextView empty;
  private final ListView list;
  private boolean ready;

  private static final class Item {
    final String name, pkg, key;
    final ResolveInfo info;

    Item(ResolveInfo info, String name) {
      this.info = info;
      pkg = info.activityInfo.packageName;
      this.name = name;
      key = (name + " " + pkg).toLowerCase(Locale.ROOT);
    }
  }

  AppPicker(SettingsActivity activity, Set<String> muted) {
    a = activity;
    active = new HashSet<>(muted);
    pm = a.getPackageManager();
    dialog = new Dialog(a);
    dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
    LinearLayout body = a.box(false);
    body.setPadding(a.dp(16), a.dp(12), a.dp(16), a.dp(12));
    LinearLayout header = a.box(true);
    a.add(header, a.text("添加应用", 20, a.ink, true), 0, -2, 0, 1);
    TextView cancel = a.text("取消", 15, a.blue, true);
    cancel.setGravity(Gravity.CENTER);
    cancel.setOnClickListener(v -> dialog.dismiss());
    a.add(header, cancel, 48, 44, 0, 0);
    a.add(body, header, -1, -2, 0, 0);
    search = field("搜索应用名称或包名");
    search.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
    search.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH);
    a.add(body, search, -1, 46, 6, 0);
    list = new ListView(a);
    list.setDivider(null);
    list.setAdapter(new Rows());
    list.setOnItemClickListener(
        (parent, v, i, id) -> {
          Item item = visible.get(i);
          dialog.dismiss();
          duration(item);
        });
    empty = a.text("正在读取可启动的应用…", 14, a.muted, false);
    empty.setGravity(Gravity.CENTER);
    a.add(body, list, -1, 0, 10, 1);
    a.add(body, empty, -1, 0, 10, 1);
    list.setEmptyView(empty);
    search.addTextChangedListener(
        new TextWatcher() {
          public void beforeTextChanged(CharSequence s, int start, int count, int after) {}

          public void onTextChanged(CharSequence s, int start, int before, int count) {}

          public void afterTextChanged(Editable s) {
            filter();
          }
        });
    body.setFocusableInTouchMode(true);
    body.requestFocus();
    show(dialog, body, true);
    new Thread(this::load, "NotifPause-picker").start();
  }

  private EditText field(String hint) {
    EditText e = new EditText(a);
    e.setSingleLine(true);
    e.setHint(hint);
    e.setTextSize(15);
    e.setBackground(a.bg(0xfff3f5fc, 16));
    e.setTextColor(a.ink);
    e.setHintTextColor(a.muted);
    e.setPadding(a.dp(14), 0, a.dp(14), 0);
    return e;
  }

  private void show(Dialog d, LinearLayout body, boolean tall) {
    Window w = d.getWindow();
    w.setBackgroundDrawable(new ColorDrawable(0));
    w.setSoftInputMode(
        WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
            | WindowManager.LayoutParams.SOFT_INPUT_STATE_HIDDEN);
    body.setBackground(a.bg(0xffffffff, 26));
    if (tall) d.setContentView(body);
    else {
      ScrollView scroll = new ScrollView(a);
      scroll.addView(body);
      d.setContentView(scroll);
    }
    d.show();
    View root = a.getWindow().getDecorView();
    w.setLayout(
        Math.min(root.getWidth() - a.dp(28), a.dp(470)),
        tall ? (int) (root.getHeight() * .76f) : -2);
  }

  private void load() {
    try {
      Intent home = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER);
      String dialer = AppPolicy.dialer(a);
      Set<String> seen = new HashSet<>();
      ArrayList<Item> items = new ArrayList<>();
      for (ResolveInfo r : pm.queryIntentActivities(home, 0)) {
        if (Thread.currentThread().isInterrupted()) return;
        String p = r.activityInfo.packageName;
        if (!AppPolicy.allowed(p, dialer) || !seen.add(p)) continue;
        try {
          String name = r.activityInfo.applicationInfo.loadLabel(pm).toString().trim();
          items.add(new Item(r, name.isEmpty() ? p : name));
        } catch (RuntimeException ignored) {
        }
      }
      Collator order = Collator.getInstance(Locale.CHINA);
      items.sort((l, r) -> order.compare(l.name, r.name));
      a.runOnUiThread(
          () -> {
            if (!dialog.isShowing() || a.isDestroyed()) return;
            all.addAll(items);
            ready = true;
            filter();
          });
    } catch (RuntimeException e) {
      a.runOnUiThread(() -> empty.setText("应用列表不可用，请检查系统权限"));
    }
  }

  private void filter() {
    if (!ready) return;
    String q = search.getText().toString().trim().toLowerCase(Locale.ROOT);
    visible.clear();
    for (Item it : all) if (it.key.contains(q)) visible.add(it);
    empty.setText(all.isEmpty() ? "没有可选应用，请检查应用列表权限" : "没有匹配的应用");
    ((Rows) list.getAdapter()).notifyDataSetChanged();
    list.setSelection(0);
  }

  private final class Rows extends BaseAdapter {
    public int getCount() {
      return visible.size();
    }

    public Item getItem(int index) {
      return visible.get(index);
    }

    public long getItemId(int index) {
      return index;
    }

    public View getView(int i, View recycled, ViewGroup parent) {
      LinearLayout row = (LinearLayout) recycled;
      if (row == null) {
        row = a.box(true);
        row.setMinimumHeight(a.dp(66));
        a.add(row, new ImageView(a), 40, 40, 2, 0);
        LinearLayout lines = a.box(false);
        for (int j = 0; j < 2; j++) {
          TextView t = a.text("", j == 0 ? 16 : 12, j == 0 ? a.ink : a.muted, j == 0);
          t.setSingleLine(true);
          t.setEllipsize(TextUtils.TruncateAt.END);
          a.add(lines, t, -1, -2, j * 3, 0);
        }
        a.add(row, lines, 0, -2, 12, 1);
        a.add(row, a.text("静音中", 12, a.blue, false), -2, -2, 4, 0);
      }
      Item item = getItem(i);
      ImageView icon = (ImageView) row.getChildAt(0);
      try {
        icon.setImageDrawable(item.info.activityInfo.applicationInfo.loadIcon(pm));
      } catch (RuntimeException e) {
        icon.setImageDrawable(null);
      }
      LinearLayout lines = (LinearLayout) row.getChildAt(1);
      ((TextView) lines.getChildAt(0)).setText(item.name);
      ((TextView) lines.getChildAt(1)).setText(item.pkg);
      row.getChildAt(2).setVisibility(active.contains(item.pkg) ? View.VISIBLE : View.GONE);
      return row;
    }
  }

  private void duration(Item item) {
    Dialog d = new Dialog(a);
    d.requestWindowFeature(Window.FEATURE_NO_TITLE);
    LinearLayout box = a.box(false);
    box.setPadding(a.dp(20), a.dp(20), a.dp(20), a.dp(12));
    TextView title = a.text(item.name, 21, a.ink, true);
    title.setMaxLines(2);
    title.setEllipsize(TextUtils.TruncateAt.END);
    a.add(box, title, -1, -2, 0, 0);
    boolean running = active.contains(item.pkg);
    a.add(
        box,
        a.text(running ? "已在静音中，选择时长后从现在重新计时" : "选择时长后立即静音，通知栏仍保留消息", 13, a.muted, false),
        -1,
        -2,
        6,
        0);
    for (int i = 0; i < 4; i += 2) {
      LinearLayout row = a.box(true);
      for (int j = i; j < i + 2; j++) {
        int n = a.savedTimes[j];
        String text = n % 60 == 0 ? n / 60 + " 小时" : n + " 分钟";
        a.add(row, a.button(text, false, v -> start(d, item, n)), 0, 46, j == i ? 0 : 10, 1);
      }
      a.add(box, row, -1, -2, i == 0 ? 18 : 10, 0);
    }
    a.add(box, a.text("仅本次自定义", 14, a.ink, true), -1, -2, 20, 0);
    LinearLayout row = a.box(true);
    EditText minutes = field("1–1440 分钟");
    minutes.setInputType(InputType.TYPE_CLASS_NUMBER);
    minutes.setFilters(new InputFilter[] {new InputFilter.LengthFilter(5)});
    a.add(row, minutes, 0, 46, 0, 1);
    TextView apply =
        a.button(
            "开始静音",
            true,
            v -> {
              int n = 0;
              try {
                n = Integer.parseInt(minutes.getText().toString());
              } catch (NumberFormatException ignored) {
              }
              if (n < 1 || n > 1440) {
                minutes.setError("请输入 1–1440 分钟");
                minutes.requestFocus();
                return;
              }
              start(d, item, n);
            });
    a.add(row, apply, 98, 46, 8, 0);
    a.add(box, row, -1, -2, 8, 0);
    TextView cancel = a.text("取消", 15, a.blue, true);
    cancel.setGravity(Gravity.CENTER);
    cancel.setOnClickListener(v -> d.dismiss());
    a.add(box, cancel, -1, 44, 8, 0);
    box.setFocusableInTouchMode(true);
    box.requestFocus();
    show(d, box, false);
  }

  private void start(Dialog d, Item item, int minutes) {
    if (!d.isShowing()) return;
    d.dismiss();
    a.sync("pause", item.pkg, minutes);
  }
}
