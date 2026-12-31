package org.x6711.extras;
import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.view.Gravity;
import android.widget.*;
/** Covers an app whose daily time is used up. */
public class DayCover extends Activity {
    private ImageView icon; private TextView name;
    @Override protected void onCreate(Bundle b) {
        super.onCreate(b); Ui ui = new Ui(this, ""); ui.bar.setVisibility(android.view.View.INVISIBLE);
        LinearLayout l = new LinearLayout(this); l.setOrientation(LinearLayout.VERTICAL); l.setGravity(Gravity.CENTER); l.setPadding(ui.px(32), 0, ui.px(32), ui.px(72)); icon = new ImageView(this); l.addView(icon, ui.px(72), ui.px(72));
        name = ui.label("", 22, "variable-title-large-emphasized", Ui.text(this)); name.setGravity(Gravity.CENTER); name.setPadding(0, ui.px(24), 0, ui.px(8)); l.addView(name);
        TextView s = ui.label("It opens again tomorrow.", 14, "variable-body-medium", Ui.soft(this)); s.setGravity(Gravity.CENTER); s.setPadding(0, 0, 0, ui.px(24)); l.addView(s);
        l.addView(ui.pill("Close", this::home), new LinearLayout.LayoutParams(-2, -2));
        TextView more = ui.label("5 more minutes", 14, "variable-label-large", Ui.accent(this)); more.setGravity(Gravity.CENTER); more.setMinHeight(ui.px(48)); more.setPadding(ui.px(24), 0, ui.px(24), 0); LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-2, -2); p.topMargin = ui.px(8); l.addView(more, p);
        more.setOnClickListener(v -> { if (DayMain.it != null) DayMain.it.timers.more(pkg()); finish(); overridePendingTransition(0, 0); });
        ui.body.addView(l); getOnBackInvokedDispatcher().registerOnBackInvokedCallback(0, this::home); show();
    }
    private String pkg() { String p = getIntent().getStringExtra("pkg"); return p == null ? "" : p; }
    @Override protected void onNewIntent(Intent i) { super.onNewIntent(i); setIntent(i); show(); }
    private void show() { name.setText("Today's time for " + DayTimers.name(this, pkg()) + " is used up"); try { icon.setImageDrawable(getPackageManager().getApplicationIcon(pkg())); } catch (android.content.pm.PackageManager.NameNotFoundException e) { icon.setImageDrawable(null); } }
    private void home() { startActivity(new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); finish(); }
}
