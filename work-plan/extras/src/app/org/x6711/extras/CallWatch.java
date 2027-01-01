package org.x6711.extras;
import android.net.Uri;
import android.telecom.*;
import android.util.Log;
import java.util.*;
/** Telecom binds this service only while there is a call, next to the screen of the phone app and whatever phone app that is. It only looks: it never answers, changes or ends a call. */
public class CallWatch extends InCallService {
    private final Call.Callback cb = new Call.Callback() {
        @Override public void onStateChanged(Call c, int s) { tell(); DayCalls.seen(c); text(c); }
        @Override public void onDetailsChanged(Call c, Call.Details d) { tell(); }
        @Override public void onParentChanged(Call c, Call p) { tell(); }
        @Override public void onChildrenChanged(Call c, List<Call> l) { tell(); }
    };
    @Override public void onCallAdded(Call c) { c.registerCallback(cb); tell(); DayCalls.seen(c); text(c); }
    private void text(Call c) { GameSms.seen(c, getCalls().size() == 1); }
    @Override public void onCallRemoved(Call c) { c.unregisterCallback(cb); tell(); DayCalls.gone(c); GameSms.gone(c); }
    @Override public void onDestroy() { rings(false); App.of(this).sim.update(Collections.emptyList()); super.onDestroy(); }
    @Override public void onSilenceRinger() { DayCalls.hush(); }
    private void rings(boolean r) { Features.safe("game call", () -> { Features f = App.of(this).features; if (f != null) f.game.phone(r); }); }
    /** A waiting first call, unless Do Not Disturb holds it back (Telecom says so in the extras). */
    static boolean ringing(List<Call> l) { for (Call c : l) { Call.Details d = c.getDetails(); if (d != null && d.getState() == Call.STATE_RINGING && (d.getExtras() == null || !d.getExtras().getBoolean("android.telecom.extra.IS_SUPPRESSED_BY_DO_NOT_DISTURB"))) return true; } return false; }
    private void tell() {
        rings(ringing(getCalls()));
        try { List<SimCalls.C> l = new ArrayList<>(); for (Call c : getCalls()) if (c.getDetails() != null) l.add(read(c)); App.of(this).sim.update(l); }
        catch (RuntimeException e) { Log.e(App.TAG, "call list", e); }
    }
    /** Calls that showed a number before: a conference loses its number while it changes, and its members can hide theirs. Neither is an emergency call. */
    private static final Set<Call> numbered = Collections.newSetFromMap(new WeakHashMap<>());
    private static String id(Call c) { return Integer.toHexString(System.identityHashCode(c)); }   // the object stays the same for the whole call
    private static SimCalls.C read(Call c) {
        Call.Details d = c.getDetails(); SimCalls.C r = new SimCalls.C(); r.id = id(c); r.state = d.getState(); r.parent = c.getParent() == null ? null : id(c.getParent());
        for (Call k : c.getChildren()) r.children.add(id(k));
        PhoneAccountHandle a = d.getAccountHandle(); r.sim = a == null || "com.android.phone".equals(a.getComponentName().getPackageName()); r.video = VideoProfile.isVideo(d.getVideoState());
        Uri u = d.getHandle(); r.number = u == null || SimCalls.blank(u.getSchemeSpecificPart()) ? null : u.getSchemeSpecificPart(); r.name = SimCalls.blank(d.getContactDisplayName()) ? d.getCallerDisplayName() : d.getContactDisplayName();
        if (r.number != null) numbered.add(c);
        boolean conf = d.hasProperty(Call.Details.PROPERTY_CONFERENCE) || !r.children.isEmpty();
        r.emergency = d.hasProperty(Call.Details.PROPERTY_EMERGENCY_CALLBACK_MODE) || d.hasProperty(Call.Details.PROPERTY_NETWORK_IDENTIFIED_EMERGENCY_CALL) || (r.number == null && !conf && r.parent == null && !numbered.contains(c) && d.getCallDirection() == Call.Details.DIRECTION_OUTGOING);
        return r;
    }
}
