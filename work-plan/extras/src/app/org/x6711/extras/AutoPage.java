package org.x6711.extras;
import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import java.util.*;
/** Settings > System > Routines: the list. */
public class AutoPage extends Activity {
    private Ui ui;
    @Override protected void onCreate(Bundle b) { super.onCreate(b); ui = new Ui(this, getString(R.string.auto_t)); ui.list(null, null); if (Auto.it == null) finish(); }
    @Override protected void onResume() { super.onResume(); if (Auto.it != null) { Auto.it.page = this::draw; draw(); } }
    @Override protected void onPause() { super.onPause(); if (Auto.it != null) Auto.it.page = null; }
    private void edit(String id) { startActivity(new Intent(this, AutoEdit.class).putExtra("id", id)); }
    private void draw() {
        Auto a = Auto.it; List<Ui.Item> l = new ArrayList<>(); l.add(Ui.note("The phone changes a few settings by itself, for example silent at night, and gives the old ones back at the end. What you change by hand in between stays as you set it."));
        for (AutoRule r : a.rules) l.add(Ui.row(r.title(), a.state(r) + "\n" + r.deeds(), () -> edit(r.id)));
        if (!a.rules.isEmpty()) l.add(Ui.note((a.rules.size() > 1 ? "If two routines want different things at the same time, the upper one counts. " : "") + "During a call or a game nothing is changed; it is done afterwards. While a routine is switched on, \"System profiles\" on the System page is off, so that the two do not work against each other. It comes back when all routines are off."));
        ui.show(l, ""); if (a.rules.size() < AutoRule.MOST) ui.foot("New routine", () -> edit(null)); else ui.foot("20 routines at most", null);
    }
}
