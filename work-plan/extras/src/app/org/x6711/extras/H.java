package org.x6711.extras;
import java.lang.reflect.InvocationTargetException;
/** System calls that are not in the public SDK. The app is on the system's hidden-api list (sysconfig xml). */
final class H {
    static Class<?> cls(String n) { try { return Class.forName(n); } catch (ClassNotFoundException e) { throw new IllegalStateException(n, e); } }   // used by the game engine
    static Object call(Object o, String m, Class<?>[] t, Object... a) { return invoke(o.getClass(), o, m, t, a); }
    static Object call(Object o, String m) { return call(o, m, new Class<?>[0]); }
    static Object fixed(Class<?> c, String m) { return invoke(c, null, m, new Class<?>[0]); }
    static Object field(Object o, String n) { try { return o.getClass().getField(n).get(o); } catch (ReflectiveOperationException e) { throw new IllegalStateException(n, e); } }
    private static Object invoke(Class<?> c, Object o, String m, Class<?>[] t, Object... a) {
        try { return c.getMethod(m, t).invoke(o, a); }
        catch (InvocationTargetException e) { throw e.getCause() instanceof RuntimeException ? (RuntimeException) e.getCause() : new IllegalStateException(m, e.getCause()); }
        catch (ReflectiveOperationException e) { throw new IllegalStateException(m, e); }
    }
}
