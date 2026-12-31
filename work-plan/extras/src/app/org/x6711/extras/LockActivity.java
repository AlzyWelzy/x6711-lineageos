package org.x6711.extras;
import android.app.Activity;
import android.app.KeyguardManager;
import android.app.admin.DevicePolicyManager;
import android.content.*;
import android.hardware.biometrics.BiometricManager.Authenticators;
import android.hardware.biometrics.BiometricPrompt;
import android.os.*;
import android.view.Gravity;
import android.widget.*;
/** Covers a locked app until the owner proves who they are with the fingerprint, face or the phone's own PIN. */
public class LockActivity extends Activity {
    private boolean asking; private ImageView icon; private TextView name;
    @Override protected void onCreate(Bundle b) {
        super.onCreate(b); Ui ui = new Ui(this, ""); ui.bar.setVisibility(android.view.View.INVISIBLE);
        LinearLayout l = new LinearLayout(this); l.setOrientation(LinearLayout.VERTICAL); l.setGravity(Gravity.CENTER); l.setPadding(ui.px(32), 0, ui.px(32), ui.px(72));
        icon = new ImageView(this); l.addView(icon, ui.px(72), ui.px(72));
        name = ui.label("", 22, "variable-title-large-emphasized", Ui.text(this)); name.setGravity(Gravity.CENTER); name.setPadding(0, ui.px(24), 0, ui.px(24)); l.addView(name);
        l.addView(ui.pill("Unlock", this::ask), new LinearLayout.LayoutParams(-2, -2)); ui.body.addView(l);
        getOnBackInvokedDispatcher().registerOnBackInvokedCallback(0, this::home); show();
    }
    @Override protected void onNewIntent(Intent i) { super.onNewIntent(i); setIntent(i); show(); }
    int uid() { return getIntent().getIntExtra("uid", -1); }
    private void show() {
        String p = getIntent().getStringExtra("pkg");
        try { icon.setImageDrawable(getPackageManager().getApplicationIcon(p)); name.setText(getPackageManager().getApplicationLabel(getPackageManager().getApplicationInfo(p, 0)) + " is locked"); }
        catch (Exception e) { name.setText("This app is locked"); }   // never let it through because of a missing icon
    }
    @Override protected void onStart() { super.onStart(); App.of(this).features.watch.covering(this, true); }
    @Override protected void onStop() { App.of(this).features.watch.covering(this, false); super.onStop(); }
    @Override protected void onResume() { super.onResume(); ask(); }
    private void ask() {
        if (asking || isFinishing()) return;
        if (!getSystemService(KeyguardManager.class).isDeviceSecure()) { noScreenLock(); return; }   // Android reports different errors for this, seen on the phone
        asking = true;
        prompt(this, name.getText(), () -> { asking = false; App.of(this).features.watch.unlocked(uid()); finish(); overridePendingTransition(0, 0); },
            code -> { asking = false;
                if (code == BiometricPrompt.BIOMETRIC_ERROR_USER_CANCELED && !isFinishing()) home();
                else if (code == BiometricPrompt.BIOMETRIC_ERROR_NO_DEVICE_CREDENTIAL) noScreenLock();
                // anything else (for example the prompt was pushed aside): the Unlock button and the next onResume ask again
            });
    }
    /** The owner took the PIN away (that needs the old PIN): a locked app must not stay closed for ever. */
    private void noScreenLock() { App.of(this).features.watch.unlocked(uid()); Toast.makeText(this, "Set a screen lock first: app lock uses it", Toast.LENGTH_LONG).show(); finish(); }
    private void home() { startActivity(new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); finish(); }

    interface Fail { void code(int c); }
    static void prompt(Activity a, CharSequence title, Runnable ok, Fail no) {
        CancellationSignal stop = new CancellationSignal();
        new BiometricPrompt.Builder(a).setTitle(title).setConfirmationRequired(false).setAllowedAuthenticators(Authenticators.BIOMETRIC_WEAK | Authenticators.DEVICE_CREDENTIAL).build()
            .authenticate(stop, a.getMainExecutor(), new BiometricPrompt.AuthenticationCallback() {
                @Override public void onAuthenticationSucceeded(BiometricPrompt.AuthenticationResult r) { ok.run(); }
                @Override public void onAuthenticationError(int c, CharSequence m) { no.code(c); } });
        a.registerActivityLifecycleCallbacks(new Gone(stop));
    }
    /** A closed page must not leave its fingerprint question on the screen, for example over a ringing call. */
    private static final class Gone implements android.app.Application.ActivityLifecycleCallbacks {
        private final CancellationSignal stop; Gone(CancellationSignal s) { stop = s; }
        @Override public void onActivityDestroyed(Activity a) { stop.cancel(); } @Override public void onActivityPaused(Activity a) { if (a.isFinishing()) stop.cancel(); }
        @Override public void onActivityCreated(Activity a, Bundle b) {} @Override public void onActivityStarted(Activity a) {} @Override public void onActivityResumed(Activity a) {} @Override public void onActivityStopped(Activity a) {} @Override public void onActivitySaveInstanceState(Activity a, Bundle b) {}
    }
    /** Theft alarm and app lock are only worth something with a PIN, pattern or password. */
    static void needScreenLock(Context c) {
        Toast.makeText(c, "Set a screen lock with a PIN or pattern first", Toast.LENGTH_LONG).show();
        try { c.startActivity(new Intent(DevicePolicyManager.ACTION_SET_NEW_PASSWORD).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); } catch (ActivityNotFoundException e) { /* the message is enough */ }
    }
}
