package studio;

import java.lang.reflect.Field;
import java.lang.reflect.Method;

/** Activity-owned, main-thread only. The renderer receives a separate neutral copy.
 * The user can still edit the suspended recipe and restore it without re-entering it.
 */
final class OpticsGate {
    private Object installed, suspended;

    private static Object copy(Object source) throws ReflectiveOperationException {
        return source.getClass().getMethod("copy").invoke(source);
    }

    Object read(Object current) throws ReflectiveOperationException {
        if (current != installed) {
            // A legacy sheet or mode switch supplied a new config. Never replay stale edits.
            installed = suspended = null;
        }
        return copy(suspended != null ? suspended : current);
    }

    void apply(Object activity, Field live, Method commit, Object requested)
            throws ReflectiveOperationException {
        Class<?> type = requested.getClass();
        Object next = copy(requested);
        type.getMethod("clampInPlace").invoke(next);
        boolean on = type.getField("lensFxEnabled").getBoolean(next);
        Object effective = next;
        if (!on) {
            // The lens switch alone does not stop streaming for relight, visualization or mist.
            effective = type.getConstructor().newInstance();
            type.getField("lensFxEnabled").setBoolean(effective, false);
            type.getField("diffractionStrength").setFloat(effective, 0f);
            type.getField("locaStrength").setFloat(effective, 0f);
        }
        // The activity copies and publishes the config itself. Do not write it twice.
        commit.invoke(activity, effective);
        installed = live.get(activity);
        suspended = on ? null : next;
    }
}
