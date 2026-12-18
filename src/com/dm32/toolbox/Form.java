package com.dm32.toolbox;

import android.content.Context;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.Spinner;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;

/**
 * 记录编辑用的分组表单 —— 照固件网站码表编辑器的布局（static/js/editor/views.js 的 channelForm）：
 * 小标题分成「信道 / 模拟 FM / 数字 / 扫描与省电 / 定位 / 单频中继」几组，每行左标签右控件，
 * CSV 式的平铺长列表换成一组一组看。整组能一起显示/隐藏，模式一改就把用不上的那组收起来。
 */
public final class Form {
    public final Context ctx;
    public final LinearLayout root;
    /** 控件统一高度：横屏矮一点，一屏能多看几行。 */
    public final int ctlH;
    /** 横屏：对话框宽度有限，表单排两列，一屏能看全一组。 */
    public final boolean land;
    private final List<Group> groups = new ArrayList<>();

    public Form(Context c) {
        ctx = c;
        root = new LinearLayout(c);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(16), dp(6), dp(16), dp(6));
        land = c.getResources().getConfiguration().orientation
                == android.content.res.Configuration.ORIENTATION_LANDSCAPE;
        ctlH = dp(land ? 36 : 42);
    }


    /** 下拉框的配色跟着 Theme 走：浅色白底黑字、夜里深底白字，系统那套深浅靠不住。 */
    public static ArrayAdapter<String> themedAdapter(Context c, String[] items) {
        return new ArrayAdapter<String>(c, android.R.layout.simple_spinner_dropdown_item, items) {
            @Override public View getView(int pos, View cv, ViewGroup p) {
                TextView t = (TextView) super.getView(pos, cv, p);
                t.setTextColor(Theme.txt());
                return t;
            }
            @Override public View getDropDownView(int pos, View cv, ViewGroup p) {
                TextView t = (TextView) super.getDropDownView(pos, cv, p);
                t.setTextColor(Theme.txt());
                t.setBackgroundColor(Theme.card());
                return t;
            }
        };
    }

    public LinearLayout view() {
        for (Group g : groups) g.flush();
        return root;
    }

    int dp(float v) {
        return (int) android.util.TypedValue.applyDimension(android.util.TypedValue.COMPLEX_UNIT_DIP, v,
                ctx.getResources().getDisplayMetrics());
    }

    /** 一行：左标签（占一半）+ 右控件（占一半）。 */
    private LinearLayout row(String label) {
        LinearLayout r = new LinearLayout(ctx);
        r.setOrientation(LinearLayout.HORIZONTAL);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setPadding(0, dp(2), 0, dp(2));
        TextView l = new TextView(ctx);
        l.setText(label);
        l.setTextSize(13);
        l.setTextColor(Theme.sub2());
        l.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT,
                land ? 0.85f : 1f));
        r.addView(l);
        return r;
    }

    private GradientDrawable box() {
        GradientDrawable g = new GradientDrawable();
        g.setColor(Theme.bg2());
        g.setCornerRadius(dp(6));
        g.setStroke(1, Theme.sep());
        return g;
    }

    private EditText edit(String value, String hint, boolean number) {
        EditText e = new EditText(ctx);
        e.setText(value == null ? "" : value);
        e.setHint(hint == null ? "" : hint);
        e.setTextSize(14);
        e.setTextColor(Theme.txt());
        e.setHintTextColor(Theme.sub3());
        e.setSingleLine(true);
        e.setBackground(box());
        e.setPadding(dp(8), 0, dp(8), 0);
        e.setInputType(number ? (InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_DECIMAL
                | InputType.TYPE_NUMBER_FLAG_SIGNED) : InputType.TYPE_CLASS_TEXT);
        e.setLayoutParams(new LinearLayout.LayoutParams(0, ctlH, land ? 1.15f : 1f));
        return e;
    }

    public final class Group {
        public final LinearLayout box;
        /** 组里每一行，用来整组显隐。 */
        private final List<View> rows = new ArrayList<>();

        Group(String title) {
            box = new LinearLayout(ctx);
            box.setOrientation(LinearLayout.VERTICAL);
            TextView h = new TextView(ctx);
            h.setText(title);
            h.setTextSize(12);
            h.setTypeface(Typeface.DEFAULT_BOLD);
            h.setTextColor(Theme.acc());
            h.setPadding(dp(2), dp(12), 0, dp(3));
            box.addView(h);
            rows.add(h);
            root.addView(box);
        }

        /** 一行（或一个勾选框）进组；横屏两列时成对装进一个横向容器。 */
        private View pend;

        private void add(View v) {
            if (!land) { box.addView(v); rows.add(v); return; }
            if (pend == null) { pend = v; return; }
            LinearLayout h = new LinearLayout(ctx);
            h.setOrientation(LinearLayout.HORIZONTAL);
            h.setGravity(Gravity.CENTER_VERTICAL);
            h.addView(pend, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            LinearLayout.LayoutParams rp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            rp.leftMargin = dp(12);
            h.addView(v, rp);
            box.addView(h);
            rows.add(h);
            pend = null;
        }

        /** 组内最后落单的一行单独占满宽度（建完表单时调）。 */
        void flush() {
            if (pend == null) return;
            box.addView(pend);
            rows.add(pend);
            pend = null;
        }

        /** 整组显示/隐藏（模式一切换就收掉不相干的那组）。 */
        public void show(boolean v) { box.setVisibility(v ? View.VISIBLE : View.GONE); }

        public EditText text(String label, String value, String hint) {
            LinearLayout r = row(label);
            EditText e = edit(value, hint, false);
            r.addView(e);
            add(r);
            return e;
        }

        public EditText num(String label, String value, String hint) {
            LinearLayout r = row(label);
            EditText e = edit(value, hint, true);
            r.addView(e);
            add(r);
            return e;
        }

        public Spinner spin(String label, String[] items, int selected) {
            LinearLayout r = row(label);
            Spinner sp = new Spinner(ctx);
            sp.setAdapter(themedAdapter(ctx, items));
            sp.setSelection(Math.max(0, Math.min(selected, items.length - 1)));
            sp.setBackground(box());
            sp.setPadding(dp(6), 0, dp(6), 0);
            sp.setLayoutParams(new LinearLayout.LayoutParams(0, ctlH, land ? 1.15f : 1f));
            r.addView(sp);
            add(r);
            return sp;
        }

        public CheckBox check(String label, boolean on) {
            CheckBox c = new CheckBox(ctx);
            c.setText(label);
            c.setTextSize(13);
            c.setTextColor(Theme.txt());
            c.setChecked(on);
            c.setPadding(dp(2), dp(4), 0, dp(4));
            add(c);
            return c;
        }

        /** 收发频率：两行输入 + 下面一排「→ 收转发 / ⇄ 对调 / ← 发转收」小按钮。返回 {收, 发}。 */
        public EditText[] pair(String labelRx, String labelTx, String rx, String tx) {
            LinearLayout rr = row(labelRx);
            final EditText er = edit(rx, "145.500", true);
            rr.addView(er);
            add(rr);

            LinearLayout rt = row(labelTx);
            final EditText et = edit(tx, "145.500", true);
            rt.addView(et);
            add(rt);

            LinearLayout btns = new LinearLayout(ctx);
            btns.setOrientation(LinearLayout.HORIZONTAL);
            btns.setPadding(0, 0, 0, dp(3));
            String[] names = {"收 → 发", "收发对调", "发 → 收"};
            for (int i = 0; i < names.length; i++) {
                TextView b = new TextView(ctx);
                b.setText(names[i]);
                b.setTextSize(12);
                b.setTextColor(Theme.acc());
                b.setBackground(box());
                b.setPadding(dp(10), dp(5), dp(10), dp(5));
                b.setGravity(Gravity.CENTER);
                final int k = i;
                b.setOnClickListener(v -> {
                    String a = er.getText().toString(), c = et.getText().toString();
                    if (k == 0) et.setText(a);
                    else if (k == 1) { er.setText(c); et.setText(a); }
                    else er.setText(c);
                });
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                lp.rightMargin = dp(6);
                b.setLayoutParams(lp);
                btns.addView(b);
            }
            add(btns);
            return new EditText[]{er, et};
        }

        /** 一行灰字说明，不占标签列。 */
        public void note(String s) {
            TextView t = new TextView(ctx);
            t.setText(s);
            t.setTextSize(11);
            t.setTextColor(Theme.sub3());
            t.setPadding(dp(2), dp(2), dp(2), dp(6));
            flush();
            box.addView(t);
            rows.add(t);
        }
    }

    public Group group(String title) {
        Group g = new Group(title);
        groups.add(g);
        return g;
    }

    /** 只显示/隐藏某一行的控件（勾选框联动：勾了才显示经纬度、SFR 细项）。 */
    public static void showRow(View control, boolean v) {
        if (control == null) return;
        View p = (View) control.getParent();
        if (p instanceof LinearLayout && ((LinearLayout) p).getOrientation() == LinearLayout.VERTICAL) return;
        if (p != null) p.setVisibility(v ? View.VISIBLE : View.GONE);
    }

    /** 文本转整数，失败时返回 null（调用方给提示）。 */
    public static Integer parseInt(EditText e) {
        String s = e.getText().toString().trim();
        if (s.isEmpty()) return null;
        try { return Integer.valueOf(s); } catch (NumberFormatException x) { return null; }
    }

    public static int spinIndex(int[] values, int value) {
        for (int i = 0; i < values.length; i++) if (values[i] == value) return i;
        return 0;
    }
}
