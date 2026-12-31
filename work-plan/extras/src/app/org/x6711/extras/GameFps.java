package org.x6711.extras;
import android.content.Context;
import android.view.WindowManager;
import android.window.TaskFpsCallback;
import java.util.concurrent.Executor;
/** Live pictures per second of one task, reported by Android's display service itself. Only registered while a meter is visible. */
final class GameFps {
    interface Out { void fps(int fps); }
    private final WindowManager wm; private TaskFpsCallback cb;
    GameFps(Context c) { wm = c.getSystemService(WindowManager.class); }
    void start(int task, Executor ex, Out o) {
        stop(); if (task < 0) return;
        TaskFpsCallback n = new TaskFpsCallback() { @Override public void onFpsReported(float f) { if (cb == this) o.fps(Math.round(f)); } };
        H.call(wm, "registerTaskFpsCallback", new Class<?>[]{int.class, Executor.class, TaskFpsCallback.class}, task, ex, n); cb = n;
    }
    void stop() { if (cb == null) return; TaskFpsCallback o = cb; cb = null; H.call(wm, "unregisterTaskFpsCallback", new Class<?>[]{TaskFpsCallback.class}, o); }
}
